package app.yokai.reader.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_accounts")
data class UserAccountEntity(
    @PrimaryKey val id: String,
    val email: String,
    val displayName: String,
    val passwordHash: String,
    val salt: String,
    val avatarHue: Int,
    val createdAt: Long
)

@Entity(tableName = "media_items")
data class MediaItemEntity(
    @PrimaryKey val id: String,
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
    val localFilePath: String?,
    val localFileSizeBytes: Long,
    val mimeType: String,
    val latestUpdateTitle: String,
    val updatedAt: Long,
    val isRemoteFromPhone: Boolean = false,
    val remoteStreamUrl: String? = null,
    val remoteHostName: String? = null
)

@Entity(tableName = "reading_history")
data class HistoryEntity(
    @PrimaryKey val mediaId: String,
    val unitNumber: Int,
    val unitTitle: String,
    val progressPercent: Int,
    val lastReadAt: Long,
    val deviceOrigin: String
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val mediaId: String,
    val mediaTitle: String,
    val unitNumber: Int,
    val unitTitle: String,
    val pageOrPosition: Int,
    val note: String,
    val createdAt: Long
)

@Entity(tableName = "linked_devices")
data class LinkedDeviceEntity(
    @PrimaryKey val deviceId: String,
    val deviceName: String,
    val role: String,
    val hostIp: String,
    val port: Int,
    val pairingCode: String,
    val accountEmail: String,
    val lastSyncedAt: Long,
    val isConnected: Boolean
)
