package org.skepsun.kototoro.tvlink

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class TvLinkActivity : ComponentActivity() {

    private val viewModel: TvLinkViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIncomingDeepLink(intent)
        if (TvLowRamConfig.isTelevision(this)) {
            viewModel.setRole(TvLinkDeviceRole.TV)
            TvLinkUpnpService.start(this)
        }
        setContent {
            MaterialTheme {
                TvLinkScreen(
                    viewModel = viewModel,
                    onBack = { finish() },
                    onStartServer = { TvLinkUpnpService.start(this) },
                    onStopServer = { TvLinkUpnpService.stop(this) },
                    onOpenTvHome = {
                        startActivity(Intent(this, TvLinkHomeActivity::class.java))
                    },
                    onStreamItem = { item -> openStream(item) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingDeepLink(intent)
    }

    private fun handleIncomingDeepLink(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("yokai://pair")) {
            viewModel.pairFromQrOrLink(data)
        }
    }

    private fun openStream(item: RemoteLocalItem) {
        if (item.mediaKind == "video") {
            startActivity(TvVideoPlayerActivity.createIntent(this, item))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(item.streamUrl), item.mimeType)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TvLinkScreen(
    viewModel: TvLinkViewModel,
    onBack: () -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onOpenTvHome: () -> Unit,
    onStreamItem: (RemoteLocalItem) -> Unit,
) {
    val account by viewModel.accountFlow.collectAsStateWithLifecycle()
    val role by viewModel.deviceRoleFlow.collectAsStateWithLifecycle()
    val pairingCode by viewModel.pairingCodeFlow.collectAsStateWithLifecycle()
    val serverState by viewModel.serverStateFlow.collectAsStateWithLifecycle()
    val linkedDevices by viewModel.linkedDevicesFlow.collectAsStateWithLifecycle()
    val discoveredDevices by viewModel.discoveredDevicesFlow.collectAsStateWithLifecycle()
    val remoteLocalItems by viewModel.remoteLocalItemsFlow.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusyFlow.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessageFlow.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showQrScanner by remember { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatus()
        }
    }

    if (showQrScanner) {
        TvLinkQrScannerDialog(
            onQrScanned = { raw ->
                showQrScanner = false
                viewModel.pairFromQrOrLink(raw)
            },
            onDismiss = { showQrScanner = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Account & TV Link") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("tvlink_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(24.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .widthIn(max = 680.dp)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            item {
                AccountCard(
                    account = account,
                    onSignIn = viewModel::signIn,
                    onCreate = viewModel::createAccount,
                    onSignOut = viewModel::signOut,
                )
            }

            item {
                DeviceModeAndServerCard(
                    role = role,
                    serverState = serverState,
                    onRoleChange = viewModel::setRole,
                    onOpenTvHome = onOpenTvHome,
                    onToggleServer = { enabled ->
                        if (enabled) onStartServer() else onStopServer()
                    },
                )
            }

            if (role == TvLinkDeviceRole.TV) {
                item {
                    val info = remember(pairingCode, serverState.host, serverState.port) {
                        viewModel.currentPairingInfo()
                    }
                    TvShowQrCard(
                        info = info,
                        onRegenerate = viewModel::regenerateCode,
                    )
                }
            } else {
                item {
                    PhoneLinkToTvCard(
                        discovered = discoveredDevices,
                        onScanQr = { showQrScanner = true },
                        onDiscoverWifi = viewModel::discoverOnWifi,
                        onPairManual = { host, code ->
                            viewModel.pairWithHost(host, TvLinkUpnpServer.DEFAULT_PORT, code)
                        },
                        onSelectDiscovered = { peer, code ->
                            viewModel.pairWithHost(peer.host, peer.port, code, peer.deviceName)
                        },
                    )
                }
            }

            if (linkedDevices.isNotEmpty()) {
                item {
                    Text(
                        text = "Linked Devices",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(linkedDevices, key = { it.deviceId }) { device ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(device.deviceName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${device.role.name} • ${device.host}:${device.port}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { viewModel.syncDevice(device) },
                                modifier = Modifier.testTag("tvlink_sync_${device.deviceId}"),
                            ) {
                                Icon(Icons.Filled.Sync, contentDescription = "Sync now")
                            }
                            IconButton(
                                onClick = { viewModel.unlinkDevice(device.deviceId) },
                                modifier = Modifier.testTag("tvlink_unlink_${device.deviceId}"),
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Unlink device")
                            }
                        }
                    }
                }
            }

            item {
                RemoteLocalStorageHeader(count = remoteLocalItems.size)
            }
            if (remoteLocalItems.isEmpty()) {
                item {
                    Text(
                        text = "Link your phone on the same Wi-Fi to browse and stream its downloaded content here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(remoteLocalItems, key = { "${it.hostAddress}:${it.id}" }) { item ->
                    Card(
                        onClick = { onStreamItem(item) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tvlink_remote_item_${item.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FolderShared,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp),
                            ) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${item.hostDeviceName} • ${item.mediaKind.uppercase()} • ${formatBytes(item.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Stream from phone",
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Tip: Enable the UPnP/DLNA Server on your phone so any linked TV or DLNA player on the same Wi-Fi can stream downloaded files directly.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun AccountCard(
    account: TvLinkAccountDto?,
    onSignIn: (String, String) -> Unit,
    onCreate: (String, String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Yokai Account",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (account != null) {
                Text(account.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = account.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier.testTag("tvlink_signout_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                    Text("Sign out", modifier = Modifier.padding(start = 8.dp))
                }
            } else {
                if (creating) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Display name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tvlink_name_input"),
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tvlink_email_input"),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tvlink_password_input"),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (creating) onCreate(name, email, password) else onSignIn(email, password)
                        },
                        modifier = Modifier.testTag("tvlink_auth_submit_button"),
                    ) {
                        Text(if (creating) "Create account" else "Sign in")
                    }
                    TextButton(
                        onClick = { creating = !creating },
                        modifier = Modifier.testTag("tvlink_auth_toggle_button"),
                    ) {
                        Text(if (creating) "Already have an account?" else "Create account")
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceModeAndServerCard(
    role: TvLinkDeviceRole,
    serverState: UpnpServerState,
    onRoleChange: (TvLinkDeviceRole) -> Unit,
    onOpenTvHome: () -> Unit,
    onToggleServer: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Device Role", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilterChip(
                    selected = role == TvLinkDeviceRole.PHONE,
                    onClick = { onRoleChange(TvLinkDeviceRole.PHONE) },
                    label = { Text("Phone") },
                    leadingIcon = { Icon(Icons.Filled.Smartphone, contentDescription = null) },
                    modifier = Modifier.testTag("tvlink_role_phone_chip"),
                )
                FilterChip(
                    selected = role == TvLinkDeviceRole.TV,
                    onClick = { onRoleChange(TvLinkDeviceRole.TV) },
                    label = { Text("TV") },
                    leadingIcon = { Icon(Icons.Filled.Tv, contentDescription = null) },
                    modifier = Modifier.testTag("tvlink_role_tv_chip"),
                )
            }
            OutlinedButton(
                onClick = onOpenTvHome,
                modifier = Modifier.testTag("tvlink_open_tv_home_button"),
            ) {
                Icon(Icons.Filled.Tv, contentDescription = null)
                Text("Open TV Remote Home (Lite)", modifier = Modifier.padding(start = 8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("UPnP / DLNA Local Server", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (serverState.isRunning) {
                            "Online at ${serverState.host ?: "Wi-Fi"}:${serverState.port} • ${serverState.localFileCount} files"
                        } else {
                            serverState.lastError ?: "Stopped"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = serverState.isRunning,
                    onCheckedChange = onToggleServer,
                    modifier = Modifier.testTag("tvlink_server_switch"),
                )
            }
        }
    }
}

@Composable
private fun TvShowQrCard(
    info: TvPairingInfo,
    onRegenerate: () -> Unit,
) {
    val qrBitmap = remember(info.deepLinkUri) {
        TvLinkQrHelper.generateQrBitmap(info.deepLinkUri, sizePx = 512)
    }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Scan with Yokai on Phone", style = MaterialTheme.typography.titleMedium)
            qrBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "TV pairing QR code",
                    modifier = Modifier.size(220.dp),
                )
            }
            Text(
                text = "Code: ${info.pairingCode.chunked(3).joinToString(" ")}",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "TV Address: ${info.host}:${info.port}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onRegenerate,
                modifier = Modifier.testTag("tvlink_new_code_button"),
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Text("New code", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun PhoneLinkToTvCard(
    discovered: List<DiscoveredTvDevice>,
    onScanQr: () -> Unit,
    onDiscoverWifi: () -> Unit,
    onPairManual: (String, String) -> Unit,
    onSelectDiscovered: (DiscoveredTvDevice, String) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Link to TV", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onScanQr,
                    modifier = Modifier.testTag("tvlink_scan_qr_button"),
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                    Text("Scan QR", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(
                    onClick = onDiscoverWifi,
                    modifier = Modifier.testTag("tvlink_discover_wifi_button"),
                ) {
                    Icon(Icons.Filled.Wifi, contentDescription = null)
                    Text("Find on Wi-Fi", modifier = Modifier.padding(start = 8.dp))
                }
            }
            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("TV Wi-Fi IP (e.g. 192.168.1.42)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tvlink_host_input"),
            )
            OutlinedTextField(
                value = code,
                onValueChange = { input -> code = input.filter { it.isDigit() }.take(6) },
                label = { Text("6-digit TV code") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tvlink_code_input"),
            )
            Button(
                onClick = { onPairManual(host, code) },
                modifier = Modifier.testTag("tvlink_pair_button"),
            ) {
                Icon(Icons.Filled.Link, contentDescription = null)
                Text("Link & Sync", modifier = Modifier.padding(start = 8.dp))
            }
            if (discovered.isNotEmpty()) {
                Text("Found on Wi-Fi:", style = MaterialTheme.typography.labelLarge)
                discovered.forEach { peer ->
                    OutlinedButton(
                        onClick = {
                            host = peer.host
                            if (code.length == 6) onSelectDiscovered(peer, code)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Tv, contentDescription = null)
                        Text("${peer.deviceName} (${peer.host})", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteLocalStorageHeader(count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.FolderShared, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            text = "Phone Local Storage ($count)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
