package app.yokai.reader.server

import android.net.Uri
import app.yokai.reader.data.model.DiscoveredTv
import app.yokai.reader.data.model.PairRequest
import app.yokai.reader.data.model.PairResponse
import app.yokai.reader.data.model.ServerInfoDto
import app.yokai.reader.data.model.SyncPayload
import app.yokai.reader.data.model.TvPairingInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

object TvLinkClient {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun parsePairingUri(raw: String): TvPairingInfo? {
        return try {
            val uri = Uri.parse(raw.trim())
            if (uri.scheme != "yokai" || uri.host != "pair") return null
            val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return null
            val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8899
            val code = uri.getQueryParameter("code")?.takeIf { it.length == 6 } ?: return null
            val name = uri.getQueryParameter("name") ?: "Yokai TV"
            val id = uri.getQueryParameter("id") ?: "$host:$port"
            TvPairingInfo(id, name, host, port, code)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun discoverDevicesOnLan(timeoutMs: Int = 2200): List<DiscoveredTv> =
        withContext(Dispatchers.IO) {
            val results = linkedMapOf<String, DiscoveredTv>()
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    soTimeout = 400
                    broadcast = true
                }
                val group = InetAddress.getByName("239.255.255.250")
                val query = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n")
                }.toByteArray(Charsets.UTF_8)

                socket.send(DatagramPacket(query, query.size, group, 1900))
                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)

                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val headers = parseSsdpHeaders(text)
                        val location = headers["location"] ?: continue
                        val hostIp = packet.address?.hostAddress ?: continue
                        val port = headers["x-yokai-port"]?.toIntOrNull()
                            ?: runCatching { URL(location).port }.getOrNull()?.takeIf { it > 0 }
                            ?: 8899
                        val id = headers["usn"]?.substringAfter("uuid:")?.substringBefore("::")
                            ?: "$hostIp:$port"
                        val name = headers["x-yokai-name"] ?: "DLNA Device ($hostIp)"
                        val role = headers["x-yokai-role"] ?: "TV"
                        val code = headers["x-yokai-code"] ?: ""
                        results[id] = DiscoveredTv(
                            deviceId = id,
                            deviceName = name,
                            hostIp = hostIp,
                            port = port,
                            role = role,
                            pairingCode = code,
                            upnpLocation = location
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue listening until deadline
                    }
                }
            } catch (_: Exception) {
                // LAN multicast may be restricted in emulator/sandbox
            } finally {
                runCatching { socket?.close() }
            }
            results.values.toList()
        }

    suspend fun fetchServerInfo(hostIp: String, port: Int): Result<ServerInfoDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("http://$hostIp:$port/api/info")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3500
                    readTimeout = 3500
                }
                conn.useResponse { code, text ->
                    if (code !in 200..299) error("Device responded with HTTP $code")
                    json.decodeFromString<ServerInfoDto>(text)
                }
            }
        }

    suspend fun pairWithTv(
        hostIp: String,
        port: Int,
        request: PairRequest
    ): Result<PairResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL("http://$hostIp:$port/api/pair")
            val bodyBytes = json.encodeToString(request).toByteArray(Charsets.UTF_8)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4500
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(bodyBytes.size)
            }
            conn.outputStream.use { it.write(bodyBytes) }
            conn.useResponse { _, text ->
                json.decodeFromString<PairResponse>(text)
            }
        }
    }

    suspend fun pushSync(
        hostIp: String,
        port: Int,
        payload: SyncPayload
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL("http://$hostIp:$port/api/sync")
            val bodyBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(bodyBytes.size)
            }
            conn.outputStream.use { it.write(bodyBytes) }
            conn.useResponse { code, _ ->
                if (code !in 200..299) error("Sync failed with HTTP $code")
            }
        }
    }

    suspend fun fetchRemoteTextPreview(streamUrl: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL(streamUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 5000
                    setRequestProperty("Range", "bytes=0-32768")
                }
                conn.useResponse { code, text ->
                    if (code !in 200..299 && code != 206) error("Stream HTTP $code")
                    text
                }
            }
        }

    private fun parseSsdpHeaders(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        raw.split("\r\n").forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                map[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        return map
    }

    private inline fun <T> HttpURLConnection.useResponse(block: (Int, String) -> T): T {
        return try {
            val code = responseCode
            val stream = if (code in 200..299) inputStream else errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            block(code, text)
        } finally {
            disconnect()
        }
    }
}
