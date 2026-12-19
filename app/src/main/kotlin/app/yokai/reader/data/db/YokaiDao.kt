package app.yokai.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface YokaiDao {
    // Accounts
    @Query("SELECT * FROM user_accounts WHERE email = :email LIMIT 1")
    suspend fun getAccountByEmail(email: String): UserAccountEntity?

    @Query("SELECT * FROM user_accounts WHERE id = :id LIMIT 1")
    fun observeAccountById(id: String): Flow<UserAccountEntity?>

    @Query("SELECT * FROM user_accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: String): UserAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: UserAccountEntity)

    // Media
    @Query("SELECT * FROM media_items ORDER BY updatedAt DESC")
    fun observeAllMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items ORDER BY updatedAt DESC")
    suspend fun getAllMediaOnce(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE isDownloaded = 1 OR isRemoteFromPhone = 1 ORDER BY updatedAt DESC")
    fun observeLocalStorage(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE isDownloaded = 1 AND isRemoteFromPhone = 0 ORDER BY updatedAt DESC")
    suspend fun getOwnDownloadedMediaOnce(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    fun observeMediaById(id: String): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getMediaById(id: String): MediaItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedia(item: MediaItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaAll(items: List<MediaItemEntity>)

    @Query("UPDATE media_items SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE media_items SET isDownloaded = :downloaded, localFilePath = :path, localFileSizeBytes = :sizeBytes WHERE id = :id")
    suspend fun setDownloaded(id: String, downloaded: Boolean, path: String?, sizeBytes: Long)

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun deleteMediaById(id: String)

    // History
    @Query("SELECT * FROM reading_history ORDER BY lastReadAt DESC")
    fun observeHistory(): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM reading_history ORDER BY lastReadAt DESC")
    suspend fun getHistoryOnce(): List<HistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: HistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistoryAll(entries: List<HistoryEntity>)

    @Query("DELETE FROM reading_history WHERE mediaId = :mediaId")
    suspend fun deleteHistory(mediaId: String)

    // Bookmarks
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getBookmarksOnce(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmarksAll(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: String)

    // Linked devices
    @Query("SELECT * FROM linked_devices ORDER BY lastSyncedAt DESC")
    fun observeLinkedDevices(): Flow<List<LinkedDeviceEntity>>

    @Query("SELECT * FROM linked_devices ORDER BY lastSyncedAt DESC")
    suspend fun getLinkedDevicesOnce(): List<LinkedDeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLinkedDevice(device: LinkedDeviceEntity)

    @Query("DELETE FROM linked_devices WHERE deviceId = :deviceId")
    suspend fun deleteLinkedDevice(deviceId: String)
}
