package app.yokai.tv.server

import android.net.Uri
import app.yokai.tv.data.DeviceRole
import app.yokai.tv.data.DiscoveredDevice
import app.yokai.tv.data.LinkedDevice
import app.yokai.tv.data.PairRequest
import app.yokai.tv.data.PairResponse
import app.yokai.tv.data.PairingInfo
import app.yokai.tv.data.ServerInfo
import app.yokai.tv.data.SyncEnvelope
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
import java.nio.charset.StandardCharsets

object TvLinkClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun parsePairingUri(raw: String): PairingInfo? {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "yokai" || uri.host != "pair") return null
        val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return null
        val port = uri.getQueryParameter("port")?.toIntOrNull() ?: TvLinkUpnpServer.DEFAULT_PORT
        val code = uri.getQueryParameter("code")?.filter { it.isDigit() } ?: return null
        if (code.length != 6) return null
        return PairingInfo(
            deviceId = uri.getQueryParameter("id").orEmpty().ifBlank { "$host:$port" },
            deviceName = uri.getQueryParameter("name").orEmpty().ifBlank { "Yokai TV" },
            host = host,
            port = port,
            pairingCode = code,
            deepLinkUri = raw.trim(),
        )
    }

    suspend fun discoverPeers(timeoutMs: Int = 2500): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, DiscoveredDevice>()
        val msg = "M-SEARCH * HTTP/1.1\r\nHOST: ${TvLinkUpnpServer.SSDP_ADDRESS}:${TvLinkUpnpServer.SSDP_PORT}\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
            .toByteArray(StandardCharsets.US_ASCII)
        val socket = runCatching { DatagramSocket().apply { broadcast = true; soTimeout = 500 } }.getOrNull()
            ?: return@withContext emptyList()
        try {
            socket.send(DatagramPacket(msg, msg.size, InetAddress.getByName(TvLinkUpnpServer.SSDP_ADDRESS), TvLinkUpnpServer.SSDP_PORT))
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, StandardCharsets.US_ASCII)
                    if (!text.contains("YokaiTV", ignoreCase = true)) continue
                    val location = text.lineSequence().firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim() ?: continue
                    val locUri = runCatching { Uri.parse(location) }.getOrNull() ?: continue
                    val host = locUri.host ?: packet.address.hostAddress ?: continue
                    val port = if (locUri.port > 0) locUri.port else TvLinkUpnpServer.DEFAULT_PORT
                    val info = fetchInfo(host, port)
                    val key = info?.deviceId ?: "$host:$port"
                    found[key] = DiscoveredDevice(
                        deviceId = key,
                        deviceName = info?.deviceName ?: "Yokai Device",
                        host = host,
                        port = port,
                        role = info?.role ?: DeviceRole.TV,
                    )
                } catch (_: SocketTimeoutException) {
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket.close() }
        }
        found.values.toList()
    }

    private fun fetchInfo(host: String, port: Int): ServerInfo? = runCatching {
        val conn = (URL("http://$host:$port/api/info").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 2000
            readTimeout = 2000
        }
        try {
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                json.decodeFromString<ServerInfo>(body)
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    suspend fun pair(host: String, port: Int, request: PairRequest): Result<PairResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(request).toByteArray(StandardCharsets.UTF_8)
            val conn = (URL("http://$host:$port/api/pair").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setFixedLengthStreamingMode(payload.size)
            }
            try {
                conn.outputStream.use { it.write(payload) }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val resp = json.decodeFromString<PairResponse>(body)
                if (!resp.accepted) throw IllegalStateException(resp.message.ifBlank { "Pairing rejected" })
                resp
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun sync(device: LinkedDevice, outgoing: SyncEnvelope): Result<SyncEnvelope> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(outgoing).toByteArray(StandardCharsets.UTF_8)
            val conn = (URL("http://${device.host}:${device.port}/api/sync").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-TVLink-Token", device.pairToken)
                setFixedLengthStreamingMode(payload.size)
            }
            try {
                conn.outputStream.use { it.write(payload) }
                if (conn.responseCode !in 200..299) throw IllegalStateException("Sync failed (HTTP ${conn.responseCode})")
                val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                json.decodeFromString<SyncEnvelope>(body)
            } finally {
                conn.disconnect()
            }
        }
    }
}
