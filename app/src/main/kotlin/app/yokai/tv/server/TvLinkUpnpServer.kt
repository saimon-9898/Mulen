package app.yokai.tv.server

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import app.yokai.tv.data.LibraryEntry
import app.yokai.tv.data.LinkedDevice
import app.yokai.tv.data.LocalMediaItem
import app.yokai.tv.data.LocalMediaManifest
import app.yokai.tv.data.LowRamConfig
import app.yokai.tv.data.PairRequest
import app.yokai.tv.data.PairResponse
import app.yokai.tv.data.PairingInfo
import app.yokai.tv.data.RemoteMediaItem
import app.yokai.tv.data.ServerInfo
import app.yokai.tv.data.ServerState
import app.yokai.tv.data.SyncEnvelope
import app.yokai.tv.data.YokaiStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

/**
 * Embedded HTTP/1.1 UPnP/DLNA streaming server supporting 206 Partial Content byte-range
 * streaming directly from Android Storage Access Framework (content://) URIs with zero
 * broad storage permissions, tuned for 1 GB RAM older TVs (64 KB buffer).
 */
class TvLinkUpnpServer private constructor(private val context: Context) {

    private val store = YokaiStore.get(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val activeStreams = AtomicInteger(0)

    private val _state = MutableStateFlow(ServerState())
    val stateFlow: StateFlow<ServerState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var ssdpJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start(port: Int = DEFAULT_PORT) {
        if (_state.value.isRunning) return
        val host = findLocalIpv4Address() ?: "127.0.0.1"
        try {
            val socket = ServerSocket(port, 32, InetAddress.getByName("0.0.0.0")).apply {
                reuseAddress = true
            }
            serverSocket = socket
            val friendlyName = "${store.deviceName} (Yokai)"
            _state.value = ServerState(
                isRunning = true,
                host = host,
                port = socket.localPort,
                friendlyName = friendlyName,
                localFileCount = store.localItemsFlow.value.size,
                activeStreams = 0,
                lastError = null,
            )
            acceptJob = scope.launch { acceptLoop(socket) }
            ssdpJob = scope.launch { ssdpLoop(host, socket.localPort, friendlyName) }
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isRunning = false,
                lastError = e.message ?: "Could not start local server",
            )
        }
    }

    fun stop() {
        acceptJob?.cancel()
        ssdpJob?.cancel()
        acceptJob = null
        ssdpJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        releaseMulticastLock()
        _state.value = _state.value.copy(isRunning = false, activeStreams = 0)
    }

    fun currentPairingInfo(): PairingInfo {
        val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
        val port = _state.value.port
        val code = store.pairingCodeFlow.value
        val nameEncoded = URLEncoder.encode(store.deviceName, "UTF-8")
        val uri = "yokai://pair?host=$host&port=$port&code=$code&name=$nameEncoded&id=${store.deviceId}"
        return PairingInfo(
            deviceId = store.deviceId,
            deviceName = store.deviceName,
            host = host,
            port = port,
            pairingCode = code,
            deepLinkUri = uri,
        )
    }

    fun buildSyncEnvelope(): SyncEnvelope {
        val manifest = store.localItemsFlow.value.map { item ->
            LocalMediaManifest(
                id = item.id,
                title = item.title,
                fileName = item.fileName,
                mimeType = item.mimeType,
                sizeBytes = item.sizeBytes,
                mediaKind = item.mediaKind,
            )
        }
        val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
        _state.value = _state.value.copy(localFileCount = manifest.size, host = host)
        return SyncEnvelope(
            account = store.accountFlow.value,
            sourceDeviceId = store.deviceId,
            sourceDeviceName = store.deviceName,
            sourcePort = _state.value.port,
            libraryEntries = store.libraryEntriesFlow.value,
            localFiles = manifest,
        )
    }

