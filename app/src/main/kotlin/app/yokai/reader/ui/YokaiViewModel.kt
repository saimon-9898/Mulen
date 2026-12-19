package app.yokai.reader.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.yokai.reader.YokaiApplication
import app.yokai.reader.data.db.BookmarkEntity
import app.yokai.reader.data.db.HistoryEntity
import app.yokai.reader.data.db.LinkedDeviceEntity
import app.yokai.reader.data.db.MediaItemEntity
import app.yokai.reader.data.db.UserAccountEntity
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.data.model.DiscoveredTv
import app.yokai.reader.data.model.PairRequest
import app.yokai.reader.data.model.TvPairingInfo
import app.yokai.reader.data.model.UpnpServerStatus
import app.yokai.reader.server.NetworkUtils
import app.yokai.reader.server.TvLinkClient
import app.yokai.reader.server.UpnpServerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YokaiTransientState(
    val isBusy: Boolean = false,
    val isScanningLan: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val discoveredTvs: List<DiscoveredTv> = emptyList(),
    val selectedMediaId: String? = null,
    val readingMediaId: String? = null,
    val remotePreviewText: String? = null,
    val isLoadingPreview: Boolean = false,
    val formatFilter: String? = null
)

data class YokaiUiState(
    val activeAccount: UserAccountEntity? = null,
    val deviceRole: DeviceRole = DeviceRole.PHONE,
    val deviceId: String = "",
    val deviceName: String = "Yokai",
    val pairingCode: String = "000000",
    val allMedia: List<MediaItemEntity> = emptyList(),
    val favorites: List<MediaItemEntity> = emptyList(),
    val localStorage: List<MediaItemEntity> = emptyList(),
    val history: List<HistoryEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val linkedDevices: List<LinkedDeviceEntity> = emptyList(),
    val serverStatus: UpnpServerStatus = UpnpServerStatus(),
    val transient: YokaiTransientState = YokaiTransientState()
) {
    val myTvPairingInfo: TvPairingInfo
        get() = TvPairingInfo(
            deviceId = deviceId,
            deviceName = deviceName,
            hostIp = serverStatus.hostIp,
            port = serverStatus.port,
            pairingCode = pairingCode
        )
}

class YokaiViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YokaiApplication
    private val repo = app.repository
    private val prefs = app.preferences
    private val server = app.upnpServer

    private val transientState = MutableStateFlow(YokaiTransientState())
    private val deviceIdentity = MutableStateFlow(Triple("", "Yokai", "000000"))

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
            deviceIdentity.value = prefs.ensureDeviceIdentity()
            server.refreshSharedCount()
        }
        viewModelScope.launch {
            prefs.deviceNameFlow.collect { name ->
                deviceIdentity.update { it.copy(second = name) }
            }
        }
        viewModelScope.launch {
            prefs.pairingCodeFlow.collect { code ->
                deviceIdentity.update { it.copy(third = code) }
            }
        }
    }

    val uiState: StateFlow<YokaiUiState> = combine(
        combine(
            repo.activeAccountFlow,
            prefs.deviceRoleFlow,
            deviceIdentity,
            server.status
        ) { account, role, identity, status ->
            Triple(account, role, identity to status)
        },
        combine(
            repo.allMediaFlow,
            repo.favoritesFlow,
            repo.localStorageFlow
        ) { all, fav, local -> Triple(all, fav, local) },
        combine(
            repo.historyFlow,
            repo.bookmarksFlow,
            repo.linkedDevicesFlow,
            transientState
        ) { history, bookmarks, devices, trans ->
            Quad(history, bookmarks, devices, trans)
        }
    ) { part1, part2, part3 ->
        val (account, role, idAndStatus) = part1
        val (identity, srvStatus) = idAndStatus
        val (all, fav, local) = part2
        YokaiUiState(
            activeAccount = account,
            deviceRole = role,
            deviceId = identity.first,
            deviceName = identity.second,
            pairingCode = identity.third,
            allMedia = all,
            favorites = fav,
            localStorage = local,
            history = part3.first,
            bookmarks = part3.second,
            linkedDevices = part3.third,
            serverStatus = srvStatus,
            transient = part3.fourth
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = YokaiUiState()
    )

    fun clearMessages() {
        transientState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun setFormatFilter(format: String?) {
        transientState.update { it.copy(formatFilter = format) }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repo.signIn(email, password)
            transientState.update {
                it.copy(
                    isBusy = false,
                    errorMessage = result.exceptionOrNull()?.message,
                    statusMessage = if (result.isSuccess) "Welcome back!" else null
                )
            }
        }
    }

    fun registerAccount(email: String, displayName: String, password: String) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repo.registerAccount(email, displayName, password)
            transientState.update {
                it.copy(
                    isBusy = false,
                    errorMessage = result.exceptionOrNull()?.message,
                    statusMessage = if (result.isSuccess) "Account created and signed in!" else null
                )
            }
        }
    }

    fun signInWithDemoProfile() {
        viewModelScope.launch {
            repo.signInWithDemoProfile()
            transientState.update { it.copy(statusMessage = "Signed in as Alex Reader (local profile).") }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repo.signOut()
            transientState.update { it.copy(statusMessage = "Signed out.") }
        }
    }

    fun setDeviceRole(role: DeviceRole) {
        viewModelScope.launch {
            prefs.setDeviceRole(role)
            transientState.update {
                it.copy(statusMessage = "Switched to ${role.label} mode.")
            }
        }
    }

    fun regeneratePairingCode() {
        viewModelScope.launch {
            val code = prefs.regeneratePairingCode()
            deviceIdentity.update { it.copy(third = code) }
            transientState.update { it.copy(statusMessage = "New TV pairing code generated.") }
        }
    }

    fun toggleFavorite(mediaId: String) {
        viewModelScope.launch {
            repo.toggleFavorite(mediaId)
            syncAllLinkedDevicesSilently()
        }
    }

    fun toggleDownload(mediaId: String) {
        viewModelScope.launch {
            repo.toggleDownload(mediaId)
            server.refreshSharedCount()
            transientState.update { it.copy(statusMessage = "Local storage updated & shared via UPnP.") }
            syncAllLinkedDevicesSilently()
        }
    }

    fun importLocalFile(uri: Uri) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true) }
            val res = repo.importLocalDocument(uri)
            server.refreshSharedCount()
            transientState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = res.getOrNull()?.let { item -> "Added \"${item.title}\" to UPnP Local Storage!" },
                    errorMessage = res.exceptionOrNull()?.message
                )
            }
            if (res.isSuccess) syncAllLinkedDevicesSilently()
        }
    }

    fun openMediaDetail(mediaId: String?) {
        transientState.update { it.copy(selectedMediaId = mediaId) }
    }

    fun openReader(item: MediaItemEntity) {
        transientState.update {
            it.copy(
                readingMediaId = item.id,
                remotePreviewText = null,
                isLoadingPreview = item.isRemoteFromPhone && !item.mimeType.startsWith("video/")
            )
        }
        viewModelScope.launch {
            repo.recordHistory(
                mediaId = item.id,
                unitNumber = item.totalUnits,
                unitTitle = item.latestUpdateTitle,
                progressPercent = 15
            )
            if (item.isRemoteFromPhone && item.remoteStreamUrl != null && !item.mimeType.startsWith("video/")) {
                val preview = TvLinkClient.fetchRemoteTextPreview(item.remoteStreamUrl)
                transientState.update {
                    it.copy(
                        isLoadingPreview = false,
                        remotePreviewText = preview.getOrElse {
                            "Streaming from ${item.remoteHostName ?: "linked phone"} via ${item.remoteStreamUrl}\n(Ensure both devices share the same Wi-Fi network.)"
                        }
                    )
                }
            }
        }
    }

    fun closeReader() {
        transientState.update { it.copy(readingMediaId = null, remotePreviewText = null, isLoadingPreview = false) }
    }

    fun updateProgress(item: MediaItemEntity, progressPercent: Int) {
        viewModelScope.launch {
            repo.recordHistory(
                mediaId = item.id,
                unitNumber = item.totalUnits,
                unitTitle = item.latestUpdateTitle,
                progressPercent = progressPercent
            )
            syncAllLinkedDevicesSilently()
        }
    }

    fun addBookmark(item: MediaItemEntity, pageOrPosition: Int, note: String) {
        viewModelScope.launch {
            repo.addBookmark(item.id, item.totalUnits, item.latestUpdateTitle, pageOrPosition, note)
            transientState.update { it.copy(statusMessage = "Bookmark saved!") }
            syncAllLinkedDevicesSilently()
        }
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch {
            repo.deleteBookmark(id)
        }
    }

    fun startUpnpServer() {
        val intent = Intent(app, UpnpServerService::class.java).setAction(UpnpServerService.ACTION_START)
        runCatching {
            ContextCompat.startForegroundService(app, intent)
        }.onFailure {
            server.start()
        }
        viewModelScope.launch {
            server.refreshSharedCount()
            transientState.update { it.copy(statusMessage = "UPnP/DLNA Media Server running.") }
        }
    }

    fun stopUpnpServer() {
        val intent = Intent(app, UpnpServerService::class.java).setAction(UpnpServerService.ACTION_STOP)
        runCatching { app.startService(intent) }
        server.stop()
        transientState.update { it.copy(statusMessage = "UPnP/DLNA Media Server stopped.") }
    }

    fun discoverTvsOnWifi() {
        viewModelScope.launch {
            transientState.update { it.copy(isScanningLan = true, errorMessage = null) }
            val found = TvLinkClient.discoverDevicesOnLan()
            val myId = deviceIdentity.value.first
            val filtered = found.filter { it.deviceId != myId }
            transientState.update {
                it.copy(
                    isScanningLan = false,
                    discoveredTvs = filtered,
                    statusMessage = if (filtered.isEmpty()) {
                        "No other Yokai TVs answered multicast. Enter the TV IP & 6-digit code or scan the TV QR code."
                    } else {
                        "Found ${filtered.size} device(s) on your Wi-Fi!"
                    }
                )
            }
        }
    }

    fun handleQrPayload(rawQr: String) {
        val parsed = TvLinkClient.parsePairingUri(rawQr)
        if (parsed == null) {
            transientState.update { it.copy(errorMessage = "Unrecognized QR code. Scan the code shown on Yokai TV Mode.") }
            return
        }
        linkToTv(hostIp = parsed.hostIp, port = parsed.port, code = parsed.pairingCode)
    }

    fun linkToTv(hostIp: String, port: Int, code: String) {
        val cleanIp = hostIp.trim().ifEmpty { NetworkUtils.getLocalIpv4Address() }
        val cleanCode = code.replace("-", "").trim()
        if (cleanCode.length != 6) {
            transientState.update { it.copy(errorMessage = "Please enter the 6-digit code displayed on the TV.") }
            return
        }
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true, errorMessage = null) }
            val myIp = NetworkUtils.getLocalIpv4Address()
            val myPort = server.status.value.port
            val payload = repo.buildSyncPayload(myIp, myPort)
            val (myId, myName, _) = prefs.ensureDeviceIdentity()

            val response = TvLinkClient.pairWithTv(
                hostIp = cleanIp,
                port = port,
                request = PairRequest(
                    pairingCode = cleanCode,
                    senderDeviceId = myId,
                    senderDeviceName = myName,
                    senderHostIp = myIp,
                    senderPort = myPort,
                    payload = payload
                )
            )

            response.fold(
                onSuccess = { resp ->
                    if (resp.accepted) {
                        repo.saveLinkedDevice(
                            deviceId = resp.tvDeviceId.ifEmpty { "$cleanIp:$port" },
                            deviceName = resp.tvDeviceName.ifEmpty { "Yokai TV ($cleanIp)" },
                            role = DeviceRole.TV,
                            hostIp = resp.tvHostIp.ifEmpty { cleanIp },
                            port = if (resp.tvPort > 0) resp.tvPort else port,
                            pairingCode = cleanCode,
                            accountEmail = payload.account.email
                        )
                        transientState.update {
                            it.copy(isBusy = false, statusMessage = resp.message)
                        }
                    } else {
                        transientState.update {
                            it.copy(isBusy = false, errorMessage = resp.message)
                        }
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = "Could not reach TV at $cleanIp:$port (${err.message ?: "network unreachable"})."
                        )
                    }
                }
            )
        }
    }

    fun syncLinkedDevice(device: LinkedDeviceEntity) {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true, errorMessage = null) }
            val myIp = NetworkUtils.getLocalIpv4Address()
            val myPort = server.status.value.port
            val payload = repo.buildSyncPayload(myIp, myPort)
            val res = TvLinkClient.pushSync(device.hostIp, device.port, payload)
            res.fold(
                onSuccess = {
                    repo.saveLinkedDevice(
                        deviceId = device.deviceId,
                        deviceName = device.deviceName,
                        role = DeviceRole.entries.firstOrNull { it.name == device.role } ?: DeviceRole.TV,
                        hostIp = device.hostIp,
                        port = device.port,
                        pairingCode = device.pairingCode,
                        accountEmail = payload.account.email
                    )
                    transientState.update {
                        it.copy(isBusy = false, statusMessage = "Synced account & local storage with ${device.deviceName}!")
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(isBusy = false, errorMessage = "Sync failed: ${err.message}")
                    }
                }
            )
        }
    }

    fun unlinkDevice(deviceId: String) {
        viewModelScope.launch {
            repo.unlinkDevice(deviceId)
            transientState.update { it.copy(statusMessage = "Device unlinked.") }
        }
    }

    private suspend fun syncAllLinkedDevicesSilently() {
        val devices = repo.linkedDevicesFlow.first()
        if (devices.isEmpty()) return
        val myIp = NetworkUtils.getLocalIpv4Address()
        val myPort = server.status.value.port
        val payload = repo.buildSyncPayload(myIp, myPort)
        devices.forEach { dev ->
            TvLinkClient.pushSync(dev.hostIp, dev.port, payload)
        }
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
