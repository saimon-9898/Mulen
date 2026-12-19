package app.yokai.reader.data.prefs

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.yokai.reader.data.model.DeviceRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.random.Random

private val Context.yokaiDataStore: DataStore<Preferences> by preferencesDataStore(name = "yokai_prefs")

class YokaiPreferences(private val context: Context) {
    private val keyActiveUserId = stringPreferencesKey("active_user_id")
    private val keyDeviceId = stringPreferencesKey("device_id")
    private val keyDeviceName = stringPreferencesKey("device_name")
    private val keyDeviceRole = stringPreferencesKey("device_role")
    private val keyPairingCode = stringPreferencesKey("pairing_code")
    private val keyServerPort = intPreferencesKey("server_port")
    private val keyAutoStartServer = booleanPreferencesKey("auto_start_server")

    private val isSystemTv: Boolean by lazy {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    val activeUserIdFlow: Flow<String?> = context.yokaiDataStore.data.map { it[keyActiveUserId] }

    val deviceRoleFlow: Flow<DeviceRole> = context.yokaiDataStore.data.map { prefs ->
        val raw = prefs[keyDeviceRole]
        if (raw != null) {
            DeviceRole.entries.firstOrNull { it.name == raw } ?: DeviceRole.PHONE
        } else {
            if (isSystemTv) DeviceRole.TV else DeviceRole.PHONE
        }
    }

    val deviceNameFlow: Flow<String> = context.yokaiDataStore.data.map { prefs ->
        prefs[keyDeviceName] ?: defaultDeviceName()
    }

    val pairingCodeFlow: Flow<String> = context.yokaiDataStore.data.map { prefs ->
        prefs[keyPairingCode] ?: "000000"
    }

    val serverPortFlow: Flow<Int> = context.yokaiDataStore.data.map { prefs ->
        prefs[keyServerPort] ?: 8899
    }

    val autoStartServerFlow: Flow<Boolean> = context.yokaiDataStore.data.map { prefs ->
        prefs[keyAutoStartServer] ?: true
    }

    suspend fun ensureDeviceIdentity(): Triple<String, String, String> {
        val prefs = context.yokaiDataStore.data.first()
        val id = prefs[keyDeviceId] ?: UUID.randomUUID().toString().also { newId ->
            context.yokaiDataStore.edit { it[keyDeviceId] = newId }
        }
        val name = prefs[keyDeviceName] ?: defaultDeviceName().also { newName ->
            context.yokaiDataStore.edit { it[keyDeviceName] = newName }
        }
        val code = prefs[keyPairingCode] ?: generateSixDigitCode().also { newCode ->
            context.yokaiDataStore.edit { it[keyPairingCode] = newCode }
        }
        return Triple(id, name, code)
    }

    suspend fun regeneratePairingCode(): String {
        val newCode = generateSixDigitCode()
        context.yokaiDataStore.edit { it[keyPairingCode] = newCode }
        return newCode
    }

    suspend fun setActiveUserId(userId: String?) {
        context.yokaiDataStore.edit {
            if (userId == null) it.remove(keyActiveUserId) else it[keyActiveUserId] = userId
        }
    }

    suspend fun setDeviceRole(role: DeviceRole) {
        context.yokaiDataStore.edit { it[keyDeviceRole] = role.name }
    }

    suspend fun setDeviceName(name: String) {
        val trimmed = name.trim().ifEmpty { defaultDeviceName() }
        context.yokaiDataStore.edit { it[keyDeviceName] = trimmed }
    }

    suspend fun setAutoStartServer(enabled: Boolean) {
        context.yokaiDataStore.edit { it[keyAutoStartServer] = enabled }
    }

    private fun defaultDeviceName(): String {
        val model = Build.MODEL?.replaceFirstChar { it.uppercase() } ?: "Android"
        return if (isSystemTv) "Yokai TV ($model)" else "Yokai ($model)"
    }

    private fun generateSixDigitCode(): String {
        return Random.nextInt(100000, 999999).toString()
    }
}
