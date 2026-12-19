package org.skepsun.kototoro.tvlink

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight SharedPreferences-backed store for TV Link accounts, pairing codes,
 * linked devices, and remote Phone local-storage items. Requires zero Room schema migrations.
 */
@Singleton
class TvLinkStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _currentAccount = MutableStateFlow(loadCurrentAccount())
    val currentAccountFlow: StateFlow<TvLinkAccountDto?> = _currentAccount.asStateFlow()

    private val _deviceRole = MutableStateFlow(loadDeviceRole())
    val deviceRoleFlow: StateFlow<TvLinkDeviceRole> = _deviceRole.asStateFlow()

    private val _pairingCode = MutableStateFlow(ensurePairingCode())
    val pairingCodeFlow: StateFlow<String> = _pairingCode.asStateFlow()

    private val _linkedDevices = MutableStateFlow(loadLinkedDevices())
    val linkedDevicesFlow: StateFlow<List<LinkedTvDevice>> = _linkedDevices.asStateFlow()

    private val _remoteLocalItems = MutableStateFlow(loadRemoteLocalItems())
    val remoteLocalItemsFlow: StateFlow<List<RemoteLocalItem>> = _remoteLocalItems.asStateFlow()

    val deviceId: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().also {
                prefs.edit().putString(KEY_DEVICE_ID, it).apply()
            }
    }

    val deviceName: String
        get() {
            val saved = prefs.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() }
            if (saved != null) return saved
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            return model.ifBlank { if (_deviceRole.value == TvLinkDeviceRole.TV) "Yokai TV" else "Yokai Phone" }
        }

    fun setDeviceName(name: String) {
        val cleaned = name.trim().take(48)
        if (cleaned.isNotEmpty()) {
            prefs.edit().putString(KEY_DEVICE_NAME, cleaned).apply()
        }
    }

    fun setDeviceRole(role: TvLinkDeviceRole) {
        prefs.edit().putString(KEY_DEVICE_ROLE, role.name).apply()
        _deviceRole.value = role
    }

    fun regeneratePairingCode(): String {
        val code = generateSixDigitCode()
        prefs.edit().putString(KEY_PAIRING_CODE, code).apply()
        _pairingCode.value = code
        return code
    }

    fun verifyPairingCode(candidate: String): Boolean {
        val normalized = candidate.filter { it.isDigit() }
        return normalized.length == 6 && constantTimeEquals(normalized, _pairingCode.value)
    }

    fun createAccount(displayName: String, email: String, password: String): Result<TvLinkAccountDto> {
        val cleanName = displayName.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanName.isBlank()) return Result.failure(IllegalArgumentException("Display name is required"))
        if (!cleanEmail.contains("@") || cleanEmail.length < 5) {
            return Result.failure(IllegalArgumentException("Enter a valid email address"))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters"))
        }
        val accounts = loadAccounts().toMutableList()
        if (accounts.any { it.email.equals(cleanEmail, ignoreCase = true) }) {
            return Result.failure(IllegalStateException("An account with this email already exists"))
        }
        val saltBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
        val salt = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        val account = TvLinkAccount(
            id = UUID.randomUUID().toString(),
            displayName = cleanName,
            email = cleanEmail,
            passwordHash = hashPassword(password, salt),
            salt = salt,
            createdAt = System.currentTimeMillis(),
        )
        accounts += account
        saveAccounts(accounts)
        val dto = account.toPublicDto()
        setCurrentAccount(dto)
        return Result.success(dto)
    }

    fun signIn(email: String, password: String): Result<TvLinkAccountDto> {
        val cleanEmail = email.trim().lowercase()
        val account = loadAccounts().firstOrNull { it.email.equals(cleanEmail, ignoreCase = true) }
            ?: return Result.failure(IllegalArgumentException("No local account found for that email"))
        val computed = hashPassword(password, account.salt)
        if (!constantTimeEquals(computed, account.passwordHash)) {
            return Result.failure(IllegalArgumentException("Incorrect password"))
        }
        val dto = account.toPublicDto()
        setCurrentAccount(dto)
        return Result.success(dto)
    }

    /**
     * Adopts the account identity received from a paired phone during TV Link.
     */
    fun applySyncedAccount(account: TvLinkAccountDto) {
        setCurrentAccount(account)
    }

    fun signOut() {
        prefs.edit().remove(KEY_CURRENT_ACCOUNT).apply()
        _currentAccount.value = null
    }

    fun upsertLinkedDevice(device: LinkedTvDevice) {
        val current = _linkedDevices.value.toMutableList()
        val idx = current.indexOfFirst { it.deviceId == device.deviceId }
        if (idx >= 0) {
            current[idx] = device
        } else {
            current += device
        }
        saveLinkedDevices(current)
        _linkedDevices.value = current
    }

    fun updateDeviceLastSynced(deviceId: String, timestamp: Long = System.currentTimeMillis()) {
        val current = _linkedDevices.value.map {
            if (it.deviceId == deviceId) it.copy(lastSyncedAt = timestamp) else it
        }
        saveLinkedDevices(current)
        _linkedDevices.value = current
    }

    fun removeLinkedDevice(deviceId: String) {
        val remaining = _linkedDevices.value.filterNot { it.deviceId == deviceId }
        saveLinkedDevices(remaining)
        _linkedDevices.value = remaining
    }

    fun isValidPairToken(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return _linkedDevices.value.any { constantTimeEquals(it.pairToken, token) }
    }

    fun generatePairToken(): String {
        val bytes = ByteArray(24).also { secureRandom.nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun getPreferredSeekSeconds(): Int {
        val saved = prefs.getInt(KEY_PREFERRED_SEEK_SECONDS, 10)
        return if (saved in listOf(10, 15, 30)) saved else 10
    }

    fun setPreferredSeekSeconds(seconds: Int) {
        val safe = if (seconds in listOf(10, 15, 30)) seconds else 10
        prefs.edit().putInt(KEY_PREFERRED_SEEK_SECONDS, safe).apply()
    }

    fun savePlaybackPosition(itemId: String, positionMs: Long) {
        if (itemId.isBlank()) return
        val key = "$KEY_RESUME_PREFIX$itemId"
        if (positionMs <= 0L) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putLong(key, positionMs).apply()
        }
    }

    fun getPlaybackPosition(itemId: String): Long {
        if (itemId.isBlank()) return 0L
        return prefs.getLong("$KEY_RESUME_PREFIX$itemId", 0L)
    }

    fun replaceRemoteLocalItems(items: List<RemoteLocalItem>) {
        prefs.edit().putString(KEY_REMOTE_LOCAL_ITEMS, json.encodeToString(items)).apply()
        _remoteLocalItems.value = items
    }

    fun clearRemoteLocalItems() {
        prefs.edit().remove(KEY_REMOTE_LOCAL_ITEMS).apply()
        _remoteLocalItems.value = emptyList()
    }

    private fun setCurrentAccount(dto: TvLinkAccountDto) {
        prefs.edit().putString(KEY_CURRENT_ACCOUNT, json.encodeToString(dto)).apply()
        _currentAccount.value = dto
    }

    private fun loadCurrentAccount(): TvLinkAccountDto? {
        val raw = prefs.getString(KEY_CURRENT_ACCOUNT, null) ?: return null
        return runCatching { json.decodeFromString<TvLinkAccountDto>(raw) }.getOrNull()
    }

    private fun loadAccounts(): List<TvLinkAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<TvLinkAccount>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveAccounts(accounts: List<TvLinkAccount>) {
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(accounts)).apply()
    }

    private fun loadLinkedDevices(): List<LinkedTvDevice> {
        val raw = prefs.getString(KEY_LINKED_DEVICES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<LinkedTvDevice>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveLinkedDevices(devices: List<LinkedTvDevice>) {
        prefs.edit().putString(KEY_LINKED_DEVICES, json.encodeToString(devices)).apply()
    }

    private fun loadRemoteLocalItems(): List<RemoteLocalItem> {
        val raw = prefs.getString(KEY_REMOTE_LOCAL_ITEMS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<RemoteLocalItem>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadDeviceRole(): TvLinkDeviceRole {
        val saved = prefs.getString(KEY_DEVICE_ROLE, null)
        if (saved != null) {
            runCatching { TvLinkDeviceRole.valueOf(saved) }.getOrNull()?.let { return it }
        }
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
            TvLinkDeviceRole.TV
        } else {
            TvLinkDeviceRole.PHONE
        }
    }

    private fun ensurePairingCode(): String {
        val existing = prefs.getString(KEY_PAIRING_CODE, null)
        if (existing != null && existing.length == 6 && existing.all { it.isDigit() }) {
            return existing
        }
        return regeneratePairingCode()
    }

    private fun generateSixDigitCode(): String =
        (100000 + secureRandom.nextInt(900000)).toString()

    private fun hashPassword(password: String, salt: String): String {
        var bytes = "$salt:$password".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256")
        repeat(4096) {
            bytes = digest.digest(bytes)
        }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val ab = a.toByteArray(Charsets.UTF_8)
        val bb = b.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(ab, bb)
    }

    companion object {
        private const val PREFS_NAME = "kototoro_tvlink_prefs"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_DEVICE_ROLE = "device_role"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_CURRENT_ACCOUNT = "current_account_json"
        private const val KEY_LINKED_DEVICES = "linked_devices_json"
        private const val KEY_REMOTE_LOCAL_ITEMS = "remote_local_items_json"
        private const val KEY_PREFERRED_SEEK_SECONDS = "preferred_seek_seconds"
        private const val KEY_RESUME_PREFIX = "resume_pos_"
    }
}
