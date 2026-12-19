package app.yokai.reader.server

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.data.model.PairRequest
import app.yokai.reader.data.model.PairResponse
import app.yokai.reader.data.model.ServerInfoDto
import app.yokai.reader.data.model.SyncPayload
import app.yokai.reader.data.model.UpnpServerStatus
import app.yokai.reader.data.repository.YokaiRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Embedded HTTP/1.1 Byte-Range (206) Streaming Server + UPnP/DLNA SSDP MediaServer
 * + LAN TV Pairing & Sync endpoints.
 */
class YokaiUpnpServer(
    private val context: Context,
    private val repository: YokaiRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val clientPool = Executors.newCachedThreadPool()

    private val _status = MutableStateFlow(UpnpServerStatus())
    val status: StateFlow<UpnpServerStatus> = _status.asStateFlow()

    private val activeStreams = AtomicInteger(0)
    private val totalBytesServed = AtomicLong(0L)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var multicastSocket: MulticastSocket? = null

    @Volatile
    private var multicastLock: WifiManager.MulticastLock? = null

    private var httpJob: Job? = null
    private var ssdpListenJob: Job? = null
    private var ssdpNotifyJob: Job? = null

    private var boundPort: Int = 8899

    @Synchronized
    fun start(preferredPort: Int = 8899) {
        if (_status.value.isRunning) return
        val localIp = NetworkUtils.getLocalIpv4Address()

        val socket = openServerSocket(preferredPort)
        if (socket == null) {
            _status.update { it.copy(isRunning = false, lastError = "Could not bind HTTP port $preferredPort") }
            return
        }
        serverSocket = socket
        boundPort = socket.localPort

        _status.value = UpnpServerStatus(
            isRunning = true,
            hostIp = localIp,
            port = boundPort,
            ssdpActive = false,
            activeStreams = 0,
            bytesServed = totalBytesServed.get(),
            sharedItemCount = 0,
            lastError = null
        )

        scope.launch { refreshSharedCount() }

        httpJob = scope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    clientPool.execute { handleHttpClient(client) }
                } catch (_: SocketTimeoutException) {
                    // keep listening
                } catch (e: Exception) {
                    if (isActive && !socket.isClosed) {
                        Log.w(TAG, "HTTP accept error: ${e.message}")
                    }
                    break
                }
            }
        }

        startSsdp()
    }

    @Synchronized
    fun stop() {
        httpJob?.cancel()
        ssdpListenJob?.cancel()
        ssdpNotifyJob?.cancel()
        httpJob = null
        ssdpListenJob = null
        ssdpNotifyJob = null

        runCatching { serverSocket?.close() }
        serverSocket = null

        runCatching { sendSsdpByeBye() }
        runCatching { multicastSocket?.close() }
        multicastSocket = null

        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null

        _status.update {
            it.copy(isRunning = false, ssdpActive = false, activeStreams = 0)
        }
    }

    suspend fun refreshSharedCount() {
        val count = repository.getOwnDownloadedMediaOnce().size
        val ip = NetworkUtils.getLocalIpv4Address()
        _status.update { it.copy(sharedItemCount = count, hostIp = ip) }
    }

    private fun openServerSocket(preferredPort: Int): ServerSocket? {
        val portsToTry = listOf(preferredPort, preferredPort + 1, preferredPort + 2, 0)
        for (p in portsToTry) {
            try {
                return ServerSocket().apply {
                    reuseAddress = true
                    receiveBufferSize = 256 * 1024
                    bind(InetSocketAddress("0.0.0.0", p))
                }
            } catch (_: Exception) {
                // try next port
            }
        }
        return null
    }

    private fun startSsdp() {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        runCatching {
            multicastLock = wifiManager?.createMulticastLock("yokai_upnp_ssdp")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        ssdpListenJob = scope.launch {
            try {
                val group = InetAddress.getByName(SSDP_ADDRESS)
                val ms = MulticastSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(SSDP_PORT))
                    soTimeout = 3000
                    joinGroup(group)
                }
                multicastSocket = ms
                _status.update { it.copy(ssdpActive = true) }

                val buffer = ByteArray(2048)
                while (isActive && !ms.isClosed) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        ms.receive(packet)
                        val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        if (msg.startsWith("M-SEARCH", ignoreCase = true)) {
                            val isRelevant = msg.contains("ssdp:all", true) ||
                                msg.contains("upnp:rootdevice", true) ||
                                msg.contains("MediaServer", true) ||
                                msg.contains("ContentDirectory", true) ||
                                msg.contains("yokai", true)
                            if (isRelevant) {
                                sendSsdpSearchResponse(packet.address, packet.port)
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        // normal polling
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "SSDP listener unavailable on this interface: ${e.message}")
                _status.update { it.copy(ssdpActive = false) }
            }
        }

        ssdpNotifyJob = scope.launch {
            while (isActive) {
                runCatching { sendSsdpAlive() }
                delay(15_000L)
            }
        }
    }

    private suspend fun sendSsdpAlive() {
        val (deviceId, _, _) = repository.prefs.ensureDeviceIdentity()
        val ip = NetworkUtils.getLocalIpv4Address()
        val location = "http://$ip:$boundPort/upnp/desc.xml"
        val targets = listOf(
            "upnp:rootdevice",
            "urn:schemas-upnp-org:device:MediaServer:1",
            "urn:schemas-upnp-org:service:ContentDirectory:1",
            "urn:yokai-app:device:Companion:1"
        )
        val socket = multicastSocket ?: return
        val group = InetAddress.getByName(SSDP_ADDRESS)
        for (nt in targets) {
            val payload = buildString {
                append("NOTIFY * HTTP/1.1\r\n")
                append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
                append("CACHE-CONTROL: max-age=1800\r\n")
                append("LOCATION: $location\r\n")
                append("NT: $nt\r\n")
                append("NTS: ssdp:alive\r\n")
                append("SERVER: Android/16 UPnP/1.1 YokaiMediaServer/1.0\r\n")
                append("USN: uuid:$deviceId::$nt\r\n\r\n")
            }.toByteArray(Charsets.UTF_8)
            runCatching {
                socket.send(DatagramPacket(payload, payload.size, group, SSDP_PORT))
            }
        }
    }

    private fun sendSsdpByeBye() {
        val socket = multicastSocket ?: return
        val group = InetAddress.getByName(SSDP_ADDRESS)
        val payload = buildString {
            append("NOTIFY * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
            append("NT: urn:schemas-upnp-org:device:MediaServer:1\r\n")
            append("NTS: ssdp:byebye\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        runCatching {
            socket.send(DatagramPacket(payload, payload.size, group, SSDP_PORT))
        }
    }

    private suspend fun sendSsdpSearchResponse(targetAddr: InetAddress, targetPort: Int) {
        val (deviceId, deviceName, pairingCode) = repository.prefs.ensureDeviceIdentity()
        val role = repository.prefs.deviceRoleFlow.first()
        val ip = NetworkUtils.getLocalIpv4Address()
        val location = "http://$ip:$boundPort/upnp/desc.xml"
        val response = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("CACHE-CONTROL: max-age=1800\r\n")
            append("EXT:\r\n")
            append("LOCATION: $location\r\n")
            append("SERVER: Android/16 UPnP/1.1 YokaiMediaServer/1.0\r\n")
            append("ST: urn:schemas-upnp-org:device:MediaServer:1\r\n")
            append("USN: uuid:$deviceId::urn:schemas-upnp-org:device:MediaServer:1\r\n")
            append("X-YOKAI-NAME: $deviceName\r\n")
            append("X-YOKAI-ROLE: ${role.name}\r\n")
            append("X-YOKAI-CODE: $pairingCode\r\n")
            append("X-YOKAI-PORT: $boundPort\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        runCatching {
            multicastSocket?.send(DatagramPacket(response, response.size, targetAddr, targetPort))
        }
    }

    private fun handleHttpClient(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 15_000
                sock.sendBufferSize = 256 * 1024
                val input = BufferedInputStream(sock.getInputStream())
                val output = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)

                val headerText = readHeaders(input) ?: return
                val lines = headerText.split("\r\n")
                if (lines.isEmpty()) return
                val requestParts = lines[0].split(" ")
                if (requestParts.size < 2) return
                val method = requestParts[0].uppercase()
                val rawPath = requestParts[1].substringBefore("?")

                val headers = mutableMapOf<String, String>()
                for (i in 1 until lines.size) {
                    val idx = lines[i].indexOf(':')
                    if (idx > 0) {
                        headers[lines[i].substring(0, idx).trim().lowercase()] =
                            lines[i].substring(idx + 1).trim()
                    }
                }

                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (contentLength > 0 && contentLength <= 10 * 1024 * 1024) {
                    readFixedBytes(input, contentLength).toString(Charsets.UTF_8)
                } else ""

                val clientHost = sock.inetAddress?.hostAddress ?: "unknown"
                _status.update { it.copy(lastClient = clientHost) }

                kotlinx.coroutines.runBlocking {
                    routeRequest(method, rawPath, headers, body, output)
                }
                output.flush()
            } catch (e: Exception) {
                Log.w(TAG, "HTTP handler error: ${e.message}")
            }
        }
    }

    private suspend fun routeRequest(
        method: String,
        path: String,
        headers: Map<String, String>,
        body: String,
        output: BufferedOutputStream
    ) {
        when {
            method == "GET" && path == "/api/info" -> {
                val (deviceId, deviceName, code) = repository.prefs.ensureDeviceIdentity()
                val role = repository.prefs.deviceRoleFlow.first()
                val account = repository.activeAccountFlow.first()
                val downloadedCount = repository.getOwnDownloadedMediaOnce().size
                val ip = NetworkUtils.getLocalIpv4Address()
                val info = ServerInfoDto(
                    deviceId = deviceId,
                    deviceName = deviceName,
                    role = role.name,
                    hostIp = ip,
                    port = boundPort,
                    pairingCode = code,
                    upnpEnabled = _status.value.ssdpActive,
                    accountEmail = account?.email,
                    downloadedCount = downloadedCount,
                    serverUrl = "http://$ip:$boundPort"
                )
                writeResponse(output, "200 OK", "application/json", json.encodeToString(info).toByteArray())
            }

            method == "GET" && path == "/api/library" -> {
                val ip = NetworkUtils.getLocalIpv4Address()
                val items = repository.getOwnDownloadedMediaOnce().map {
                    mapOf(
                        "id" to it.id,
                        "title" to it.title,
                        "format" to it.format,
                        "mimeType" to it.mimeType,
                        "sizeBytes" to it.localFileSizeBytes.toString(),
                        "streamUrl" to "http://$ip:$boundPort/api/stream/${it.id}"
                    )
                }
                writeResponse(output, "200 OK", "application/json", json.encodeToString(items).toByteArray())
            }

            method == "GET" && path == "/api/sync" -> {
                val ip = NetworkUtils.getLocalIpv4Address()
                val payload = repository.buildSyncPayload(ip, boundPort)
                writeResponse(output, "200 OK", "application/json", json.encodeToString(payload).toByteArray())
            }

            method == "POST" && path == "/api/pair" -> {
                val req = runCatching { json.decodeFromString<PairRequest>(body) }.getOrNull()
                if (req == null) {
                    val resp = PairResponse(false, "Invalid pairing request payload.")
                    writeResponse(output, "400 Bad Request", "application/json", json.encodeToString(resp).toByteArray())
                    return
                }
                val (deviceId, deviceName, myCode) = repository.prefs.ensureDeviceIdentity()
                val cleanIncoming = req.pairingCode.replace("-", "").trim()
                if (cleanIncoming != myCode) {
                    val resp = PairResponse(false, "Incorrect 6-digit TV code. Check the code on your TV screen.")
                    writeResponse(output, "403 Forbidden", "application/json", json.encodeToString(resp).toByteArray())
                    return
                }
                repository.applyIncomingSyncPayload(req.payload)
                refreshSharedCount()
                val ip = NetworkUtils.getLocalIpv4Address()
                val resp = PairResponse(
                    accepted = true,
                    message = "Linked with $deviceName! Account, history, favorites, bookmarks & local storage synced.",
                    tvDeviceId = deviceId,
                    tvDeviceName = deviceName,
                    tvHostIp = ip,
                    tvPort = boundPort
                )
                writeResponse(output, "200 OK", "application/json", json.encodeToString(resp).toByteArray())
            }

            method == "POST" && path == "/api/sync" -> {
                val payload = runCatching { json.decodeFromString<SyncPayload>(body) }.getOrNull()
                if (payload == null) {
                    writeResponse(output, "400 Bad Request", "application/json", """{"ok":false}""".toByteArray())
                    return
                }
                repository.applyIncomingSyncPayload(payload)
                refreshSharedCount()
                writeResponse(output, "200 OK", "application/json", """{"ok":true}""".toByteArray())
            }

            (method == "GET" || method == "HEAD") && path.startsWith("/api/stream/") -> {
                val mediaId = path.removePrefix("/api/stream/").substringBefore("/")
                streamLocalMedia(mediaId, method == "HEAD", headers["range"], output)
            }

            method == "GET" && path == "/upnp/desc.xml" -> {
                val xml = buildDeviceDescriptionXml()
                writeResponse(output, "200 OK", "text/xml; charset=utf-8", xml.toByteArray())
            }

            method == "GET" && path == "/upnp/cds_scpd.xml" -> {
                writeResponse(output, "200 OK", "text/xml; charset=utf-8", CDS_SCPD_XML.toByteArray())
            }

            method == "POST" && path == "/upnp/control/cds" -> {
                val xml = buildSoapBrowseResponse()
                writeResponse(output, "200 OK", "text/xml; charset=utf-8", xml.toByteArray())
            }

            else -> {
                writeResponse(output, "404 Not Found", "text/plain", "Not Found".toByteArray())
            }
        }
    }

    private suspend fun streamLocalMedia(
        mediaId: String,
        headOnly: Boolean,
        rangeHeader: String?,
        output: BufferedOutputStream
    ) {
        val item = repository.getMediaByIdOnce(mediaId)
        val file = item?.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        if (item == null || file == null) {
            writeResponse(output, "404 Not Found", "text/plain", "Media file unavailable".toByteArray())
            return
        }
        val fileLen = file.length()
        val mime = item.mimeType.ifBlank { "application/octet-stream" }

        var start = 0L
        var end = (fileLen - 1L).coerceAtLeast(0L)
        var isPartial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(",")
            val parts = rangeSpec.split("-")
            val s = parts.getOrNull(0)?.trim()?.toLongOrNull()
            val e = parts.getOrNull(1)?.trim()?.toLongOrNull()
            if (s != null) start = s.coerceIn(0L, end)
            if (e != null) end = e.coerceIn(start, end)
            isPartial = true
        }

        val contentLen = if (fileLen == 0L) 0L else (end - start + 1L)
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val headerBuilder = buildString {
            append("$statusLine\r\n")
            append("Content-Type: $mime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $contentLen\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$fileLen\r\n")
            }
            append("transferMode.dlna.org: Streaming\r\n")
            append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headerBuilder.toByteArray(Charsets.UTF_8))

        if (headOnly || contentLen <= 0L) return

        val currentStreams = activeStreams.incrementAndGet()
        _status.update { it.copy(activeStreams = currentStreams) }
        try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(64 * 1024)
                var remaining = contentLen
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = raf.read(buf, 0, toRead)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    remaining -= read
                    val total = totalBytesServed.addAndGet(read.toLong())
                    _status.update { it.copy(bytesServed = total) }
                }
            }
        } finally {
            val left = activeStreams.decrementAndGet().coerceAtLeast(0)
            _status.update { it.copy(activeStreams = left) }
        }
    }

    private suspend fun buildDeviceDescriptionXml(): String {
        val (deviceId, deviceName, _) = repository.prefs.ensureDeviceIdentity()
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <specVersion><major>1</major><minor>0</minor></specVersion>
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
                <friendlyName>${escapeXml(deviceName)} UPnP</friendlyName>
                <manufacturer>Yokai Reader</manufacturer>
                <modelName>Yokai Local MediaServer</modelName>
                <UDN>uuid:$deviceId</UDN>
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
            </root>
        """.trimIndent()
    }

    private suspend fun buildSoapBrowseResponse(): String {
        val ip = NetworkUtils.getLocalIpv4Address()
        val items = repository.getOwnDownloadedMediaOnce()
        val didlItems = items.joinToString("\n") { item ->
            val streamUrl = "http://$ip:$boundPort/api/stream/${item.id}"
            """
            <item id="${escapeXml(item.id)}" parentID="0" restricted="1">
              <dc:title>${escapeXml(item.title)}</dc:title>
              <upnp:class>object.item.videoItem</upnp:class>
              <res protocolInfo="http-get:*:${escapeXml(item.mimeType)}:DLNA.ORG_OP=01" size="${item.localFileSizeBytes}">${escapeXml(streamUrl)}</res>
            </item>
            """.trimIndent()
        }
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">$didlItems</DIDL-Lite>"""
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
                  <Result>${escapeXml(didl)}</Result>
                  <NumberReturned>${items.size}</NumberReturned>
                  <TotalMatches>${items.size}</TotalMatches>
                  <UpdateID>1</UpdateID>
                </u:BrowseResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        status: String,
        contentType: String,
        bytes: ByteArray
    ) {
        val headers = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.UTF_8))
        output.write(bytes)
    }

    private fun readHeaders(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        var cur: Int
        var matched = 0
        while (out.size() < 16384) {
            cur = input.read()
            if (cur == -1) break
            out.write(cur)
            if ((matched == 0 || matched == 2) && cur == '\r'.code) {
                matched++
            } else if ((matched == 1 || matched == 3) && cur == '\n'.code) {
                matched++
                if (matched == 4) return out.toString("UTF-8").trimEnd()
            } else {
                matched = if (cur == '\r'.code) 1 else 0
            }
            prev = cur
        }
        return if (out.size() == 0) null else out.toString("UTF-8")
    }

    private fun readFixedBytes(input: BufferedInputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return out
    }

    private fun escapeXml(raw: String): String {
        return raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    companion object {
        private const val TAG = "YokaiUpnpServer"
        private const val SSDP_ADDRESS = "239.255.255.250"
        private const val SSDP_PORT = 1900

        private val CDS_SCPD_XML = """
            <?xml version="1.0" encoding="utf-8"?>
            <scpd xmlns="urn:schemas-upnp-org:service-1-0">
              <specVersion><major>1</major><minor>0</minor></specVersion>
              <actionList>
                <action><name>Browse</name></action>
              </actionList>
              <serviceStateTable />
            </scpd>
        """.trimIndent()
    }
}
