package app.yokai.tv.data

import kotlinx.serialization.Serializable

@Serializable
enum class DeviceRole {
    PHONE,
    TV,
}

@Serializable
data class LocalAccount(
    val id: String,
    val displayName: String,
    val email: String,
    val passwordHash: String,
    val salt: String,
    val createdAt: Long,
) {
    fun toPublicDto(): AccountDto = AccountDto(id = id, displayName = displayName, email = email)
}

@Serializable
data class AccountDto(
    val id: String,
    val displayName: String,
    val email: String,
)

@Serializable
data class LibraryEntry(
    val id: String,
    val title: String,
    val streamUrl: String = "",
    val mimeType: String = "video/mp4",
    val mediaKind: String = "video", // video, comic, book, audio
    val isFavorite: Boolean = false,
    val isBookmarked: Boolean = false,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val hostName: String = "",
)

@Serializable
data class LocalMediaItem(
    val id: String,
    val title: String,
    val fileName: String,
    val uriString: String,
    val mimeType: String,
    val sizeBytes: Long,
    val mediaKind: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class RemoteMediaItem(
    val id: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val mediaKind: String,
    val streamUrl: String,
    val hostDeviceName: String,
    val hostAddress: String,
)

@Serializable
data class LinkedDevice(
    val deviceId: String,
    val deviceName: String,
    val role: DeviceRole,
    val host: String,
    val port: Int,
    val pairToken: String,
    val accountEmail: String? = null,
    val lastSyncedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class SyncEnvelope(
    val account: AccountDto? = null,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val sourcePort: Int,
    val sentAt: Long = System.currentTimeMillis(),
    val libraryEntries: List<LibraryEntry> = emptyList(),
    val localFiles: List<LocalMediaManifest> = emptyList(),
)

@Serializable
data class LocalMediaManifest(
    val id: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val mediaKind: String,
)

@Serializable
data class PairRequest(
    val pairingCode: String,
    val clientDeviceId: String,
    val clientDeviceName: String,
    val clientRole: DeviceRole,
    val clientPort: Int,
    val account: AccountDto? = null,
    val syncEnvelope: SyncEnvelope? = null,
)

@Serializable
data class PairResponse(
    val accepted: Boolean,
    val message: String,
    val serverDeviceId: String = "",
    val serverDeviceName: String = "",
    val serverRole: DeviceRole = DeviceRole.TV,
    val serverPort: Int = 8765,
    val pairToken: String = "",
    val account: AccountDto? = null,
    val syncEnvelope: SyncEnvelope? = null,
)

@Serializable
data class ServerInfo(
    val deviceId: String,
    val deviceName: String,
    val role: DeviceRole,
    val host: String,
    val port: Int,
    val friendlyName: String,
    val localFileCount: Int = 0,
    val accountName: String? = null,
)

@Serializable
data class PairingInfo(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val pairingCode: String,
    val deepLinkUri: String,
)

@Serializable
data class DiscoveredDevice(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val role: DeviceRole = DeviceRole.TV,
)

@Serializable
data class ServerState(
    val isRunning: Boolean = false,
    val host: String? = null,
    val port: Int = 8765,
    val friendlyName: String = "Yokai Media Server",
    val localFileCount: Int = 0,
    val activeStreams: Int = 0,
    val lastError: String? = null,
)

@Serializable
data class CrepoPluginItem(
    val name: String,
    val internalName: String = "",
    val url: String = "",
    val version: Long = 0L,
    val description: String = "",
    val language: String = "all",
    val repoName: String = "crepo",
)

@Serializable
data class CrepoStatus(
    val isLoading: Boolean = false,
    val resolvedUrl: String? = null,
    val repoName: String? = null,
    val plugins: List<CrepoPluginItem> = emptyList(),
    val error: String? = null,
)
