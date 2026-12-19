package app.yokai.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.yokai.tv.data.DeviceRole
import app.yokai.tv.data.LowRamConfig
import app.yokai.tv.util.QrHelper

/**
 * Flat, high-contrast D-pad Android TV Home tuned for 1 GB RAM older TVs.
 */
@Composable
fun TvHomeScreen(
    viewModel: YokaiViewModel,
    onPlay: (id: String, title: String, url: String, mime: String, host: String) -> Unit,
) {
    val context = LocalContext.current
    val isLowRam = remember { LowRamConfig.isLowRam(context) }
    val account by viewModel.accountFlow.collectAsStateWithLifecycle()
    val code by viewModel.pairingCodeFlow.collectAsStateWithLifecycle()
    val serverState by viewModel.serverStateFlow.collectAsStateWithLifecycle()
    val linked by viewModel.linkedDevicesFlow.collectAsStateWithLifecycle()
    val remoteItems by viewModel.remoteItemsFlow.collectAsStateWithLifecycle()
    val localItems by viewModel.localItemsFlow.collectAsStateWithLifecycle()
    val library by viewModel.libraryFlow.collectAsStateWithLifecycle()
    val crepo by viewModel.crepoStatusFlow.collectAsStateWithLifecycle()
    val seekStep by viewModel.seekStepFlow.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusyFlow.collectAsStateWithLifecycle()
    val message by viewModel.messageFlow.collectAsStateWithLifecycle()

    val pairing = remember(code, serverState.host, serverState.port) { viewModel.currentPairingInfo() }
    val qr = remember(pairing.deepLinkUri) { QrHelper.generate(pairing.deepLinkUri, 360) }
    val favorites = remember(library) { library.filter { it.isFavorite || it.isBookmarked } }
    val startFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { startFocus.requestFocus() } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Tv, contentDescription = "Yokai TV", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Yokai TV", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Text(
                            text = "${account?.displayName ?: "Not linked"} • ${if (serverState.isRunning) serverState.host ?: "Wi-Fi Ready" else "Starting..."}${if (isLowRam) " • 1GB Lite" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isBusy) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    TvChip("Seek: ${seekStep}s", Icons.Filled.PlayArrow, {
                        val next = when (seekStep) { 10 -> 15; 15 -> 30; else -> 10 }
                        viewModel.setSeekStep(next)
                    }, "tv_seek_step_chip")
                    if (linked.isNotEmpty()) {
                        TvChip("Sync", Icons.Filled.Sync, { viewModel.syncDevice(linked.first()) }, "tv_sync_chip")
                    }
                    TvChip("Phone UI", Icons.Filled.Smartphone, { viewModel.setRole(DeviceRole.PHONE) }, "tv_switch_phone_chip")
                }
            }
        }

        message?.let { msg ->
            item {
                Surface(color = Color(0xFF163834), shape = RoundedCornerShape(10.dp)) {
                    Text(msg, color = Color(0xFFB2DFDB), modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (qr != null) {
                        Surface(color = Color.White, shape = RoundedCornerShape(10.dp)) {
                            Image(bitmap = qr.asImageBitmap(), contentDescription = "TV pairing QR code", modifier = Modifier.size(144.dp).padding(6.dp))
                        }
                    } else {
                        Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(120.dp), tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Link from Smartphone", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Open Yokai on your phone → TV Link → Scan QR code or enter the 6-digit code.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(pairing.pairingCode.chunked(3).joinToString("  "), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("TV IP: ${pairing.host}:${pairing.port}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TvChip("New Code", Icons.Filled.Refresh, viewModel::regenerateCode, "tv_new_code_chip", focusRequester = if (remoteItems.isEmpty()) startFocus else null)
                    }
                }
            }
        }

        item {
            Text("Stream from Phone (${remoteItems.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (remoteItems.isEmpty()) {
            item {
                Text(
                    "Link your phone on the same Wi-Fi to stream its videos smoothly via UPnP/DLNA with 10s / 15s / 30s remote seek.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(remoteItems, key = { it.id }) { item ->
                        TvCardTile(
                            title = item.title,
                            subtitle = "${item.hostDeviceName} • ${formatSize(item.sizeBytes)}",
                            icon = Icons.Filled.PlayArrow,
                            accent = Color(0xFF00897B),
                            onClick = { onPlay(item.id, item.title, item.streamUrl, item.mimeType, item.hostDeviceName) },
                            tag = "tv_remote_${item.id}",
                            focusRequester = if (item == remoteItems.first()) startFocus else null,
                        )
                    }
                }
            }
        }

        if (localItems.isNotEmpty()) {
            item { Text("On This TV (${localItems.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(localItems, key = { "loc_${it.id}" }) { item ->
                        TvCardTile(
                            title = item.title,
                            subtitle = "${item.mediaKind.uppercase()} • ${formatSize(item.sizeBytes)}",
                            icon = Icons.Filled.PlayArrow,
                            accent = Color(0xFF00695C),
                            onClick = { onPlay(item.id, item.title, item.uriString, item.mimeType, "This TV") },
                            tag = "tv_local_${item.id}",
                        )
                    }
                }
            }
        }

        if (favorites.isNotEmpty()) {
            item { Text("Favorites & Bookmarks (${favorites.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(favorites, key = { "fav_${it.id}" }) { entry ->
                        TvCardTile(
                            title = entry.title,
                            subtitle = if (entry.isFavorite) "Favorite" else "Bookmarked",
                            icon = if (entry.isFavorite) Icons.Filled.Favorite else Icons.Filled.Bookmark,
                            accent = Color(0xFFAD1457),
                            onClick = {
                                if (entry.streamUrl.isNotBlank()) onPlay(entry.id, entry.title, entry.streamUrl, entry.mimeType, entry.hostName)
                            },
                            tag = "tv_fav_${entry.id}",
                        )
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("crepo Extensions (${crepo.plugins.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TvChip("Refresh crepo", Icons.Filled.Refresh, { viewModel.fetchCrepo() }, "tv_crepo_refresh_chip")
            }
        }
        if (crepo.plugins.isEmpty()) {
            item {
                Text(
                    text = if (crepo.isLoading) "Loading github.com/saimon-9898/crepo..." else (crepo.error ?: "No plugins found in crepo yet."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(crepo.plugins, key = { "${it.name}_${it.version}" }) { plugin ->
                        TvCardTile(
                            title = plugin.name,
                            subtitle = "${plugin.language.uppercase()} • v${plugin.version}",
                            icon = Icons.Filled.Extension,
                            accent = Color(0xFF6A1B9A),
                            onClick = {
                                if (plugin.url.endsWith(".mp4") || plugin.url.endsWith(".m3u8")) {
                                    onPlay(plugin.internalName.ifBlank { plugin.name }, plugin.name, plugin.url, "video/mp4", plugin.repoName)
                                }
                            },
                            tag = "tv_crepo_${plugin.name}",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tag: String,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val mod = Modifier
        .testTag(tag)
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .onFocusChanged { focused = it.isFocused }
        .focusable()
    Surface(
        onClick = onClick,
        color = if (focused) Color.White else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        modifier = mod,
    ) {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TvCardTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    tag: String,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val mod = Modifier
        .width(220.dp)
        .height(116.dp)
        .testTag(tag)
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .onFocusChanged { focused = it.isFocused }
        .focusable()
    Surface(
        onClick = onClick,
        color = if (focused) Color(0xFF23393E) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = mod,
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Surface(color = if (focused) Color.White else accent, shape = RoundedCornerShape(8.dp), modifier = Modifier.size(34.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(20.dp))
                }
            }
            Column {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "Stream"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