    fun applySyncEnvelope(envelope: SyncEnvelope, remoteHost: String) {
        envelope.account?.let { store.applyAccount(it) }
        if (envelope.libraryEntries.isNotEmpty()) {
            store.mergeLibraryEntries(envelope.libraryEntries)
        }
        if (envelope.localFiles.isNotEmpty()) {
            val mapped = envelope.localFiles.map { entry ->
                RemoteMediaItem(
                    id = entry.id,
                    title = entry.title,
                    fileName = entry.fileName,
                    mimeType = entry.mimeType,
                    sizeBytes = entry.sizeBytes,
                    mediaKind = entry.mediaKind,
                    streamUrl = "http://$remoteHost:${envelope.sourcePort}/api/stream/${entry.id}",
                    hostDeviceName = envelope.sourceDeviceName,
                    hostAddress = remoteHost,
                )
            }
            store.replaceRemoteItems(mapped)
        }
    }

    private fun acceptLoop(server: ServerSocket) {
        val bufBytes = LowRamConfig.streamBufferBytes(context)
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            }
            scope.launch {
                runCatching {
                    client.tcpNoDelay = true
                    client.sendBufferSize = bufBytes
                    client.soTimeout = 30_000
                    handleClient(client)
                }.also { runCatching { client.close() } }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val bufBytes = LowRamConfig.streamBufferBytes(context)
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream(), bufBytes)
        val requestLine = readLineAscii(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val rawPath = parts[1].substringBefore('?')

        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLineAscii(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, LowRamConfig.maxBodyBytes(context)) ?: 0
        val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
        val remoteHost = socket.inetAddress?.hostAddress ?: "127.0.0.1"

        when {
            rawPath == "/upnp/desc.xml" -> writeText(output, 200, "OK", "text/xml; charset=utf-8", buildDescriptionXml())
            rawPath == "/upnp/cds_scpd.xml" -> writeText(output, 200, "OK", "text/xml; charset=utf-8", buildCdsScpdXml())
            rawPath == "/upnp/control/cds" && method == "POST" -> writeText(output, 200, "OK", "text/xml; charset=utf-8", buildSoapBrowseXml())
            rawPath == "/api/info" && method == "GET" -> {
                val info = ServerInfo(
                    deviceId = store.deviceId,
                    deviceName = store.deviceName,
                    role = store.roleFlow.value,
                    host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1",
                    port = _state.value.port,
                    friendlyName = _state.value.friendlyName,
                    localFileCount = store.localItemsFlow.value.size,
                    accountName = store.accountFlow.value?.displayName,
                )
                writeText(output, 200, "OK", "application/json", json.encodeToString(info))
            }
            rawPath == "/api/pair" && method == "POST" -> {
                val req = runCatching {
                    json.decodeFromString<PairRequest>(bodyBytes.toString(StandardCharsets.UTF_8))
                }.getOrNull()
                if (req == null) {
                    writeText(output, 400, "Bad Request", "application/json", """{"accepted":false,"message":"Invalid JSON"}""")
                    return
                }
                if (!store.verifyPairingCode(req.pairingCode)) {
                    writeText(output, 403, "Forbidden", "application/json", json.encodeToString(PairResponse(false, "Wrong 6-digit pairing code")))
                    return
                }
                val token = store.generatePairToken()
                store.upsertLinkedDevice(
                    LinkedDevice(
                        deviceId = req.clientDeviceId,
                        deviceName = req.clientDeviceName,
                        role = req.clientRole,
                        host = remoteHost,
                        port = req.clientPort,
                        pairToken = token,
                        accountEmail = req.account?.email,
                    ),
                )
                req.syncEnvelope?.let { applySyncEnvelope(it, remoteHost) }
                val resp = PairResponse(
                    accepted = true,
                    message = "Linked with ${store.deviceName}",
                    serverDeviceId = store.deviceId,
                    serverDeviceName = store.deviceName,
                    serverRole = store.roleFlow.value,
                    serverPort = _state.value.port,
                    pairToken = token,
                    account = store.accountFlow.value,
                    syncEnvelope = buildSyncEnvelope(),
                )
                writeText(output, 200, "OK", "application/json", json.encodeToString(resp))
            }
            rawPath == "/api/sync" && method == "POST" -> {
                if (!store.isValidPairToken(headers["x-tvlink-token"])) {
                    writeText(output, 401, "Unauthorized", "application/json", """{"error":"invalid_token"}""")
                    return
                }
                val incoming = runCatching {
                    json.decodeFromString<SyncEnvelope>(bodyBytes.toString(StandardCharsets.UTF_8))
                }.getOrNull()
                if (incoming != null) {
                    applySyncEnvelope(incoming, remoteHost)
                }
                writeText(output, 200, "OK", "application/json", json.encodeToString(buildSyncEnvelope()))
            }
            rawPath.startsWith("/api/stream/") && (method == "GET" || method == "HEAD") -> {
                val id = rawPath.removePrefix("/api/stream/").trim()
                val item = store.localItemsFlow.value.firstOrNull { it.id == id }
                if (item == null) {
                    writeText(output, 404, "Not Found", "text/plain", "Media not found")
                    return
                }
                streamLocalItem(output, item, headers["range"], method == "HEAD")
            }
            else -> writeText(output, 404, "Not Found", "text/plain", "Not Found")
        }
    }

