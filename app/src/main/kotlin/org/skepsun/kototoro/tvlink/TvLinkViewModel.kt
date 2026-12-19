package org.skepsun.kototoro.tvlink

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.skepsun.kototoro.extensions.repo.RepoAvailableExtension
import javax.inject.Inject

@HiltViewModel
class TvLinkViewModel @Inject constructor(
    private val store: TvLinkStore,
    private val server: TvLinkUpnpServer,
    private val crepoInstaller: BuiltInCrepoInstaller,
) : ViewModel() {

    val accountFlow: StateFlow<TvLinkAccountDto?> = store.currentAccountFlow
    val deviceRoleFlow: StateFlow<TvLinkDeviceRole> = store.deviceRoleFlow
    val pairingCodeFlow: StateFlow<String> = store.pairingCodeFlow
    val linkedDevicesFlow: StateFlow<List<LinkedTvDevice>> = store.linkedDevicesFlow
    val remoteLocalItemsFlow: StateFlow<List<RemoteLocalItem>> = store.remoteLocalItemsFlow
    val serverStateFlow: StateFlow<UpnpServerState> = server.stateFlow

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredTvDevice>>(emptyList())
    val discoveredDevicesFlow: StateFlow<List<DiscoveredTvDevice>> = _discoveredDevices.asStateFlow()

    private val _crepoExtensions = MutableStateFlow<List<RepoAvailableExtension>>(emptyList())
    val crepoExtensionsFlow: StateFlow<List<RepoAvailableExtension>> = _crepoExtensions.asStateFlow()

    private val _crepoReady = MutableStateFlow(false)
    val crepoReadyFlow: StateFlow<Boolean> = _crepoReady.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusyFlow: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessageFlow: StateFlow<String?> = _statusMessage.asStateFlow()

    val deviceName: String
        get() = store.deviceName

    fun currentPairingInfo(): TvPairingInfo = server.currentPairingInfo()

    fun setRole(role: TvLinkDeviceRole) {
        store.setDeviceRole(role)
        _statusMessage.value = "Switched to ${if (role == TvLinkDeviceRole.TV) "TV" else "Phone"} mode"
    }

    fun regenerateCode() {
        store.regeneratePairingCode()
        _statusMessage.value = "Generated a new 6-digit pairing code"
    }

    fun createAccount(displayName: String, email: String, password: String) {
        store.createAccount(displayName, email, password)
            .onSuccess { _statusMessage.value = "Signed in as ${it.displayName}" }
            .onFailure { _statusMessage.value = it.message ?: "Could not create account" }
    }

    fun signIn(email: String, password: String) {
        store.signIn(email, password)
            .onSuccess { _statusMessage.value = "Welcome back, ${it.displayName}" }
            .onFailure { _statusMessage.value = it.message ?: "Sign-in failed" }
    }

    fun signOut() {
        store.signOut()
        _statusMessage.value = "Signed out"
    }

    fun discoverOnWifi() {
        viewModelScope.launch {
            _isBusy.value = true
            _statusMessage.value = "Searching Wi-Fi for Yokai devices..."
            val peers = TvLinkClient.discoverPeers()
            _discoveredDevices.value = peers.filterNot { it.deviceId == store.deviceId }
            _statusMessage.value = if (_discoveredDevices.value.isEmpty()) {
                "No devices found yet. Make sure both devices are on the same Wi-Fi and TV Link server is running."
            } else {
                "Found ${_discoveredDevices.value.size} device(s) on Wi-Fi"
            }
            _isBusy.value = false
        }
    }

    fun pairFromQrOrLink(rawUri: String) {
        val parsed = TvLinkClient.parsePairingUri(rawUri)
        if (parsed == null) {
            _statusMessage.value = "Unrecognized TV Link QR code"
            return
        }
        pairWithHost(parsed.host, parsed.port, parsed.pairingCode, parsed.deviceName)
    }

    fun pairWithHost(host: String, port: Int, code: String, label: String = host) {
        val cleanHost = host.trim()
        val cleanCode = code.filter { it.isDigit() }
        if (cleanHost.isBlank() || cleanCode.length != 6) {
            _statusMessage.value = "Enter a valid Wi-Fi IP address and 6-digit code"
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _statusMessage.value = "Linking with $label..."
            val envelope = runCatching { server.buildSyncEnvelope() }.getOrNull()
            val req = TvLinkPairRequest(
                pairingCode = cleanCode,
                clientDeviceId = store.deviceId,
                clientDeviceName = store.deviceName,
                clientRole = store.deviceRoleFlow.value,
                clientPort = server.stateFlow.value.port,
                account = store.currentAccountFlow.value,
                syncEnvelope = envelope,
            )
            TvLinkClient.pair(cleanHost, port, req)
                .onSuccess { resp ->
                    store.upsertLinkedDevice(
                        LinkedTvDevice(
                            deviceId = resp.serverDeviceId.ifBlank { "$cleanHost:$port" },
                            deviceName = resp.serverDeviceName.ifBlank { label },
                            role = resp.serverRole,
                            host = cleanHost,
                            port = resp.serverPort,
                            pairToken = resp.pairToken,
                            accountEmail = resp.account?.email,
                        ),
                    )
                    resp.syncEnvelope?.let { server.applySyncEnvelope(it, cleanHost) }
                    _statusMessage.value = "Linked and synced with ${resp.serverDeviceName.ifBlank { label }}"
                }
                .onFailure {
                    _statusMessage.value = it.message ?: "Pairing failed"
                }
            _isBusy.value = false
        }
    }

    fun syncDevice(device: LinkedTvDevice) {
        viewModelScope.launch {
            _isBusy.value = true
            _statusMessage.value = "Syncing with ${device.deviceName}..."
            val outgoing = runCatching { server.buildSyncEnvelope() }.getOrElse {
                _statusMessage.value = it.message ?: "Could not prepare backup snapshot"
                _isBusy.value = false
                return@launch
            }
            TvLinkClient.sync(device, outgoing)
                .onSuccess { incoming ->
                    server.applySyncEnvelope(incoming, device.host)
                    _statusMessage.value = "Synced history, favorites, bookmarks & ${incoming.localFiles.size} local file(s)"
                }
                .onFailure {
                    _statusMessage.value = it.message ?: "Sync failed"
                }
            _isBusy.value = false
        }
    }

    fun unlinkDevice(deviceId: String) {
        store.removeLinkedDevice(deviceId)
        _statusMessage.value = "Device unlinked"
    }

    fun clearStatus() {
        _statusMessage.value = null
    }

    fun bootstrapBuiltInCrepo() {
        viewModelScope.launch {
            val result = crepoInstaller.ensureBundledAndRegistered()
            _crepoReady.value = result.repoRegistered || result.bundledInstalledCount > 0
            _crepoExtensions.value = result.availableExtensions
            if (result.bundledInstalledCount > 0) {
                _statusMessage.value = "Loaded ${result.bundledInstalledCount} built-in crepo extension(s)"
            }
        }
    }

    fun refreshCrepoExtensions() {
        viewModelScope.launch {
            _isBusy.value = true
            _statusMessage.value = "Checking crepo extensions..."
            val list = crepoInstaller.refreshAvailableExtensions()
            _crepoExtensions.value = list
            _crepoReady.value = list.isNotEmpty()
            _statusMessage.value = if (list.isEmpty()) {
                "No online crepo plugins found yet (verify repo is public or bundled)."
            } else {
                "Found ${list.size} crepo extension(s)"
            }
            _isBusy.value = false
        }
    }

    fun installCrepoExtension(ext: RepoAvailableExtension) {
        viewModelScope.launch {
            _isBusy.value = true
            _statusMessage.value = "Installing ${ext.name}..."
            crepoInstaller.installExtension(ext)
                .onSuccess { _statusMessage.value = "Installed ${ext.name}" }
                .onFailure { _statusMessage.value = "Failed to install ${ext.name}: ${it.message}" }
            _isBusy.value = false
        }
    }

    fun installAllCrepoExtensions() {
        val list = _crepoExtensions.value
        if (list.isEmpty()) {
            refreshCrepoExtensions()
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            var ok = 0
            for (ext in list) {
                if (crepoInstaller.installExtension(ext).isSuccess) ok++
            }
            _statusMessage.value = "Installed $ok/${list.size} crepo extension(s)"
            _isBusy.value = false
        }
    }
}
