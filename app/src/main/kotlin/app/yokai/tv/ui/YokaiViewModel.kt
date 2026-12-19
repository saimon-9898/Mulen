package app.yokai.tv.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.yokai.tv.data.AccountDto
import app.yokai.tv.data.CrepoFetcher
import app.yokai.tv.data.CrepoStatus
import app.yokai.tv.data.DeviceRole
import app.yokai.tv.data.DiscoveredDevice
import app.yokai.tv.data.LibraryEntry
import app.yokai.tv.data.LinkedDevice
import app.yokai.tv.data.LocalMediaItem
import app.yokai.tv.data.PairRequest
import app.yokai.tv.data.PairingInfo
import app.yokai.tv.data.RemoteMediaItem
import app.yokai.tv.data.ServerState
import app.yokai.tv.data.YokaiStore
import app.yokai.tv.server.TvLinkClient
import app.yokai.tv.server.TvLinkUpnpServer
import app.yokai.tv.server.TvLinkUpnpService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest

class YokaiViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()
    private val store = YokaiStore.get(ctx)
    private val server = TvLinkUpnpServer.get(ctx)

    val accountFlow: StateFlow<AccountDto?> = store.accountFlow
    val roleFlow: StateFlow<DeviceRole> = store.roleFlow
    val pairingCodeFlow: StateFlow<String> = store.pairingCodeFlow
    val linkedDevicesFlow: StateFlow<List<LinkedDevice>> = store.linkedDevicesFlow
    val libraryFlow: StateFlow<List<LibraryEntry>> = store.libraryEntriesFlow
    val localItemsFlow: StateFlow<List<LocalMediaItem>> = store.localItemsFlow
    val remoteItemsFlow: StateFlow<List<RemoteMediaItem>> = store.remoteItemsFlow
    val seekStepFlow: StateFlow<Int> = store.seekStepSecondsFlow
    val serverStateFlow: StateFlow<ServerState> = server.stateFlow

    private val _discovered = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredFlow: StateFlow<List<DiscoveredDevice>> = _discovered.asStateFlow()

    private val _crepoStatus = MutableStateFlow(CrepoStatus())
    val crepoStatusFlow: StateFlow<CrepoStatus> = _crepoStatus.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusyFlow: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val messageFlow: StateFlow<String?> = _message.asStateFlow()

    val crepoUrl: String
        get() = store.getCrepoUrl()

    init {
        if (store.roleFlow.value == DeviceRole.TV) {
            startServer()
            fetchCrepo()
        }
    }

    fun currentPairingInfo(): PairingInfo = server.currentPairingInfo()

    fun setRole(role: DeviceRole) {
        store.setRole(role)
        if (role == DeviceRole.TV) {
            startServer()
            fetchCrepo()
        }
        _message.value = "Switched to ${if (role == DeviceRole.TV) "TV" else "Phone"} mode"
    }

    fun startServer() {
        runCatching { TvLinkUpnpService.start(ctx) }
            .onFailure { server.start() }
    }

    fun stopServer() {
        runCatching { TvLinkUpnpService.stop(ctx) }
            .onFailure { server.stop() }
    }

    fun regenerateCode() {
        store.regeneratePairingCode()
        _message.value = "Generated new 6-digit code"
    }

    fun setSeekStep(seconds: Int) {
        store.setSeekStepSeconds(seconds)
        _message.value = "Remote Left/Right seek set to ${seconds}s"
    }

    fun signIn(email: String, password: String) {
        store.signIn(email, password)
            .onSuccess { _message.value = "Signed in as ${it.displayName}" }
            .onFailure { _message.value = it.message ?: "Sign-in failed" }
    }

    fun createAccount(name: String, email: String, password: String) {
        store.createAccount(name, email, password)
            .onSuccess { _message.value = "Created account for ${it.displayName}" }
            .onFailure { _message.value = it.message ?: "Account creation failed" }
    }

    fun signOut() {
        store.signOut()
        _message.value = "Signed out"
    }

    fun addPickedMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val items = uris.mapNotNull { uri ->
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Media"
            var size = 0L
            runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !c.isNull(nameIdx)) fileName = c.getString(nameIdx)
                        if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                    }
                }
            }
            val mime = ctx.contentResolver.getType(uri) ?: guessMime(fileName)
            val id = shortHash(uri.toString())
            LocalMediaItem(
                id = id,
                title = fileName.substringBeforeLast('.').replace('_', ' ').ifBlank { fileName },
                fileName = fileName,
                uriString = uri.toString(),
                mimeType = mime,
                sizeBytes = size,
                mediaKind = classifyKind(mime, fileName),
            )
        }
        store.addLocalMedia(items)
        _message.value = "Added ${items.size} file(s) ready to stream to TV"
    }

    fun removeLocalMedia(id: String) {
        store.removeLocalMedia(id)
    }

    fun toggleFavorite(id: String, title: String, streamUrl: String = "", mimeType: String = "video/mp4", mediaKind: String = "video", hostName: String = "") {
        store.toggleFavorite(id, title, streamUrl, mimeType, mediaKind, hostName)
    }

    fun toggleBookmark(id: String, title: String, streamUrl: String = "", mimeType: String = "video/mp4", mediaKind: String = "video", hostName: String = "") {
        store.toggleBookmark(id, title, streamUrl, mimeType, mediaKind, hostName)
    }

    fun discoverOnWifi() {
        viewModelScope.launch {
            _isBusy.value = true
            _message.value = "Scanning Wi-Fi for Yokai TV..."
            val peers = TvLinkClient.discoverPeers().filterNot { it.deviceId == store.deviceId }
            _discovered.value = peers
            _message.value = if (peers.isEmpty()) "No TV found yet. Ensure same Wi-Fi and TV app is open." else "Found ${peers.size} device(s)"
            _isBusy.value = false
        }
    }

    fun pairFromQr(raw: String) {
        val parsed = TvLinkClient.parsePairingUri(raw)
        if (parsed == null) {
            _message.value = "Unrecognized TV QR code"
            return
        }
        pairWith(parsed.host, parsed.port, parsed.pairingCode, parsed.deviceName)
    }

    fun pairWith(host: String, port: Int, code: String, label: String = host) {
        val cleanHost = host.trim()
        val cleanCode = code.filter { it.isDigit() }
        if (cleanHost.isBlank() || cleanCode.length != 6) {
            _message.value = "Enter TV Wi-Fi IP and 6-digit code"
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _message.value = "Linking with $label..."
            if (!server.stateFlow.value.isRunning) startServer()
            val req = PairRequest(
                pairingCode = cleanCode,
                clientDeviceId = store.deviceId,
                clientDeviceName = store.deviceName,
                clientRole = store.roleFlow.value,
                clientPort = server.stateFlow.value.port,
                account = store.accountFlow.value,
                syncEnvelope = server.buildSyncEnvelope(),
            )
            TvLinkClient.pair(cleanHost, port, req)
                .onSuccess { resp ->
                    store.upsertLinkedDevice(
                        LinkedDevice(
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
                    _message.value = "Linked & synced with ${resp.serverDeviceName.ifBlank { label }}"
                }
                .onFailure { _message.value = it.message ?: "Pairing failed" }
            _isBusy.value = false
        }
    }

    fun syncDevice(device: LinkedDevice) {
        viewModelScope.launch {
            _isBusy.value = true
            _message.value = "Syncing with ${device.deviceName}..."
            TvLinkClient.sync(device, server.buildSyncEnvelope())
                .onSuccess { incoming ->
                    server.applySyncEnvelope(incoming, device.host)
                    _message.value = "Synced account, history, favorites & ${incoming.localFiles.size} file(s)"
                }
                .onFailure { _message.value = it.message ?: "Sync failed" }
            _isBusy.value = false
        }
    }

    fun unlinkDevice(deviceId: String) {
        store.removeLinkedDevice(deviceId)
        _message.value = "Device unlinked"
    }

    fun fetchCrepo(customUrl: String? = null) {
        val target = customUrl?.trim()?.takeIf { it.isNotEmpty() } ?: store.getCrepoUrl()
        store.setCrepoUrl(target)
        viewModelScope.launch {
            _crepoStatus.value = _crepoStatus.value.copy(isLoading = true, error = null)
            _crepoStatus.value = CrepoFetcher.fetchRepo(target)
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun shortHash(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .take(10)
            .joinToString("") { "%02x".format(it) }

    private fun classifyKind(mime: String, name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts") -> "video"
            mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "flac", "ogg") -> "audio"
            ext in setOf("cbz", "cbr", "zip") -> "comic"
            ext in setOf("epub", "pdf", "txt") -> "book"
            else -> "video"
        }
    }

    private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "epub" -> "application/epub+zip"
        "pdf" -> "application/pdf"
        "cbz" -> "application/vnd.comicbook+zip"
        else -> "video/mp4"
    }
}
