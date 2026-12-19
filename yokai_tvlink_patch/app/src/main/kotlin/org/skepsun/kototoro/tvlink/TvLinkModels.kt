package org.skepsun.kototoro.tvlink

import kotlinx.serialization.Serializable

@Serializable
enum class TvLinkDeviceRole {
    PHONE,
    TV,
}

@Serializable
data class TvLinkAccount(
    val id: String,
    val displayName: String,
    val email: String,
    val passwordHash: String,
    val salt: String,
    val createdAt: Long,
) {
    fun toPublicDto(): TvLinkAccountDto = TvLinkAccountDto(
        id = id,
        displayName = displayName,
        email = email,
    )
}

@Serializable
data class TvLinkAccountDto(
    val id: String,
    val displayName: String,
    val email: String,
)

@Serializable
data class LocalFileManifestEntry(
    val id: String,
    val title: String,
    val fileName: String,
    val relativeGroup: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val mediaKind: String,
)

@Serializable
data class RemoteLocalItem(
    val id: String,
    val title: String,
    val fileName: String,
    val relativeGroup: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val mediaKind: String,
    val streamUrl: String,
    val hostDeviceName: String,
    val hostAddress: String,
)

@Serializable
data class LinkedTvDevice(
    val deviceId: String,
    val deviceName: String,
    val role: TvLinkDeviceRole,
    val host: String,
    val port: Int,
    val pairToken: String,
    val accountEmail: String? = null,
    val linkedAt: Long = System.currentTimeMillis(),
    val lastSyncedAt: Long = 0L,
)

@Serializable
data class TvLinkSyncEnvelope(
    val account: TvLinkAccountDto? = null,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val sourcePort: Int,
    val sentAt: Long = System.currentTimeMillis(),
    val backupZipBase64: String? = null,
    val localFiles: List<LocalFileManifestEntry> = emptyList(),
)

@Serializable
data class TvLinkPairRequest(
    val pairingCode: String,
    val clientDeviceId: String,
    val clientDeviceName: String,
    val clientRole: TvLinkDeviceRole,
    val clientPort: Int,
    val account: TvLinkAccountDto? = null,
    val syncEnvelope: TvLinkSyncEnvelope? = null,
)

@Serializable
data class TvLinkPairResponse(
    val accepted: Boolean,
    val message: String,
    val serverDeviceId: String = "",
    val serverDeviceName: String = "",
    val serverRole: TvLinkDeviceRole = TvLinkDeviceRole.TV,
    val serverPort: Int = TvLinkUpnpServer.DEFAULT_PORT,
    val pairToken: String = "",
    val account: TvLinkAccountDto? = null,
    val syncEnvelope: TvLinkSyncEnvelope? = null,
)

@Serializable
data class TvLinkServerInfo(
    val deviceId: String,
    val deviceName: String,
    val role: TvLinkDeviceRole,
    val host: String,
    val port: Int,
    val upnpFriendlyName: String,
    val dlnaDescriptionUrl: String,
    val accountDisplayName: String? = null,
    val localFileCount: Int = 0,
)

@Serializable
data class TvPairingInfo(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val pairingCode: String,
    val deepLinkUri: String,
)

@Serializable
data class DiscoveredTvDevice(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val descriptionUrl: String,
    val role: TvLinkDeviceRole = TvLinkDeviceRole.TV,
)

@Serializable
data class UpnpServerState(
    val isRunning: Boolean = false,
    val host: String? = null,
    val port: Int = TvLinkUpnpServer.DEFAULT_PORT,
    val friendlyName: String = "Yokai Media Server",
    val localFileCount: Int = 0,
    val activeStreams: Int = 0,
    val lastError: String? = null,
)