    private fun streamLocalItem(
        output: BufferedOutputStream,
        item: LocalMediaItem,
        rangeHeader: String?,
        headOnly: Boolean,
    ) {
        val uri = Uri.parse(item.uriString)
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd == null) {
            writeText(output, 404, "Not Found", "text/plain", "Cannot open file")
            return
        }
        pfd.use { descriptor ->
            val total = descriptor.statSize.takeIf { it > 0L } ?: item.sizeBytes
            var start = 0L
            var end = (total - 1L).coerceAtLeast(0L)
            var partial = false

            if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
                val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
                val dash = spec.indexOf('-')
                if (dash >= 0) {
                    val s = spec.substring(0, dash).trim().toLongOrNull()
                    val e = spec.substring(dash + 1).trim().toLongOrNull()
                    if (s != null) {
                        start = s.coerceIn(0L, (total - 1L).coerceAtLeast(0L))
                        end = (e ?: (total - 1L)).coerceIn(start, (total - 1L).coerceAtLeast(0L))
                        partial = true
                    }
                }
            }
            val length = if (total > 0L) (end - start + 1L) else 0L
            val status = if (partial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
            val hdr = buildString {
                append(status).append("\r\n")
                append("Content-Type: ").append(item.mimeType).append("\r\n")
                if (total > 0L) append("Content-Length: ").append(length).append("\r\n")
                append("Accept-Ranges: bytes\r\n")
                if (partial) append("Content-Range: bytes $start-$end/$total\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(hdr.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            if (headOnly) return

            val current = activeStreams.incrementAndGet()
            _state.value = _state.value.copy(activeStreams = current)
            val buffer = ByteArray(LowRamConfig.streamBufferBytes(context))
            try {
                FileInputStream(descriptor.fileDescriptor).use { fis ->
                    if (start > 0L) fis.channel.position(start)
                    var remaining = if (total > 0L) length else Long.MAX_VALUE
                    while (remaining > 0L) {
                        val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                        val read = fis.read(buffer, 0, toRead)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        if (total > 0L) remaining -= read
                    }
                    output.flush()
                }
            } finally {
                _state.value = _state.value.copy(activeStreams = activeStreams.decrementAndGet().coerceAtLeast(0))
            }
        }
    }

    private fun ssdpLoop(host: String, port: Int, friendlyName: String) {
        acquireMulticastLock()
        val group = InetAddress.getByName(SSDP_ADDRESS)
        val socket = runCatching {
            MulticastSocket(SSDP_PORT).apply {
                reuseAddress = true
                soTimeout = 3000
                joinGroup(group)
            }
        }.getOrNull() ?: return

        val usn = "uuid:${store.deviceId}::urn:schemas-upnp-org:device:MediaServer:1"
        val location = "http://$host:$port/upnp/desc.xml"
        val notify = buildString {
            append("NOTIFY * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
            append("CACHE-CONTROL: max-age=1800\r\n")
            append("LOCATION: $location\r\n")
            append("NT: urn:schemas-upnp-org:device:MediaServer:1\r\n")
            append("NTS: ssdp:alive\r\n")
            append("SERVER: Android/UPnP/1.0 YokaiTV/1.0 ($friendlyName)\r\n")
            append("USN: $usn\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        var lastSent = 0L
        val buffer = ByteArray(2048)
        try {
            while (scope.isActive && serverSocket?.isClosed == false) {
                val now = System.currentTimeMillis()
                if (now - lastSent > 20_000L) {
                    runCatching { socket.send(DatagramPacket(notify, notify.size, group, SSDP_PORT)) }
                    lastSent = now
                }
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, StandardCharsets.US_ASCII)
                    if (text.startsWith("M-SEARCH") && (text.contains("ssdp:all") || text.contains("MediaServer") || text.contains("YokaiTV"))) {
                        val reply = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("CACHE-CONTROL: max-age=1800\r\n")
                            append("EXT:\r\n")
                            append("LOCATION: $location\r\n")
                            append("SERVER: Android/UPnP/1.0 YokaiTV/1.0\r\n")
                            append("ST: urn:schemas-upnp-org:device:MediaServer:1\r\n")
                            append("USN: $usn\r\n\r\n")
                        }.toByteArray(StandardCharsets.US_ASCII)
                        runCatching { socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port)) }
                    }
                } catch (_: Exception) {
                    // Timeout keeps NOTIFY active.
                }
            }
        } finally {
            runCatching { socket.leaveGroup(group) }
            runCatching { socket.close() }
            releaseMulticastLock()
        }
    }

    private fun buildDescriptionXml(): String = """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
    <friendlyName>${escapeXml(_state.value.friendlyName)}</friendlyName>
    <manufacturer>Yokai</manufacturer>
    <modelName>Yokai TV Media Server</modelName>
    <UDN>uuid:${store.deviceId}</UDN>
    <serviceList>
      <service>
        <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
        <serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>
        <SCPDURL>/upnp/cds_scpd.xml</SCPDURL>
        <controlURL>/upnp/control/cds</controlURL>
        <eventSubURL>/upnp/event/cds</eventSubURL>
      </service>
    </serviceList>
  </device>
</root>"""

    private fun buildCdsScpdXml(): String = """<?xml version="1.0" encoding="utf-8"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <actionList><action><name>Browse</name></action></actionList>
</scpd>"""

    private fun buildSoapBrowseXml(): String {
        val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
        val port = _state.value.port
        val items = store.localItemsFlow.value
        val didl = buildString {
            append("""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""")
            items.forEach { item ->
                val url = "http://$host:$port/api/stream/${item.id}"
                append("""<item id="${item.id}" parentID="0" restricted="1">""")
                append("""<dc:title>${escapeXml(item.title)}</dc:title>""")
                append("""<upnp:class>object.item.${if (item.mediaKind == "video") "videoItem" else "item"}</upnp:class>""")
                append("""<res size="${item.sizeBytes}" protocolInfo="http-get:*:${item.mimeType}:DLNA.ORG_OP=01;DLNA.ORG_CI=0">${escapeXml(url)}</res>""")
                append("""</item>""")
            }
            append("""</DIDL-Lite>""")
        }
        return """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
  <s:Body><u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
    <Result>${escapeXml(didl)}</Result><NumberReturned>${items.size}</NumberReturned><TotalMatches>${items.size}</TotalMatches><UpdateID>1</UpdateID>
  </u:BrowseResponse></s:Body>
</s:Envelope>"""
    }

    private fun writeText(output: BufferedOutputStream, code: Int, reason: String, contentType: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val hdr = "HTTP/1.1 $code $reason\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(hdr.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun readLineAscii(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString("US-ASCII")
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var off = 0
        while (off < length) {
            val r = input.read(buf, off, length - off)
            if (r <= 0) break
            off += r
        }
        return if (off == length) buf else buf.copyOf(off)
    }

    private fun acquireMulticastLock() {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        if (multicastLock == null) {
            multicastLock = wifi.createMulticastLock("yokai_tv_ssdp").apply { setReferenceCounted(false) }
        }
        runCatching { multicastLock?.acquire() }
    }

    private fun releaseMulticastLock() {
        runCatching { if (multicastLock?.isHeld == true) multicastLock?.release() }
    }

    private fun escapeXml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    companion object {
        const val DEFAULT_PORT = 8765
        const val SSDP_ADDRESS = "239.255.255.250"
        const val SSDP_PORT = 1900

        @Volatile
        private var instance: TvLinkUpnpServer? = null

        fun get(context: Context): TvLinkUpnpServer =
            instance ?: synchronized(this) {
                instance ?: TvLinkUpnpServer(context.applicationContext).also { instance = it }
            }

        fun findLocalIpv4Address(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
