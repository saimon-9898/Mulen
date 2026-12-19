package app.yokai.reader.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaFormat(val label: String, val unitWord: String) {
    MANGA("Manga", "Ch."),
    LIGHT_NOVEL("Light Novel", "Vol."),
    ANIME("Anime", "Ep.")
}

@Serializable
enum class DeviceRole(val label: String) {
    PHONE("Phone"),
    TV("TV")
}

@Serializable
data class AccountDto(
    val id: String,
    val email: String,
    val displayName: String,
    val avatarHue: Int,
    val createdAt: Long
)

@Serializable
data class HistoryDto(
    val mediaId: String,
    val unitNumber: Int,
    val unitTitle: String,
    val progressPercent: Int,
    val lastReadAt: Long,
    val deviceOrigin: String
)

@Serializable
data class BookmarkDto(
    val id: String,
    val mediaId: String,
    val mediaTitle: String,
    val unitNumber: Int,
    val unitTitle: String,
    val pageOrPosition: Int,
    val note: String,
    val createdAt: Long
)

@Serializable
data class MediaSyncDto(
    val id: String,
    val title: String,
    val subtitle: String,
    val author: String,
    val synopsis: String,
    val format: String,
    val coverResName: String,
    val totalUnits: Int,
    val unitLabel: String,
    val rating: Float,
    val tagsCsv: String,
    val isFavorite: Boolean,
    val isDownloaded: Boolean,
    val localFileSizeBytes: Long,
    val mimeType: String,
    val latestUpdateTitle: String,
    val updatedAt: Long,
    val streamPath: String? = null
)

@Serializable
data class SyncPayload(
    val protocolVersion: Int = 1,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val sourceRole: String,
    val sourceHostIp: String,
    val sourceServerPort: Int,
    val pairingCode: String,
    val syncedAt: Long = System.currentTimeMillis(),
    val account: AccountDto,
    val mediaItems: List<MediaSyncDto>,
    val history: List<HistoryDto>,
    val bookmarks: List<BookmarkDto>
)

@Serializable
data class PairRequest(
    val pairingCode: String,
    val senderDeviceId: String,
    val senderDeviceName: String,
    val senderHostIp: String,
    val senderPort: Int,
    val payload: SyncPayload
)

@Serializable
data class PairResponse(
    val accepted: Boolean,
    val message: String,
    val tvDeviceId: String = "",
    val tvDeviceName: String = "",
    val tvHostIp: String = "",
    val tvPort: Int = 0
)

@Serializable
data class ServerInfoDto(
    val deviceId: String,
    val deviceName: String,
    val role: String,
    val hostIp: String,
    val port: Int,
    val pairingCode: String,
    val upnpEnabled: Boolean,
    val accountEmail: String?,
    val downloadedCount: Int,
    val serverUrl: String
)

data class TvPairingInfo(
    val deviceId: String,
    val deviceName: String,
    val hostIp: String,
    val port: Int,
    val pairingCode: String
) {
    val qrUri: String
        get() = "yokai://pair?host=$hostIp&port=$port&code=$pairingCode&name=${
            java.net.URLEncoder.encode(deviceName, "UTF-8")
        }&id=$deviceId"

    val formattedCode: String
        get() = if (pairingCode.length == 6) {
            "${pairingCode.substring(0, 3)}-${pairingCode.substring(3, 6)}"
        } else pairingCode
}

data class DiscoveredTv(
    val deviceId: String,
    val deviceName: String,
    val hostIp: String,
    val port: Int,
    val role: String,
    val pairingCode: String,
    val upnpLocation: String
)

data class UpnpServerStatus(
    val isRunning: Boolean = false,
    val hostIp: String = "127.0.0.1",
    val port: Int = 8899,
    val ssdpActive: Boolean = false,
    val activeStreams: Int = 0,
    val bytesServed: Long = 0L,
    val sharedItemCount: Int = 0,
    val lastClient: String? = null,
    val lastError: String? = null
) {
    val baseUrl: String get() = "http://$hostIp:$port"
    val descXmlUrl: String get() = "$baseUrl/upnp/desc.xml"
}
