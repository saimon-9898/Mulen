package app.yokai.reader.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.yokai.reader.data.db.LinkedDeviceEntity
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.ui.YokaiUiState
import app.yokai.reader.ui.components.StatusPill
import app.yokai.reader.ui.components.formatBytes
import app.yokai.reader.ui.theme.AstralCyan
import app.yokai.reader.ui.theme.JadeSuccess
import app.yokai.reader.ui.theme.LanternGold
import app.yokai.reader.util.QrCodeGenerator

@Composable
fun TvLinkScreen(
    state: YokaiUiState,
    onSwitchRole: (DeviceRole) -> Unit,
    onRegenerateCode: () -> Unit,
    onLinkTv: (hostIp: String, port: Int, code: String) -> Unit,
    onQrScanned: (String) -> Unit,
    onDiscoverWifi: () -> Unit,
    onSyncDevice: (LinkedDeviceEntity) -> Unit,
    onUnlinkDevice: (String) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit
) {
    var showScanner by remember { mutableStateOf(false) }
    var hostIpInput by rememberSaveable { mutableStateOf(state.serverStatus.hostIp) }
    var portInput by rememberSaveable { mutableStateOf(state.serverStatus.port.toString()) }
    var codeInput by rememberSaveable { mutableStateOf("") }

    if (showScanner) {
        QrScannerDialog(
            onDismiss = { showScanner = false },
            onQrScanned = { raw ->
                showScanner = false
                onQrScanned(raw)
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Connect / Link to TV", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "YouTube-style QR & code linking over Wi-Fi. Mirrors your full account, history, favorites, bookmarks & UPnP local storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Role Switcher: Phone Mode vs TV Mode
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                DeviceRole.entries.forEachIndexed { index, role ->
                    SegmentedButton(
                        selected = state.deviceRole == role,
                        onClick = { onSwitchRole(role) },
                        shape = SegmentedButtonDefaults.itemShape(index, DeviceRole.entries.size),
                        icon = {
                            Icon(
                                imageVector = if (role == DeviceRole.PHONE) Icons.Rounded.PhoneAndroid else Icons.Rounded.Tv,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.testTag("role_switch_${role.name.lowercase()}")
                    ) {
                        Text("${role.label} Mode")
                    }
                }
            }
        }

        if (state.deviceRole == DeviceRole.TV) {
            // TV MODE: Display large QR Code + 6-digit Pairing Code
            item {
                val pairingInfo = state.myTvPairingInfo
                val qrBitmap = remember(pairingInfo.qrUri) {
                    QrCodeGenerator.generate(pairingInfo.qrUri, 560)
                }

                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, AstralCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Tv, null, tint = AstralCyan)
                            Text("Link this TV with your Phone", style = MaterialTheme.typography.titleLarge)
                        }

                        if (qrBitmap != null) {
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(22.dp),
                                tonalElevation = 6.dp
                            ) {
                                Image(
                                    bitmap = qrBitmap,
                                    contentDescription = "TV Pairing QR Code",
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier
                                        .padding(14.dp)
                                        .size(216.dp)
                                        .testTag("tv_pairing_qr_image")
                                )
                            }
                        }

                        Text(
                            text = "Or enter this TV code on your phone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, LanternGold.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = pairingInfo.formattedCode,
                                style = MaterialTheme.typography.displaySmall.copy(
                                    letterSpacing = 6.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = LanternGold,
                                modifier = Modifier
                                    .padding(horizontal = 26.dp, vertical = 12.dp)
                                    .testTag("tv_pairing_code_text")
                            )
                        }

                        Text(
                            text = "Wi-Fi Endpoint: ${pairingInfo.hostIp}:${pairingInfo.port}  ·  ${if (state.serverStatus.isRunning) "Ready to Pair" else "Server Off"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.serverStatus.isRunning) JadeSuccess else MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onRegenerateCode,
                                modifier = Modifier.testTag("regenerate_code_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("New Code")
                            }
                            if (!state.serverStatus.isRunning) {
                                Button(onClick = onStartServer) {
                                    Text("Start Listener")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // PHONE MODE: Scan QR Code + Enter Code + Discover TVs on Wi-Fi
            item {
                Button(
                    onClick = { showScanner = true },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("scan_tv_qr_button")
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Scan TV QR Code (Fastest)", style = MaterialTheme.typography.titleMedium)
                }
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Enter 6-Digit TV Code", style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = hostIpInput,
                                onValueChange = { hostIpInput = it },
                                label = { Text("TV Wi-Fi IP") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("tv_ip_input")
                            )
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Port") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(0.7f)
                                    .testTag("tv_port_input")
                            )
                        }
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it.filter(Char::isDigit).take(6) },
                            label = { Text("6-digit TV code (e.g. 482915)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tv_code_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    onLinkTv(hostIpInput, portInput.toIntOrNull() ?: 8899, codeInput)
                                },
                                enabled = !state.transient.isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("link_tv_submit_button")
                            ) {
                                if (state.transient.isBusy) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                } else {
                                    Icon(Icons.Rounded.CastConnected, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Link TV")
                                }
                            }
                            OutlinedButton(
                                onClick = onDiscoverWifi,
                                enabled = !state.transient.isScanningLan,
                                modifier = Modifier
                                    .height(50.dp)
                                    .testTag("discover_wifi_tv_button")
                            ) {
                                if (state.transient.isScanningLan) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.WifiFind, null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Wi-Fi")
                            }
                        }
                    }
                }
            }

            if (state.transient.discoveredTvs.isNotEmpty()) {
                item {
                    Text("Discovered on Same Wi-Fi", style = MaterialTheme.typography.titleMedium)
                }
                items(state.transient.discoveredTvs, key = { it.deviceId }) { tv ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, AstralCyan.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Tv, null, tint = AstralCyan)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tv.deviceName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${tv.hostIp}:${tv.port} · ${tv.role}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = {
                                    hostIpInput = tv.hostIp
                                    portInput = tv.port.toString()
                                    if (tv.pairingCode.length == 6) {
                                        codeInput = tv.pairingCode
                                        onLinkTv(tv.hostIp, tv.port, tv.pairingCode)
                                    }
                                }
                            ) {
                                Text(if (tv.pairingCode.length == 6) "Pair" else "Select")
                            }
                        }
                    }
                }
            }
        }

        // UPnP / DLNA Media Server Card (shared across both modes)
        item {
            val srv = state.serverStatus
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(AstralCyan.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Router, null, tint = AstralCyan)
                            }
                            Column {
                                Text("Local UPnP/DLNA Server", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${srv.sharedItemCount} local file(s) ready · ${formatBytes(srv.bytesServed)} served",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        StatusPill(
                            label = if (srv.isRunning) "ON" else "OFF",
                            color = if (srv.isRunning) JadeSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "HTTP Stream: ${srv.baseUrl}/api/stream/{id}\nUPnP XML: ${srv.descXmlUrl}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AstralCyan
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (srv.isRunning) {
                            OutlinedButton(
                                onClick = onStopServer,
                                modifier = Modifier.testTag("tvlink_stop_server_button")
                            ) { Text("Stop") }
                        } else {
                            Button(
                                onClick = onStartServer,
                                modifier = Modifier.testTag("tvlink_start_server_button")
                            ) { Text("Start Server") }
                        }
                    }
                }
            }
        }

        // Linked Devices
        item {
            Text(
                text = "Linked Devices (${state.linkedDevices.size})",
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (state.linkedDevices.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (state.deviceRole == DeviceRole.TV) {
                            "Waiting for a phone to scan the QR code or enter ${state.myTvPairingInfo.formattedCode}..."
                        } else {
                            "No TV linked yet. Tap Scan TV QR Code or enter the 6-digit code shown on your TV."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(state.linkedDevices, key = { it.deviceId }) { dev ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, JadeSuccess.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            if (dev.role == DeviceRole.TV.name) Icons.Rounded.Tv else Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = JadeSuccess
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.deviceName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${dev.hostIp}:${dev.port} · ${dev.accountEmail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onSyncDevice(dev) },
                            modifier = Modifier.testTag("sync_device_${dev.deviceId}")
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = "Sync now", tint = AstralCyan)
                        }
                        IconButton(
                            onClick = { onUnlinkDevice(dev.deviceId) },
                            modifier = Modifier.testTag("unlink_device_${dev.deviceId}")
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = "Unlink device")
                        }
                    }
                }
            }
        }
    }
}
