package app.yokai.tv.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.yokai.tv.data.DeviceRole
import app.yokai.tv.data.YokaiStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneAppScreen(
    viewModel: YokaiViewModel,
    onPlay: (id: String, title: String, url: String, mime: String, host: String) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var showQr by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val message by viewModel.messageFlow.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusyFlow.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.addPickedMedia(uris)
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    if (showQr) {
        QrScannerDialog(
            onScanned = { raw -> showQr = false; viewModel.pairFromQr(raw) },
            onDismiss = { showQr = false },
        )
    }

    val titles = listOf("Local", "Library", "TV Link", "crepo", "Account")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Yokai • ${titles[tab]}") },
                actions = {
                    if (isBusy) CircularProgressIndicator(modifier = Modifier.padding(end = 12.dp).size(22.dp), strokeWidth = 2.dp)
                    IconButton(onClick = { viewModel.setRole(DeviceRole.TV) }, modifier = Modifier.testTag("switch_to_tv_btn")) {
                        Icon(Icons.Filled.Tv, contentDescription = "Switch to TV mode")
                    }
                },
            )
        },
        floatingActionButton = {
            if (tab == 0) {
                FloatingActionButton(
                    onClick = { picker.launch(arrayOf("video/*", "audio/*", "application/pdf", "application/epub+zip", "application/zip")) },
                    modifier = Modifier.testTag("add_local_media_fab"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add local videos or books")
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Folder, null) }, label = { Text("Local") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.Favorite, null) }, label = { Text("Library") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.Tv, null) }, label = { Text("TV Link") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Filled.Extension, null) }, label = { Text("crepo") })
                NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Filled.AccountCircle, null) }, label = { Text("Account") })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            when (tab) {
                0 -> LocalTab(viewModel, onPlay)
                1 -> LibraryTab(viewModel, onPlay)
                2 -> TvLinkTab(viewModel, onScanQr = { showQr = true })
                3 -> CrepoTab(viewModel)
                else -> AccountTab(viewModel)
            }
        }
    }
}

