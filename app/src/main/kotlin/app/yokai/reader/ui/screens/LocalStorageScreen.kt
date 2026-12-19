package app.yokai.reader.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.yokai.reader.data.db.MediaItemEntity
import app.yokai.reader.data.model.DeviceRole
import app.yokai.reader.ui.YokaiUiState
import app.yokai.reader.ui.components.EmptyStateCard
import app.yokai.reader.ui.components.StatusPill
import app.yokai.reader.ui.components.formatBytes
import app.yokai.reader.ui.components.formatLabel
import app.yokai.reader.ui.components.resolveCoverDrawable
import app.yokai.reader.ui.theme.AstralCyan
import app.yokai.reader.ui.theme.JadeSuccess
import app.yokai.reader.ui.theme.LanternGold

@Composable
fun LocalStorageScreen(
    state: YokaiUiState,
    onImportFile: (Uri) -> Unit,
    onOpenReader: (MediaItemEntity) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit
) {
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportFile(uri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.deviceRole == DeviceRole.TV) "Phone Local Storage" else "Local Storage",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = if (state.deviceRole == DeviceRole.TV) {
                            "Downloads streamed directly from your linked mobile over Wi-Fi"
                        } else {
                            "Downloads shared automatically over UPnP/DLNA"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.deviceRole == DeviceRole.PHONE) {
                    Button(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("import_local_file_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import")
                    }
                }
            }
        }

        // UPnP / DLNA Live Server Banner
        item {
            val srv = state.serverStatus
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (srv.isRunning) AstralCyan.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                ),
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
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AstralCyan.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Router, null, tint = AstralCyan)
                            }
                            Column {
                                Text("UPnP / DLNA Media Server", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (srv.isRunning) "HTTP 206 Range Streaming · Max Wi-Fi Speed" else "Stopped",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        StatusPill(
                            label = if (srv.isRunning) "LIVE" else "OFF",
                            color = if (srv.isRunning) JadeSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (srv.isRunning) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "DLNA Descriptor: ${srv.descXmlUrl}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AstralCyan
                                )
                                Text(
                                    text = "SSDP Multicast: ${if (srv.ssdpActive) "Broadcasting (239.255.255.250:1900)" else "HTTP Direct Ready"}  ·  Served: ${formatBytes(srv.bytesServed)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (srv.isRunning) {
                            OutlinedButton(
                                onClick = onStopServer,
                                modifier = Modifier.testTag("local_stop_server_button")
                            ) {
                                Text("Stop Server")
                            }
                        } else {
                            Button(
                                onClick = onStartServer,
                                modifier = Modifier.testTag("local_start_server_button")
                            ) {
                                Text("Start UPnP Server")
                            }
                        }
                    }
                }
            }
        }

        if (state.localStorage.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.FolderZip,
                    title = if (state.deviceRole == DeviceRole.TV) "No phone downloads linked yet" else "Local storage is empty",
                    message = if (state.deviceRole == DeviceRole.TV) {
                        "Scan this TV's QR code from your smartphone in TV Link to mirror every downloaded item and stream over Wi-Fi."
                    } else {
                        "Download chapters or import local video/EPUB/CBZ files to stream them to your TV at full Wi-Fi speed."
                    }
                )
            }
        } else {
            items(state.localStorage, key = { "loc_${it.id}" }) { item ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (item.isRemoteFromPhone) AstralCyan.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("local_item_${item.id}")
                        .clickable { onOpenReader(item) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(resolveCoverDrawable(item.coverResName)),
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 62.dp, height = 82.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(formatLabel(item.format), LanternGold)
                                if (item.isRemoteFromPhone) {
                                    StatusPill(
                                        label = "From ${item.remoteHostName ?: "Phone"}",
                                        color = AstralCyan,
                                        icon = Icons.Rounded.Wifi
                                    )
                                } else {
                                    StatusPill(
                                        label = formatBytes(item.localFileSizeBytes),
                                        color = JadeSuccess,
                                        icon = Icons.Rounded.DownloadDone
                                    )
                                }
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (item.isRemoteFromPhone && item.remoteStreamUrl != null) {
                                    item.remoteStreamUrl
                                } else {
                                    item.latestUpdateTitle
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            onClick = { onOpenReader(item) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Play or Read",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
