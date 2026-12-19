package org.skepsun.kototoro.tvlink

import android.net.Uri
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

/**
 * Client-side helpers for discovering Yokai TV/Phone peers over Wi-Fi SSDP,
 * parsing `yokai://pair` QR deep links, pairing with a 6-digit code, and syncing.
 */
object TvLinkClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun parsePairingUri(raw: String): TvPairingInfo? {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "yokai" || uri.host != "pair") return null
        val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return null
        val port = uri.getQueryParameter("port")?.toIntOrNull() ?: TvLinkUpnpServer.DEFAULT_PORT
        val code = uri.getQueryParameter("code")?.filter { it.isDigit() } ?: return null
        if (code.length != 6) return null
        val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() } ?: "Yokai TV"
        val id = uri.getQueryParameter("id")?.takeIf { it.isNotBlank() } ?: "$host:$port"
        return TvPairingInfo(
            deviceId = id,
            deviceName = name,
            host = host,
            port = port,
            pairingCode = code,
            deepLinkUri = raw.trim(),
        )
    }

    suspend fun discoverPeers(timeoutMs: Int = 2500): List<DiscoveredTvDevice> = withContext(Dispatchers.IO) {
        val results = LinkedHashMap<String, DiscoveredTvDevice>()
        val searchMsg = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: ${TvLinkUpnpServer.SSDP_ADDRESS}:${TvLinkUpnpServer.SSDP_PORT}\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        val socket = runCatching {
            DatagramSocket().apply {
                broadcast = true
                soTimeout = 500
            }
        }.getOrNull() ?: return@withContext emptyList()

        try {
            val group = InetAddress.getByName(TvLinkUpnpServer.SSDP_ADDRESS)
            socket.send(DatagramPacket(searchMsg, searchMsg.size, group, TvLinkUpnpServer.SSDP_PORT))
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, StandardCharsets.US_ASCII)
                    if (!text.contains("YokaiTvLink", ignoreCase = true)) continue
                    val location = parseHeader(text, "LOCATION") ?: continue
                    val locUri = runCatching { Uri.parse(location) }.getOrNull() ?: continue
                    val host = locUri.host ?: packet.address.hostAddress ?: continue
                    val port = if (locUri.port > 0) locUri.port else TvLinkUpnpServer.DEFAULT_PORT
                    val info = fetchServerInfo(host, port)
                    val key = info?.deviceId ?: "$host:$port"
                    results[key] = DiscoveredTvDevice(
                        deviceId = key,
                        deviceName = info?.deviceName ?: "Yokai Device",
                        host = host,
                        port = port,
                        descriptionUrl = location,
                        role = info?.role ?: TvLinkDeviceRole.TV,
                    )
                } catch (_: SocketTimeoutException) {
                    // Continue until deadline.
                }
            }
        } catch (_: Exception) {
            // Return whatever was discovered before the socket error.
        } finally {
            runCatching { socket.close() }
        }
        results.values.toList()
    }

    suspend fun fetchServerInfo(host: String, port: Int): TvLinkServerInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("http://$host:$port/api/info").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                    json.decodeFromString<TvLinkServerInfo>(body)
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    suspend fun pair(
        host: String,
        port: Int,
        request: TvLinkPairRequest,
    ): Result<TvLinkPairResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(request).toByteArray(StandardCharsets.UTF_8)
            val conn = (URL("http://$host:$port/api/pair").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setFixedLengthStreamingMode(payload.size)
            }
            try {
                conn.outputStream.use { it.write(payload) }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val resp = json.decodeFromString<TvLinkPairResponse>(body)
                if (!resp.accepted) {
                    throw IllegalStateException(resp.message.ifBlank { "Pairing rejected" })
                }
                resp
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun sync(
        device: LinkedTvDevice,
        outgoing: TvLinkSyncEnvelope,
    ): Result<TvLinkSyncEnvelope> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.encodeToString(outgoing).toByteArray(StandardCharsets.UTF_8)
            val conn = (URL("http://${device.host}:${device.port}/api/sync").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-TVLink-Token", device.pairToken)
                setFixedLengthStreamingMode(payload.size)
            }
            try {
                conn.outputStream.use { it.write(payload) }
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("Sync failed (HTTP ${conn.responseCode})")
                }
                val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                json.decodeFromString<TvLinkSyncEnvelope>(body)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun parseHeader(raw: String, name: String): String? {
        return raw.lineSequence()
            .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
}