@Composable
private fun LocalTab(
    viewModel: YokaiViewModel,
    onPlay: (String, String, String, String, String) -> Unit,
) {
    val localItems by viewModel.localItemsFlow.collectAsStateWithLifecycle()
    val remoteItems by viewModel.remoteItemsFlow.collectAsStateWithLifecycle()
    val library by viewModel.libraryFlow.collectAsStateWithLifecycle()

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                "Tap + to pick videos/files from your phone. Any linked TV streams them over Wi-Fi via UPnP/DLNA.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        if (localItems.isEmpty() && remoteItems.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text("No files added yet. Tap + to select videos to play or stream to your TV.", modifier = Modifier.padding(16.dp))
                }
            }
        }
        items(localItems, key = { it.id }) { item ->
            val fav = library.firstOrNull { it.id == item.id }?.isFavorite == true
            Card(onClick = { onPlay(item.id, item.title, item.uriString, item.mimeType, "This Phone") }, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall)
                        Text("${item.mediaKind.uppercase()} • ${formatSize(item.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { viewModel.toggleFavorite(item.id, item.title, item.uriString, item.mimeType, item.mediaKind, "This Phone") }) {
                        Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, contentDescription = "Toggle favorite")
                    }
                    IconButton(onClick = { viewModel.removeLocalMedia(item.id) }) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove")
                    }
                }
            }
        }
        if (remoteItems.isNotEmpty()) {
            item { Text("From Linked Device", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            items(remoteItems, key = { "r_${it.id}" }) { item ->
                Card(onClick = { onPlay(item.id, item.title, item.streamUrl, item.mimeType, item.hostDeviceName) }, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                            Text("${item.hostDeviceName} • ${formatSize(item.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Stream")
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryTab(
    viewModel: YokaiViewModel,
    onPlay: (String, String, String, String, String) -> Unit,
) {
    val library by viewModel.libraryFlow.collectAsStateWithLifecycle()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item { Spacer(Modifier.height(4.dp)) }
        if (library.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text("Favorites, bookmarks, and watch history will appear here and sync with your TV.", modifier = Modifier.padding(16.dp))
                }
            }
        }
        items(library, key = { it.id }) { entry ->
            Card(
                onClick = { if (entry.streamUrl.isNotBlank()) onPlay(entry.id, entry.title, entry.streamUrl, entry.mimeType, entry.hostName) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (entry.isFavorite) Icons.Filled.Favorite else Icons.Filled.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        val resumeSec = entry.lastPositionMs / 1000L
                        Text(
                            text = buildString {
                                if (entry.isFavorite) append("Favorite • ")
                                if (entry.isBookmarked) append("Bookmarked • ")
                                if (resumeSec > 0) append("Resume ${resumeSec}s") else append(entry.mediaKind.uppercase())
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { viewModel.toggleBookmark(entry.id, entry.title, entry.streamUrl, entry.mimeType, entry.mediaKind, entry.hostName) }) {
                        Icon(Icons.Filled.Bookmark, contentDescription = "Toggle bookmark")
                    }
                }
            }
        }
    }
}

@Composable
private fun TvLinkTab(viewModel: YokaiViewModel, onScanQr: () -> Unit) {
    val serverState by viewModel.serverStateFlow.collectAsStateWithLifecycle()
    val linked by viewModel.linkedDevicesFlow.collectAsStateWithLifecycle()
    val discovered by viewModel.discoveredFlow.collectAsStateWithLifecycle()
    val seekStep by viewModel.seekStepFlow.collectAsStateWithLifecycle()
    var host by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("UPnP / DLNA Server", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (serverState.isRunning) "Streaming at ${serverState.host}:${serverState.port} (${serverState.localFileCount} files)"
                            else serverState.lastError ?: "Stopped",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = serverState.isRunning, onCheckedChange = { if (it) viewModel.startServer() else viewModel.stopServer() }, modifier = Modifier.testTag("phone_server_switch"))
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Link to TV", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onScanQr, modifier = Modifier.testTag("scan_tv_qr_btn")) {
                            Icon(Icons.Filled.QrCodeScanner, null)
                            Text("Scan QR", modifier = Modifier.padding(start = 6.dp))
                        }
                        OutlinedButton(onClick = viewModel::discoverOnWifi, modifier = Modifier.testTag("find_tv_wifi_btn")) {
                            Icon(Icons.Filled.Wifi, null)
                            Text("Find TV", modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("TV Wi-Fi IP") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("6-digit TV code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = { viewModel.pairWith(host, 8765, code) }, modifier = Modifier.testTag("link_tv_btn")) {
                        Icon(Icons.Filled.Link, null)
                        Text("Link & Sync", modifier = Modifier.padding(start = 6.dp))
                    }
                    discovered.forEach { d ->
                        OutlinedButton(onClick = { host = d.host }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Tv, null)
                            Text("${d.deviceName} (${d.host})", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Default TV Remote Seek Step", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YokaiStore.SEEK_STEPS.forEach { step ->
                            FilterChip(selected = seekStep == step, onClick = { viewModel.setSeekStep(step) }, label = { Text("${step}s") })
                        }
                    }
                }
            }
        }
        items(linked, key = { it.deviceId }) { dev ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(dev.deviceName, style = MaterialTheme.typography.titleSmall)
                        Text("${dev.role.name} • ${dev.host}:${dev.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { viewModel.syncDevice(dev) }) { Icon(Icons.Filled.Sync, contentDescription = "Sync") }
                    IconButton(onClick = { viewModel.unlinkDevice(dev.deviceId) }) { Icon(Icons.Filled.DeleteOutline, contentDescription = "Unlink") }
                }
            }
        }
    }
}

@Composable
private fun CrepoTab(viewModel: YokaiViewModel) {
    val status by viewModel.crepoStatusFlow.collectAsStateWithLifecycle()
    var urlInput by remember { mutableStateOf(viewModel.crepoUrl) }

    LaunchedEffect(Unit) {
        if (status.plugins.isEmpty() && status.error == null && !status.isLoading) {
            viewModel.fetchCrepo()
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Built-in Extension Repository", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = urlInput, onValueChange = { urlInput = it }, label = { Text("CloudStream Repo URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { viewModel.fetchCrepo(urlInput) }, modifier = Modifier.testTag("fetch_crepo_btn")) {
                        Icon(Icons.Filled.Refresh, null)
                        Text("Load Extensions", modifier = Modifier.padding(start = 6.dp))
                    }
                    if (status.isLoading) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    status.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    status.resolvedUrl?.let { Text("Connected: $it", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        items(status.plugins, key = { "${it.name}_${it.version}" }) { p ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall)
                    Text("${p.language.uppercase()} • v${p.version} • ${p.repoName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun AccountTab(viewModel: YokaiViewModel) {
    val account by viewModel.accountFlow.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Yokai Account (Local Wi-Fi Sync)", style = MaterialTheme.typography.titleMedium)
                if (account != null) {
                    Text(account!!.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(account!!.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = viewModel::signOut, modifier = Modifier.testTag("sign_out_btn")) {
                        Icon(Icons.AutoMirrored.Filled.Logout, null)
                        Text("Sign Out", modifier = Modifier.padding(start = 6.dp))
                    }
                } else {
                    if (creating) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (creating) viewModel.createAccount(name, email, password) else viewModel.signIn(email, password) }, modifier = Modifier.testTag("auth_submit_btn")) {
                            Text(if (creating) "Create Account" else "Sign In")
                        }
                        TextButton(onClick = { creating = !creating }) {
                            Text(if (creating) "Have an account?" else "Create Account")
                        }
                    }
                }
            }
        }
    }
}
