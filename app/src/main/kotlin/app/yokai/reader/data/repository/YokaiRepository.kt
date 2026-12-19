package app.yokai.reader.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.yokai.reader.data.db.BookmarkEntity
import app.yokai.reader.data.db.HistoryEntity
import app.yokai.reader.data.db.LinkedDeviceEntity
import app.yokai.reader.data.db.MediaItemEntity
import app.yokai.reader.data.db.UserAccountEntity
import app.yokai.reader.data.db.YokaiDao
import app.yokai.reader.data.model.AccountDto
import app.yokai.reader.data.model.BookmarkDto
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.data.model.HistoryDto
import app.yokai.reader.data.model.MediaFormat
import app.yokai.reader.data.model.MediaSyncDto
import app.yokai.reader.data.model.SyncPayload
import app.yokai.reader.data.prefs.YokaiPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

class YokaiRepository(
    private val context: Context,
    private val dao: YokaiDao,
    val prefs: YokaiPreferences
) {
    private val downloadsDir: File by lazy {
        File(context.filesDir, "yokai_downloads").apply { mkdirs() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeAccountFlow: Flow<UserAccountEntity?> = prefs.activeUserIdFlow.flatMapLatest { id ->
        if (id.isNullOrBlank()) flowOf(null) else dao.observeAccountById(id)
    }

    val allMediaFlow: Flow<List<MediaItemEntity>> = dao.observeAllMedia()
    val favoritesFlow: Flow<List<MediaItemEntity>> = dao.observeFavorites()
    val localStorageFlow: Flow<List<MediaItemEntity>> = dao.observeLocalStorage()
    val historyFlow: Flow<List<HistoryEntity>> = dao.observeHistory()
    val bookmarksFlow: Flow<List<BookmarkEntity>> = dao.observeBookmarks()
    val linkedDevicesFlow: Flow<List<LinkedDeviceEntity>> = dao.observeLinkedDevices()

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        prefs.ensureDeviceIdentity()
        if (dao.getAllMediaOnce().isNotEmpty()) return@withContext

        val now = System.currentTimeMillis()
        val seededMedia = listOf(
            MediaItemEntity(
                id = "vermilion-gate",
                title = "Vermilion Gate",
                subtitle = "A wandering monk ascends a thousand storm-soaked torii gates.",
                author = "Kenji Takahashi",
                synopsis = "When the bell of Kifune tolls backward during the monsoon, a lone wanderer must cross the hundredth vermilion gate before dawn to seal the memory eaters escaping from the mountain shrine.",
                format = MediaFormat.MANGA.name,
                coverResName = "img_cover_vermilion",
                totalUnits = 84,
                unitLabel = "Chapter",
                rating = 4.9f,
                tagsCsv = "Dark Fantasy,Folklore,Action",
                isFavorite = true,
                isDownloaded = true,
                localFilePath = writeSeedFile(
                    "vermilion_gate_ch84.txt",
                    "Yokai Local Package: Vermilion Gate — Chapter 84: Lanterns in the Rain\n\n" +
                        "Scene 1: Rain streaks down the crimson cedar pillars.\n" +
                        "Scene 2: The traveler pauses beside the moss-covered stone lantern.\n" +
                        "Scene 3: A distant fox bell rings from the upper ridge.\n\n" +
                        "Streamed directly over your Wi-Fi via Yokai UPnP/DLNA Server."
                ),
                localFileSizeBytes = 0L,
                mimeType = "text/plain",
                latestUpdateTitle = "Ch. 84 · Lanterns in the Rain",
                updatedAt = now - 3600_000L * 2
            ),
            MediaItemEntity(
                id = "astral-citadel",
                title = "Paper Cranes of the Astral Citadel",
                subtitle = "Skybound archivists fold constellations into living messages.",
                author = "Hana Morita",
                synopsis = "Above the golden cloud line stands a floating library where young apprentices fold starlight paper cranes to deliver letters across drifting kingdoms before sunrise.",
                format = MediaFormat.LIGHT_NOVEL.name,
                coverResName = "img_cover_astral",
                totalUnits = 12,
                unitLabel = "Volume",
                rating = 4.8f,
                tagsCsv = "Fantasy,Slice of Life,Mystery",
                isFavorite = true,
                isDownloaded = true,
                localFilePath = writeSeedFile(
                    "astral_citadel_vol12.txt",
                    "Paper Cranes of the Astral Citadel — Volume 12\n\n" +
                        "Chapter I: The Balcony Above Dawn\n" +
                        "By the brass railing overlooking the cloud sea, Ren lifted the lantern toward the stream of glowing origami cranes. Each crease carried a heartbeat from a distant observatory.\n\n" +
                        "Chapter II: Ink That Remembers Stars\n" +
                        "The archivist laughed softly as a sapphire crane perched on her sleeve and unfolded itself into a map of tomorrow's storm."
                ),
                localFileSizeBytes = 0L,
                mimeType = "text/plain",
                latestUpdateTitle = "Vol. 12 · The Starlight Courier",
                updatedAt = now - 3600_000L * 8
            ),
            MediaItemEntity(
                id = "inkblade-district",
                title = "Inkblade: Neon Rain",
                subtitle = "An underground courier hunts rogue spirits across rain-lit alleys.",
                author = "Daiki Sato",
                synopsis = "In the vertical alleyways of Neo-Kanda, neon signs flicker whenever a phantom crosses the subway line. Equipped with an enchanted ink-brush blade, an unnamed courier tracks the stolen city seals.",
                format = MediaFormat.ANIME.name,
                coverResName = "img_cover_inkblade",
                totalUnits = 24,
                unitLabel = "Episode",
                rating = 4.7f,
                tagsCsv = "Cyberpunk,Supernatural,Thriller",
                isFavorite = true,
                isDownloaded = true,
                localFilePath = writeSeedFile(
                    "inkblade_ep12_stream.txt",
                    "Inkblade: Neon Rain — Episode 12 (DLNA Stream Metadata)\n" +
                        "Resolution: 1080p • Audio: Japanese 2.0 • Subtitles: English\n" +
                        "Served locally from Phone via HTTP 206 Range Streaming."
                ),
                localFileSizeBytes = 0L,
                mimeType = "text/plain",
                latestUpdateTitle = "Ep. 12 · Midnight Ramen District",
                updatedAt = now - 3600_000L * 14
            ),
            MediaItemEntity(
                id = "moonlit-koi-shrine",
                title = "Chronicles of the Moonlit Pond",
                subtitle = "Quiet tales from a maple-framed shrine watched by golden koi.",
                author = "Yui Watanabe",
                synopsis = "Every autumn crescent, travelers stop by the tranquil mountain pond where lantern reflections mingle with koi that swim between eras. A serene anthology of memory and kindness.",
                format = MediaFormat.MANGA.name,
                coverResName = "img_cover_shrine",
                totalUnits = 36,
                unitLabel = "Chapter",
                rating = 4.9f,
                tagsCsv = "Drama,Historical,Healing",
                isFavorite = false,
                isDownloaded = false,
                localFilePath = null,
                localFileSizeBytes = 0L,
                mimeType = "text/plain",
                latestUpdateTitle = "Ch. 36 · Autumn Crescent",
                updatedAt = now - 3600_000L * 26
            )
        ).map { entity ->
            val size = entity.localFilePath?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
            entity.copy(localFileSizeBytes = size)
        }

        dao.upsertMediaAll(seededMedia)

        dao.upsertHistoryAll(
            listOf(
                HistoryEntity(
                    mediaId = "vermilion-gate",
                    unitNumber = 84,
                    unitTitle = "Lanterns in the Rain",
                    progressPercent = 68,
                    lastReadAt = now - 1200_000L,
                    deviceOrigin = "Phone"
                ),
                HistoryEntity(
                    mediaId = "astral-citadel",
                    unitNumber = 11,
                    unitTitle = "The Cloud Observatory",
                    progressPercent = 42,
                    lastReadAt = now - 7200_000L,
                    deviceOrigin = "Phone"
                ),
                HistoryEntity(
                    mediaId = "inkblade-district",
                    unitNumber = 12,
                    unitTitle = "Midnight Ramen District",
                    progressPercent = 85,
                    lastReadAt = now - 18000_000L,
                    deviceOrigin = "Phone"
                )
            )
        )

        dao.upsertBookmarksAll(
            listOf(
                BookmarkEntity(
                    id = "bm-1",
                    mediaId = "vermilion-gate",
                    mediaTitle = "Vermilion Gate",
                    unitNumber = 82,
                    unitTitle = "Bell of Kifune",
                    pageOrPosition = 14,
                    note = "Incredible double-page torii spread in the storm.",
                    createdAt = now - 86400_000L
                ),
                BookmarkEntity(
                    id = "bm-2",
                    mediaId = "astral-citadel",
                    mediaTitle = "Paper Cranes of the Astral Citadel",
                    unitNumber = 9,
                    unitTitle = "Letters to Tomorrow",
                    pageOrPosition = 6,
                    note = "Quote about starlight origami.",
                    createdAt = now - 172800_000L
                )
            )
        )
    }

    private fun writeSeedFile(name: String, content: String): String {
        val file = File(downloadsDir, name)
        file.writeText(content)
        return file.absolutePath
    }

    suspend fun registerAccount(email: String, displayName: String, password: String): Result<UserAccountEntity> =
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim().lowercase()
            val cleanName = displayName.trim()
            if (!cleanEmail.contains("@") || cleanEmail.length < 5) {
                return@withContext Result.failure(IllegalArgumentException("Enter a valid email address."))
            }
            if (cleanName.length < 2) {
                return@withContext Result.failure(IllegalArgumentException("Display name must be at least 2 characters."))
            }
            if (password.length < 4) {
                return@withContext Result.failure(IllegalArgumentException("Password must be at least 4 characters."))
            }
            if (dao.getAccountByEmail(cleanEmail) != null) {
                return@withContext Result.failure(IllegalStateException("An account with this email already exists."))
            }
            val salt = generateSalt()
            val entity = UserAccountEntity(
                id = UUID.randomUUID().toString(),
                email = cleanEmail,
                displayName = cleanName,
                passwordHash = hashPassword(password, salt),
                salt = salt,
                avatarHue = (cleanEmail.hashCode() and 0x7FFFFFFF) % 360,
                createdAt = System.currentTimeMillis()
            )
            dao.upsertAccount(entity)
            prefs.setActiveUserId(entity.id)
            Result.success(entity)
        }

    suspend fun signIn(email: String, password: String): Result<UserAccountEntity> =
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim().lowercase()
            val account = dao.getAccountByEmail(cleanEmail)
                ?: return@withContext Result.failure(IllegalArgumentException("No local account found for $cleanEmail."))
            val expectedHash = hashPassword(password, account.salt)
            if (expectedHash != account.passwordHash) {
                return@withContext Result.failure(IllegalArgumentException("Incorrect password."))
            }
            prefs.setActiveUserId(account.id)
            Result.success(account)
        }

    suspend fun signInWithDemoProfile(): UserAccountEntity = withContext(Dispatchers.IO) {
        val email = "alex@yokai.local"
        val existing = dao.getAccountByEmail(email)
        val account = existing ?: UserAccountEntity(
            id = "demo-alex",
            email = email,
            displayName = "Alex Reader",
            passwordHash = hashPassword("demo-local", "yokai-salt"),
            salt = "yokai-salt",
            avatarHue = 14,
            createdAt = System.currentTimeMillis()
        ).also { dao.upsertAccount(it) }
        prefs.setActiveUserId(account.id)
        account
    }

    suspend fun signOut() {
        prefs.setActiveUserId(null)
    }

    suspend fun toggleFavorite(mediaId: String) = withContext(Dispatchers.IO) {
        val item = dao.getMediaById(mediaId) ?: return@withContext
        dao.setFavorite(mediaId, !item.isFavorite)
    }

    suspend fun toggleDownload(mediaId: String) = withContext(Dispatchers.IO) {
        val item = dao.getMediaById(mediaId) ?: return@withContext
        if (item.isDownloaded && !item.isRemoteFromPhone) {
            dao.setDownloaded(mediaId, false, item.localFilePath, item.localFileSizeBytes)
        } else {
            val path = item.localFilePath ?: writeSeedFile(
                "${item.id}.txt",
                "${item.title} — ${item.author}\n\n${item.synopsis}\n\nLatest: ${item.latestUpdateTitle}"
            )
            val size = File(path).takeIf(File::exists)?.length() ?: 0L
            dao.setDownloaded(mediaId, true, path, size)
        }
    }

    suspend fun recordHistory(
        mediaId: String,
        unitNumber: Int,
        unitTitle: String,
        progressPercent: Int
    ) = withContext(Dispatchers.IO) {
        val role = prefs.deviceRoleFlow.first()
        dao.upsertHistory(
            HistoryEntity(
                mediaId = mediaId,
                unitNumber = unitNumber,
                unitTitle = unitTitle,
                progressPercent = progressPercent.coerceIn(0, 100),
                lastReadAt = System.currentTimeMillis(),
                deviceOrigin = role.label
            )
        )
    }

    suspend fun addBookmark(
        mediaId: String,
        unitNumber: Int,
        unitTitle: String,
        pageOrPosition: Int,
        note: String
    ) = withContext(Dispatchers.IO) {
        val media = dao.getMediaById(mediaId) ?: return@withContext
        dao.upsertBookmark(
            BookmarkEntity(
                id = UUID.randomUUID().toString(),
                mediaId = mediaId,
                mediaTitle = media.title,
                unitNumber = unitNumber,
                unitTitle = unitTitle,
                pageOrPosition = pageOrPosition,
                note = note.trim().ifEmpty { "Saved at ${if (media.format == MediaFormat.ANIME.name) "frame" else "page"} $pageOrPosition" },
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteBookmark(id: String) = withContext(Dispatchers.IO) {
        dao.deleteBookmark(id)
    }

    suspend fun importLocalDocument(uri: Uri): Result<MediaItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            var displayName = "imported_${System.currentTimeMillis()}"
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = cursor.getString(idx) ?: displayName
                }
            }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val destFile = File(downloadsDir, "${System.currentTimeMillis()}_$safeName")
            resolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to open selected file.")

            val format = when {
                mimeType.startsWith("video/") -> MediaFormat.ANIME
                mimeType.contains("epub") || mimeType.startsWith("text/") || safeName.endsWith(".txt", true) -> MediaFormat.LIGHT_NOVEL
                else -> MediaFormat.MANGA
            }
            val title = displayName.substringBeforeLast('.').ifBlank { displayName }
            val entity = MediaItemEntity(
                id = "local-${UUID.randomUUID().toString().take(8)}",
                title = title,
                subtitle = "Imported to device local storage",
                author = "Local Library",
                synopsis = "Local file stored on this device and automatically exposed via the Yokai UPnP/DLNA Media Server for high-speed Wi-Fi streaming to linked TVs.",
                format = format.name,
                coverResName = when (format) {
                    MediaFormat.ANIME -> "img_cover_inkblade"
                    MediaFormat.LIGHT_NOVEL -> "img_cover_astral"
                    MediaFormat.MANGA -> "img_cover_vermilion"
                },
                totalUnits = 1,
                unitLabel = "File",
                rating = 5.0f,
                tagsCsv = "Local,UPnP Ready",
                isFavorite = false,
                isDownloaded = true,
                localFilePath = destFile.absolutePath,
                localFileSizeBytes = destFile.length(),
                mimeType = mimeType,
                latestUpdateTitle = displayName,
                updatedAt = System.currentTimeMillis(),
                isRemoteFromPhone = false
            )
            dao.upsertMedia(entity)
            entity
        }
    }

    suspend fun getOwnDownloadedMediaOnce(): List<MediaItemEntity> = withContext(Dispatchers.IO) {
        dao.getOwnDownloadedMediaOnce()
    }

    suspend fun getMediaByIdOnce(id: String): MediaItemEntity? = withContext(Dispatchers.IO) {
        dao.getMediaById(id)
    }

    suspend fun buildSyncPayload(hostIp: String, port: Int): SyncPayload = withContext(Dispatchers.IO) {
        val (deviceId, deviceName, pairingCode) = prefs.ensureDeviceIdentity()
        val role = prefs.deviceRoleFlow.first()
        val userId = prefs.activeUserIdFlow.first()
        val account = (if (userId != null) dao.getAccountById(userId) else null)
            ?: signInWithDemoProfile()

        val allMedia = dao.getAllMediaOnce()
        val history = dao.getHistoryOnce()
        val bookmarks = dao.getBookmarksOnce()

        SyncPayload(
            sourceDeviceId = deviceId,
            sourceDeviceName = deviceName,
            sourceRole = role.name,
            sourceHostIp = hostIp,
            sourceServerPort = port,
            pairingCode = pairingCode,
            syncedAt = System.currentTimeMillis(),
            account = AccountDto(
                id = account.id,
                email = account.email,
                displayName = account.displayName,
                avatarHue = account.avatarHue,
                createdAt = account.createdAt
            ),
            mediaItems = allMedia.map { item ->
                MediaSyncDto(
                    id = item.id,
                    title = item.title,
                    subtitle = item.subtitle,
                    author = item.author,
                    synopsis = item.synopsis,
                    format = item.format,
                    coverResName = item.coverResName,
                    totalUnits = item.totalUnits,
                    unitLabel = item.unitLabel,
                    rating = item.rating,
                    tagsCsv = item.tagsCsv,
                    isFavorite = item.isFavorite,
                    isDownloaded = item.isDownloaded,
                    localFileSizeBytes = item.localFileSizeBytes,
                    mimeType = item.mimeType,
                    latestUpdateTitle = item.latestUpdateTitle,
                    updatedAt = item.updatedAt,
                    streamPath = if (item.isDownloaded && !item.isRemoteFromPhone) "/api/stream/${item.id}" else null
                )
            },
            history = history.map {
                HistoryDto(
                    mediaId = it.mediaId,
                    unitNumber = it.unitNumber,
                    unitTitle = it.unitTitle,
                    progressPercent = it.progressPercent,
                    lastReadAt = it.lastReadAt,
                    deviceOrigin = it.deviceOrigin
                )
            },
            bookmarks = bookmarks.map {
                BookmarkDto(
                    id = it.id,
                    mediaId = it.mediaId,
                    mediaTitle = it.mediaTitle,
                    unitNumber = it.unitNumber,
                    unitTitle = it.unitTitle,
                    pageOrPosition = it.pageOrPosition,
                    note = it.note,
                    createdAt = it.createdAt
                )
            }
        )
    }

    suspend fun applyIncomingSyncPayload(payload: SyncPayload) = withContext(Dispatchers.IO) {
        // Ensure the linked account exists locally & sign TV directly into it
        val existing = dao.getAccountByEmail(payload.account.email)
        val account = existing ?: UserAccountEntity(
            id = payload.account.id,
            email = payload.account.email,
            displayName = payload.account.displayName,
            passwordHash = hashPassword("linked-${payload.account.id}", "yokai-link"),
            salt = "yokai-link",
            avatarHue = payload.account.avatarHue,
            createdAt = payload.account.createdAt
        )
        dao.upsertAccount(account.copy(displayName = payload.account.displayName))
        prefs.setActiveUserId(account.id)

        val remoteBaseUrl = "http://${payload.sourceHostIp}:${payload.sourceServerPort}"
        val incomingMedia = payload.mediaItems.map { dto ->
            val currentLocal = dao.getMediaById(dto.id)
            val keepLocalFile = currentLocal != null && !currentLocal.isRemoteFromPhone && !currentLocal.localFilePath.isNullOrBlank()
            val remoteUrl = dto.streamPath?.let { "$remoteBaseUrl$it" }
            MediaItemEntity(
                id = dto.id,
                title = dto.title,
                subtitle = dto.subtitle,
                author = dto.author,
                synopsis = dto.synopsis,
                format = dto.format,
                coverResName = dto.coverResName,
                totalUnits = dto.totalUnits,
                unitLabel = dto.unitLabel,
                rating = dto.rating,
                tagsCsv = dto.tagsCsv,
                isFavorite = dto.isFavorite,
                isDownloaded = if (keepLocalFile) currentLocal!!.isDownloaded else dto.isDownloaded,
                localFilePath = if (keepLocalFile) currentLocal?.localFilePath else null,
                localFileSizeBytes = if (keepLocalFile) currentLocal!!.localFileSizeBytes else dto.localFileSizeBytes,
                mimeType = dto.mimeType,
                latestUpdateTitle = dto.latestUpdateTitle,
                updatedAt = dto.updatedAt,
                isRemoteFromPhone = !keepLocalFile && remoteUrl != null,
                remoteStreamUrl = if (keepLocalFile) null else remoteUrl,
                remoteHostName = if (keepLocalFile) null else payload.sourceDeviceName
            )
        }
        dao.upsertMediaAll(incomingMedia)

        dao.upsertHistoryAll(
            payload.history.map {
                HistoryEntity(
                    mediaId = it.mediaId,
                    unitNumber = it.unitNumber,
                    unitTitle = it.unitTitle,
                    progressPercent = it.progressPercent,
                    lastReadAt = it.lastReadAt,
                    deviceOrigin = it.deviceOrigin
                )
            }
        )

        dao.upsertBookmarksAll(
            payload.bookmarks.map {
                BookmarkEntity(
                    id = it.id,
                    mediaId = it.mediaId,
                    mediaTitle = it.mediaTitle,
                    unitNumber = it.unitNumber,
                    unitTitle = it.unitTitle,
                    pageOrPosition = it.pageOrPosition,
                    note = it.note,
                    createdAt = it.createdAt
                )
            }
        )

        dao.upsertLinkedDevice(
            LinkedDeviceEntity(
                deviceId = payload.sourceDeviceId,
                deviceName = payload.sourceDeviceName,
                role = payload.sourceRole,
                hostIp = payload.sourceHostIp,
                port = payload.sourceServerPort,
                pairingCode = payload.pairingCode,
                accountEmail = payload.account.email,
                lastSyncedAt = System.currentTimeMillis(),
                isConnected = true
            )
        )
    }

    suspend fun saveLinkedDevice(
        deviceId: String,
        deviceName: String,
        role: DeviceRole,
        hostIp: String,
        port: Int,
        pairingCode: String,
        accountEmail: String
    ) = withContext(Dispatchers.IO) {
        dao.upsertLinkedDevice(
            LinkedDeviceEntity(
                deviceId = deviceId,
                deviceName = deviceName,
                role = role.name,
                hostIp = hostIp,
                port = port,
                pairingCode = pairingCode,
                accountEmail = accountEmail,
                lastSyncedAt = System.currentTimeMillis(),
                isConnected = true
            )
        )
    }

    suspend fun unlinkDevice(deviceId: String) = withContext(Dispatchers.IO) {
        dao.deleteLinkedDevice(deviceId)
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun hashPassword(password: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = digest.digest("$salt:$password".toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(hashed)
    }
}
