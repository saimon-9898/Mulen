package app.yokai.tv.data

import android.content.Context
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Zero-overhead SharedPreferences store ideal for 1 GB RAM old TVs (no Room/Hilt overhead).
 * Stores local salted SHA-256 accounts, pairing codes, linked devices, synced
 * favorites/history/bookmarks, picked local media items, remote streamed items,
 * and video resume positions.
 */
class YokaiStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val random = SecureRandom()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _account = MutableStateFlow(loadAccount())
    val accountFlow: StateFlow<AccountDto?> = _account.asStateFlow()

    private val _role = MutableStateFlow(loadRole())
    val roleFlow: StateFlow<DeviceRole> = _role.asStateFlow()

    private val _pairingCode = MutableStateFlow(ensurePairingCode())
    val pairingCodeFlow: StateFlow<String> = _pairingCode.asStateFlow()

    private val _linkedDevices = MutableStateFlow(loadList<LinkedDevice>(KEY_LINKED_DEVICES))
    val linkedDevicesFlow: StateFlow<List<LinkedDevice>> = _linkedDevices.asStateFlow()

    private val _libraryEntries = MutableStateFlow(loadList<LibraryEntry>(KEY_LIBRARY))
    val libraryEntriesFlow: StateFlow<List<LibraryEntry>> = _libraryEntries.asStateFlow()

    private val _localItems = MutableStateFlow(loadList<LocalMediaItem>(KEY_LOCAL_ITEMS))
    val localItemsFlow: StateFlow<List<LocalMediaItem>> = _localItems.asStateFlow()

    private val _remoteItems = MutableStateFlow(loadList<RemoteMediaItem>(KEY_REMOTE_ITEMS))
    val remoteItemsFlow: StateFlow<List<RemoteMediaItem>> = _remoteItems.asStateFlow()

    private val _seekStepSeconds = MutableStateFlow(loadSeekStep())
    val seekStepSecondsFlow: StateFlow<Int> = _seekStepSeconds.asStateFlow()

    val deviceId: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().also {
                prefs.edit().putString(KEY_DEVICE_ID, it).apply()
            }
    }

    val deviceName: String
        get() {
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            return model.ifBlank { if (_role.value == DeviceRole.TV) "Yokai TV" else "Yokai Phone" }
        }

    fun setRole(role: DeviceRole) {
        prefs.edit().putString(KEY_ROLE, role.name).apply()
        _role.value = role
    }

    fun regeneratePairingCode(): String {
        val code = (100000 + random.nextInt(900000)).toString()
        prefs.edit().putString(KEY_PAIRING_CODE, code).apply()
        _pairingCode.value = code
        return code
    }

    fun verifyPairingCode(candidate: String): Boolean {
        val digits = candidate.filter { it.isDigit() }
        return digits.length == 6 && constantTimeEquals(digits, _pairingCode.value)
    }

    fun generatePairToken(): String {
        val bytes = ByteArray(24).also { random.nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun isValidPairToken(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return _linkedDevices.value.any { constantTimeEquals(it.pairToken, token) }
    }

    fun createAccount(displayName: String, email: String, password: String): Result<AccountDto> {
        val cleanName = displayName.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanName.isBlank()) return Result.failure(IllegalArgumentException("Enter a display name"))
        if (!cleanEmail.contains("@") || cleanEmail.length < 5) {
            return Result.failure(IllegalArgumentException("Enter a valid email"))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters"))
        }
        val accounts = loadList<LocalAccount>(KEY_ACCOUNTS).toMutableList()
        if (accounts.any { it.email.equals(cleanEmail, ignoreCase = true) }) {
            return Result.failure(IllegalStateException("Account already exists"))
        }
        val salt = Base64.encodeToString(ByteArray(16).also { random.nextBytes(it) }, Base64.NO_WRAP)
        val created = LocalAccount(
            id = UUID.randomUUID().toString(),
            displayName = cleanName,
            email = cleanEmail,
            passwordHash = hashPassword(password, salt),
            salt = salt,
            createdAt = System.currentTimeMillis(),
        )
        accounts += created
        saveList(KEY_ACCOUNTS, accounts)
        val dto = created.toPublicDto()
        applyAccount(dto)
        return Result.success(dto)
    }

    fun signIn(email: String, password: String): Result<AccountDto> {
        val cleanEmail = email.trim().lowercase()
        val account = loadList<LocalAccount>(KEY_ACCOUNTS)
            .firstOrNull { it.email.equals(cleanEmail, ignoreCase = true) }
            ?: return Result.failure(IllegalArgumentException("No account found for that email"))
        if (!constantTimeEquals(hashPassword(password, account.salt), account.passwordHash)) {
            return Result.failure(IllegalArgumentException("Wrong password"))
        }
        val dto = account.toPublicDto()
        applyAccount(dto)
        return Result.success(dto)
    }

    fun applyAccount(dto: AccountDto) {
        prefs.edit().putString(KEY_CURRENT_ACCOUNT, json.encodeToString(dto)).apply()
        _account.value = dto
    }

    fun signOut() {
        prefs.edit().remove(KEY_CURRENT_ACCOUNT).apply()
        _account.value = null
    }

    fun upsertLinkedDevice(device: LinkedDevice) {
        val updated = _linkedDevices.value.filterNot { it.deviceId == device.deviceId } + device
        saveList(KEY_LINKED_DEVICES, updated)
        _linkedDevices.value = updated
    }

    fun removeLinkedDevice(deviceId: String) {
        val updated = _linkedDevices.value.filterNot { it.deviceId == deviceId }
        saveList(KEY_LINKED_DEVICES, updated)
        _linkedDevices.value = updated
    }

    fun addLocalMedia(items: List<LocalMediaItem>) {
        val byId = _localItems.value.associateBy { it.id }.toMutableMap()
        items.forEach { byId[it.id] = it }
        val updated = byId.values.sortedByDescending { it.addedAt }
        saveList(KEY_LOCAL_ITEMS, updated)
        _localItems.value = updated
    }

    fun removeLocalMedia(id: String) {
        val updated = _localItems.value.filterNot { it.id == id }
        saveList(KEY_LOCAL_ITEMS, updated)
        _localItems.value = updated
    }

    fun replaceRemoteItems(items: List<RemoteMediaItem>) {
        saveList(KEY_REMOTE_ITEMS, items)
        _remoteItems.value = items
    }

    fun toggleFavorite(id: String, title: String, streamUrl: String = "", mimeType: String = "video/mp4", mediaKind: String = "video", hostName: String = "") {
        val list = _libraryEntries.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(isFavorite = !list[idx].isFavorite, updatedAt = System.currentTimeMillis())
        } else {
            list += LibraryEntry(id = id, title = title, streamUrl = streamUrl, mimeType = mimeType, mediaKind = mediaKind, isFavorite = true, hostName = hostName)
        }
        saveLibrary(list)
    }

    fun toggleBookmark(id: String, title: String, streamUrl: String = "", mimeType: String = "video/mp4", mediaKind: String = "video", hostName: String = "") {
        val list = _libraryEntries.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(isBookmarked = !list[idx].isBookmarked, updatedAt = System.currentTimeMillis())
        } else {
            list += LibraryEntry(id = id, title = title, streamUrl = streamUrl, mimeType = mimeType, mediaKind = mediaKind, isBookmarked = true, hostName = hostName)
        }
        saveLibrary(list)
    }

    fun recordPlayback(id: String, title: String, streamUrl: String, mimeType: String, positionMs: Long, durationMs: Long, hostName: String = "") {
        val list = _libraryEntries.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        val now = System.currentTimeMillis()
        if (idx >= 0) {
            list[idx] = list[idx].copy(
                title = title,
                streamUrl = streamUrl.ifBlank { list[idx].streamUrl },
                mimeType = mimeType,
                lastPositionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = now,
            )
        } else {
            list += LibraryEntry(
                id = id,
                title = title,
                streamUrl = streamUrl,
                mimeType = mimeType,
                mediaKind = "video",
                lastPositionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = now,
                hostName = hostName,
            )
        }
        saveLibrary(list)
    }

    fun getPlaybackPosition(id: String): Long =
        _libraryEntries.value.firstOrNull { it.id == id }?.lastPositionMs ?: 0L

    fun mergeLibraryEntries(incoming: List<LibraryEntry>) {
        val merged = _libraryEntries.value.associateBy { it.id }.toMutableMap()
        for (item in incoming) {
            val local = merged[item.id]
            if (local == null || item.updatedAt >= local.updatedAt) {
                merged[item.id] = item
            } else {
                merged[item.id] = local.copy(
                    isFavorite = local.isFavorite || item.isFavorite,
                    isBookmarked = local.isBookmarked || item.isBookmarked,
                )
            }
        }
        saveLibrary(merged.values.toList())
    }

    fun setSeekStepSeconds(seconds: Int) {
        val valid = if (seconds in SEEK_STEPS) seconds else 10
        prefs.edit().putInt(KEY_SEEK_STEP, valid).apply()
        _seekStepSeconds.value = valid
    }

    fun getCrepoUrl(): String =
        prefs.getString(KEY_CREPO_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_CREPO_URL

    fun setCrepoUrl(url: String) {
        val clean = url.trim()
        if (clean.isNotEmpty()) {
            prefs.edit().putString(KEY_CREPO_URL, clean).apply()
        }
    }

    private fun saveLibrary(list: List<LibraryEntry>) {
        val sorted = list.sortedByDescending { it.updatedAt }
        saveList(KEY_LIBRARY, sorted)
        _libraryEntries.value = sorted
    }

    private fun loadAccount(): AccountDto? {
        val raw = prefs.getString(KEY_CURRENT_ACCOUNT, null) ?: return null
        return runCatching { json.decodeFromString<AccountDto>(raw) }.getOrNull()
    }

    private fun loadRole(): DeviceRole {
        val saved = prefs.getString(KEY_ROLE, null)
        if (saved != null) {
            runCatching { DeviceRole.valueOf(saved) }.getOrNull()?.let { return it }
        }
        return if (LowRamConfig.isTelevision(context)) DeviceRole.TV else DeviceRole.PHONE
    }

    private fun ensurePairingCode(): String {
        val existing = prefs.getString(KEY_PAIRING_CODE, null)
        if (existing != null && existing.length == 6 && existing.all { it.isDigit() }) {
            return existing
        }
        return regeneratePairingCode()
    }

    private fun loadSeekStep(): Int {
        val saved = prefs.getInt(KEY_SEEK_STEP, 10)
        return if (saved in SEEK_STEPS) saved else 10
    }

    private inline fun <reified T> loadList(key: String): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<T>>(raw) }.getOrDefault(emptyList())
    }

    private inline fun <reified T> saveList(key: String, list: List<T>) {
        prefs.edit().putString(key, json.encodeToString(list)).apply()
    }

    private fun hashPassword(password: String, salt: String): String {
        var bytes = "$salt:$password".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256")
        repeat(4096) { bytes = digest.digest(bytes) }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    companion object {
        const val DEFAULT_CREPO_URL = "https://github.com/saimon-9898/crepo"
        val SEEK_STEPS = listOf(10, 15, 30)

        private const val PREFS_NAME = "yokai_tv_prefs"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_ROLE = "role"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_CURRENT_ACCOUNT = "current_account"
        private const val KEY_LINKED_DEVICES = "linked_devices"
        private const val KEY_LIBRARY = "library_entries"
        private const val KEY_LOCAL_ITEMS = "local_items"
        private const val KEY_REMOTE_ITEMS = "remote_items"
        private const val KEY_SEEK_STEP = "seek_step_seconds"
        private const val KEY_CREPO_URL = "crepo_url"

        @Volatile
        private var instance: YokaiStore? = null

        fun get(context: Context): YokaiStore =
            instance ?: synchronized(this) {
                instance ?: YokaiStore(context.applicationContext).also { instance = it }
            }
    }
}
