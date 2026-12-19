package org.skepsun.kototoro.tvlink

import android.content.Context
import android.net.wifi.WifiManager
import dagger.hilt.android.qualifiers.ApplicationContext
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
import org.skepsun.kototoro.backups.data.BackupRepository
import org.skepsun.kototoro.backups.domain.BackupSection
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import android.util.Base64
import java.net.SocketException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Embedded HTTP/1.1 UPnP/DLNA server with 206 Partial Content byte-range streaming
 * (128 KB buffer) plus SSDP multicast announcements and REST endpoints for TV pairing
 * and BackupRepository-based account sync.
 */
@Singleton
class TvLinkUpnpServer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: TvLinkStore,
    private val scanner: TvLinkLocalMediaScanner,
    private val backupRepository: BackupRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val activeStreams = AtomicInteger(0)

    private val _state = MutableStateFlow(UpnpServerState())
    val stateFlow: StateFlow<UpnpServerState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var ssdpJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start(port: Int = DEFAULT_PORT) {
        if (_state.value.isRunning) return
        val host = findLocalIpv4Address() ?: "127.0.0.1"
        val manifest = scanner.scanManifest()
        try {
            val socket = ServerSocket(port, 50, InetAddress.getByName("0.0.0.0")).apply {
                reuseAddress = true
            }
            serverSocket = socket
            val friendlyName = "${store.deviceName} (Yokai)"
            _state.value = UpnpServerState(
                isRunning = true,
                host = host,
                port = socket.localPort,
                friendlyName = friendlyName,
                localFileCount = manifest.size,
                activeStreams = 0,
                lastError = null,
            )
            acceptJob = scope.launch { acceptLoop(socket) }
            ssdpJob = scope.launch { ssdpLoop(host, socket.localPort, friendlyName) }
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isRunning = false,
                lastError = e.message ?: "Failed to start local server",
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
        _state.value = _state.value.copy(
            isRunning = false,
            activeStreams = 0,
        )
    }

    fun currentPairingInfo(): TvPairingInfo {
        val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
        val port = _state.value.port
        val code = store.pairingCodeFlow.value
        val nameEncoded = URLEncoder.encode(store.deviceName, "UTF-8")
        val deepLink = "yokai://pair?host=$host&port=$port&code=$code&name=$nameEncoded&id=${store.deviceId}"
        return TvPairingInfo(
            deviceId = store.deviceId,
            deviceName = store.deviceName,
            host = host,
            port = port,
            pairingCode = code,
            deepLinkUri = deepLink,
        )
    }

    suspend fun buildSyncEnvelope(): TvLinkSyncEnvelope {
        val lowRamTv = store.deviceRoleFlow.value == TvLinkDeviceRole.TV && TvLowRamConfig.isLowRam(context)
        val b64 = if (lowRamTv) {
            null
        } else {
            runCatching {
                val baos = ByteArrayOutputStream()
                ZipOutputStream(baos).use { zip ->
                    backupRepository.createBackup(
                        output = zip,
                        progress = null,
                        format = BackupRepository.ExportFormat.KOTOTORO,
                    )
                }
                Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            }.getOrNull()
        }
        val manifest = scanner.scanManifest()
        val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
        _state.value = _state.value.copy(localFileCount = manifest.size, host = host)
        return TvLinkSyncEnvelope(
            account = store.currentAccountFlow.value,
            sourceDeviceId = store.deviceId,
            sourceDeviceName = store.deviceName,
            sourcePort = _state.value.port,
            backupZipBase64 = b64,
            localFiles = manifest,
        )
    }

    suspend fun applySyncEnvelope(envelope: TvLinkSyncEnvelope, remoteHost: String) {
        envelope.account?.let { store.applySyncedAccount(it) }
        envelope.backupZipBase64?.takeIf { it.isNotBlank() }?.let { encoded ->
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                backupRepository.restoreBackup(
                    input = zip,
                    sections = SYNC_SECTIONS,
                    progress = null,
                    restoreMode = BackupRepository.RestoreMode.MERGE,
                    preserveLocalSources = true,
                )
            }
        }
        if (envelope.localFiles.isNotEmpty()) {
            val mapped = envelope.localFiles.map { entry ->
                RemoteLocalItem(
                    id = entry.id,
                    title = entry.title,
                    fileName = entry.fileName,
                    relativeGroup = entry.relativeGroup,
                    mimeType = entry.mimeType,
                    sizeBytes = entry.sizeBytes,
                    lastModified = entry.lastModified,
                    mediaKind = entry.mediaKind,
                    streamUrl = "http://$remoteHost:${envelope.sourcePort}/api/stream/${entry.id}",
                    hostDeviceName = envelope.sourceDeviceName,
                    hostAddress = remoteHost,
                )
            }
            store.replaceRemoteLocalItems(mapped)
        }
        store.updateDeviceLastSynced(envelope.sourceDeviceId)
    }

    private suspend fun acceptLoop(server: ServerSocket) {
        while (server.isClosed.not()) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            }
            scope.launch {
                runCatching {
                    client.tcpNoDelay = true
                    client.sendBufferSize = STREAM_BUFFER_SIZE
                    client.soTimeout = 30_000
                    handleClient(client)
                }.also {
                    runCatching { client.close() }
                }
            }
        }
    }

    private suspend fun handleClient(socket: Socket) {
        val streamBufferBytes = TvLowRamConfig.streamBufferBytes(context)
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream(), streamBufferBytes)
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
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, TvLowRamConfig.maxSyncBodyBytes(context)) ?: 0
        val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
        val remoteHost = socket.inetAddress?.hostAddress ?: "127.0.0.1"

        when {
            rawPath == "/upnp/desc.xml" -> writeText(output, 200, "OK", "text/xml; charset=utf-8", buildDeviceDescriptionXml())
            rawPath == "/upnp/cds_scpd.xml" -> writeText(output, 200, "OK", "text/xml; charset=utf-8", buildCdsScpdXml())
            rawPath == "/upnp/control/cds" && method == "POST" -> {
                val manifest = scanner.scanManifest()
                writeText(output, 200, "OK", "text/xml; charset=utf-8", buildSoapBrowseResponse(manifest))
            }
            rawPath == "/api/info" && method == "GET" -> {
                val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
                val port = _state.value.port
                val info = TvLinkServerInfo(
                    deviceId = store.deviceId,
                    deviceName = store.deviceName,
                    role = store.deviceRoleFlow.value,
                    host = host,
                    port = port,
                    upnpFriendlyName = _state.value.friendlyName,
                    dlnaDescriptionUrl = "http://$host:$port/upnp/desc.xml",
                    accountDisplayName = store.currentAccountFlow.value?.displayName,
                    localFileCount = scanner.scanManifest().size,
                )
                writeText(output, 200, "OK", "application/json", json.encodeToString(info))
            }
            rawPath == "/api/library" && method == "GET" -> {
                if (!store.isValidPairToken(headers["x-tvlink-token"])) {
                    writeText(output, 401, "Unauthorized", "application/json", """{"error":"invalid_token"}""")
                    return
                }
                val manifest = scanner.scanManifest()
                writeText(output, 200, "OK", "application/json", json.encodeToString(manifest))
            }
            rawPath == "/api/pair" && method == "POST" -> {
                val req = runCatching {
                    json.decodeFromString<TvLinkPairRequest>(bodyBytes.toString(StandardCharsets.UTF_8))
                }.getOrNull()
                if (req == null) {
                    writeText(output, 400, "Bad Request", "application/json", """{"accepted":false,"message":"Invalid JSON"}""")
                    return
                }
                if (!store.verifyPairingCode(req.pairingCode)) {
                    val denied = TvLinkPairResponse(accepted = false, message = "Invalid 6-digit pairing code")
                    writeText(output, 403, "Forbidden", "application/json", json.encodeToString(denied))
                    return
                }
                val token = store.generatePairToken()
                store.upsertLinkedDevice(
                    LinkedTvDevice(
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
                val replyEnvelope = buildSyncEnvelope()
                val ok = TvLinkPairResponse(
                    accepted = true,
                    message = "Linked with ${store.deviceName}",
                    serverDeviceId = store.deviceId,
                    serverDeviceName = store.deviceName,
                    serverRole = store.deviceRoleFlow.value,
                    serverPort = _state.value.port,
                    pairToken = token,
                    account = store.currentAccountFlow.value,
                    syncEnvelope = replyEnvelope,
                )
                writeText(output, 200, "OK", "application/json", json.encodeToString(ok))
            }
            rawPath == "/api/sync" && method == "POST" -> {
                if (!store.isValidPairToken(headers["x-tvlink-token"])) {
                    writeText(output, 401, "Unauthorized", "application/json", """{"error":"invalid_token"}""")
                    return
                }
                val incoming = runCatching {
                    json.decodeFromString<TvLinkSyncEnvelope>(bodyBytes.toString(StandardCharsets.UTF_8))
                }.getOrNull()
                if (incoming != null) {
                    applySyncEnvelope(incoming, remoteHost)
                }
                val outgoing = buildSyncEnvelope()
                writeText(output, 200, "OK", "application/json", json.encodeToString(outgoing))
            }
            rawPath.startsWith("/api/stream/") && (method == "GET" || method == "HEAD") -> {
                val id = rawPath.removePrefix("/api/stream/").trim()
                val file = scanner.resolveFile(id)
                if (file == null) {
                    writeText(output, 404, "Not Found", "text/plain", "File not found")
                    return
                }
                streamFile(output, file, headers["range"], headOnly = method == "HEAD")
            }
            else -> writeText(output, 404, "Not Found", "text/plain", "Not Found")
        }
    }

    private fun streamFile(
        output: BufferedOutputStream,
        file: File,
        rangeHeader: String?,
        headOnly: Boolean,
    ) {
        val total = file.length()
        val mime = scanner.scanManifest().firstOrNull { it.fileName == file.name && it.sizeBytes == total }?.mimeType
            ?: "application/octet-stream"
        var start = 0L
        var end = (total - 1L).coerceAtLeast(0L)
        var partial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val startStr = spec.substring(0, dash).trim()
                val endStr = spec.substring(dash + 1).trim()
                val parsedStart = startStr.toLongOrNull()
                val parsedEnd = endStr.toLongOrNull()
                if (parsedStart != null) {
                    start = parsedStart.coerceIn(0L, (total - 1L).coerceAtLeast(0L))
                    end = (parsedEnd ?: (total - 1L)).coerceIn(start, (total - 1L).coerceAtLeast(0L))
                    partial = true
                } else if (parsedEnd != null && parsedEnd > 0L) {
                    start = (total - parsedEnd).coerceAtLeast(0L)
                    end = (total - 1L).coerceAtLeast(0L)
                    partial = true
                }
            }
        }
        val contentLength = if (total == 0L) 0L else (end - start + 1L)
        val statusLine = if (partial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val headers = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: ").append(mime).append("\r\n")
            append("Content-Length: ").append(contentLength).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (partial) {
                append("Content-Range: bytes ").append(start).append("-").append(end).append("/").append(total).append("\r\n")
            }
            append("transferMode.dlna.org: Streaming\r\n")
            append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
        if (headOnly || contentLength <= 0L) return

        val current = activeStreams.incrementAndGet()
        _state.value = _state.value.copy(activeStreams = current)
        val bufSize = TvLowRamConfig.streamBufferBytes(context)
        try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buffer = ByteArray(bufSize)
                var remaining = contentLength
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = raf.read(buffer, 0, toRead)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                }
                output.flush()
            }
        } finally {
            val left = activeStreams.decrementAndGet().coerceAtLeast(0)
            _state.value = _state.value.copy(activeStreams = left)
        }
    }

    private suspend fun ssdpLoop(host: String, port: Int, friendlyName: String) {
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
        val notifyMsg = buildString {
            append("NOTIFY * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
            append("CACHE-CONTROL: max-age=1800\r\n")
            append("LOCATION: $location\r\n")
            append("NT: urn:schemas-upnp-org:device:MediaServer:1\r\n")
            append("NTS: ssdp:alive\r\n")
            append("SERVER: Android/UPnP/1.0 YokaiTvLink/1.0 ($friendlyName)\r\n")
            append("USN: $usn\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        var lastNotify = 0L
        val buffer = ByteArray(2048)
        try {
            while (scope.isActive && serverSocket?.isClosed == false) {
                val now = System.currentTimeMillis()
                if (now - lastNotify > 20_000L) {
                    runCatching { socket.send(DatagramPacket(notifyMsg, notifyMsg.size, group, SSDP_PORT)) }
                    lastNotify = now
                }
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.US_ASCII)
                    if (msg.startsWith("M-SEARCH") && (msg.contains("ssdp:all") || msg.contains("MediaServer") || msg.contains("YokaiTvLink"))) {
                        val response = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("CACHE-CONTROL: max-age=1800\r\n")
                            append("EXT:\r\n")
                            append("LOCATION: $location\r\n")
                            append("SERVER: Android/UPnP/1.0 YokaiTvLink/1.0\r\n")
                            append("ST: urn:schemas-upnp-org:device:MediaServer:1\r\n")
                            append("USN: $usn\r\n")
                            append("X-YOKAI-DEVICE: ${store.deviceId}\r\n\r\n")
                        }.toByteArray(StandardCharsets.US_ASCII)
                        runCatching {
                            socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
                        }
                    }
                } catch (_: Exception) {
                    // Timeout allows periodic NOTIFY loop to run cleanly.
                }
            }
        } finally {
            runCatching { socket.leaveGroup(group) }
            runCatching { socket.close() }
            releaseMulticastLock()
        }
    }

    private fun buildDeviceDescriptionXml(): String {
        val name = escapeXml(_state.value.friendlyName)
        return """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
    <friendlyName>$name</friendlyName>
    <manufacturer>Yokai</manufacturer>
    <modelName>Yokai Local Media Server</modelName>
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
    }

    private fun buildCdsScpdXml(): String = """<?xml version="1.0" encoding="utf-8"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <actionList>
    <action>
      <name>Browse</name>
      <argumentList>
        <argument><name>ObjectID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_ObjectID</relatedStateVariable></argument>
        <argument><name>Result</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_Result</relatedStateVariable></argument>
        <argument><name>NumberReturned</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument>
        <argument><name>TotalMatches</name><direction>out</direction><relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument>
      </argumentList>
    </action>
  </actionList>
</scpd>"""

    private fun buildSoapBrowseResponse(entries: List<LocalFileManifestEntry>): String {
        val host = _state.value.host ?: findLocalIpv4Address() ?: "127.0.0.1"
        val port = _state.value.port
        val didl = buildString {
            append("""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""")
            entries.forEach { entry ->
                val url = "http://$host:$port/api/stream/${entry.id}"
                val itemClass = when (entry.mediaKind) {
                    "video" -> "object.item.videoItem"
                    "audio" -> "object.item.audioItem"
                    "image" -> "object.item.imageItem"
                    else -> "object.item"
                }
                append("""<item id="${entry.id}" parentID="0" restricted="1">""")
                append("""<dc:title>${escapeXml(entry.title)}</dc:title>""")
                append("""<upnp:class>$itemClass</upnp:class>""")
                append("""<res size="${entry.sizeBytes}" protocolInfo="http-get:*:${entry.mimeType}:DLNA.ORG_OP=01;DLNA.ORG_CI=0">${escapeXml(url)}</res>""")
                append("""</item>""")
            }
            append("""</DIDL-Lite>""")
        }
        return """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
      <Result>${escapeXml(didl)}</Result>
      <NumberReturned>${entries.size}</NumberReturned>
      <TotalMatches>${entries.size}</TotalMatches>
      <UpdateID>1</UpdateID>
    </u:BrowseResponse>
  </s:Body>
</s:Envelope>"""
    }

    private fun writeText(
        output: BufferedOutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String,
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(code).append(" ").append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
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
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) buf else buf.copyOf(offset)
    }

    private fun acquireMulticastLock() {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        if (multicastLock == null) {
            multicastLock = wifi.createMulticastLock("yokai_tvlink_ssdp").apply {
                setReferenceCounted(false)
            }
        }
        runCatching { multicastLock?.acquire() }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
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
        private const val STREAM_BUFFER_SIZE = 128 * 1024
        private const val MAX_BODY_BYTES = 24 * 1024 * 1024

        val SYNC_SECTIONS: Set<BackupSection> = setOf(
            BackupSection.INDEX,
            BackupSection.CATEGORIES,
            BackupSection.CONTENTS,
            BackupSection.HISTORY,
            BackupSection.FAVOURITES,
            BackupSection.BOOKMARKS,
            BackupSection.SOURCES,
            BackupSection.SOURCE_ORIGINS,
            BackupSection.TRACKS,
            BackupSection.SCROBBLING,
            BackupSection.SETTINGS,
        )

        fun findLocalIpv4Address(): String? {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList()
                    ?.filter { it.isUp && !it.isLoopback }
                    ?.flatMap { it.inetAddresses.toList() }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress
            }.getOrNull()
        }
    }
}
