package org.skepsun.kototoro.tvlink

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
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
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint

/**
 * Dedicated ultra-lightweight Android TV Home screen designed for 1 GB RAM older TVs
 * with D-pad remote controls. Auto-starts the pairing/UPnP listener so linking from a
 * smartphone takes one QR scan or 6-digit code with zero digging through menus.
 */
@AndroidEntryPoint
class TvLinkHomeActivity : ComponentActivity() {

    private val viewModel: TvLinkViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.setRole(TvLinkDeviceRole.TV)
        TvLinkUpnpService.start(this)
        viewModel.bootstrapBuiltInCrepo()

        setContent {
            MaterialTheme {
                TvHomeScreen(
                    viewModel = viewModel,
                    isLowRam = remember { TvLowRamConfig.isLowRam(this) },
                    onPlayVideo = { item ->
                        startActivity(TvVideoPlayerActivity.createIntent(this, item))
                    },
                    onOpenGeneric = { item ->
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(item.streamUrl), item.mimeType)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { startActivity(intent) }
                    },
                    onOpenFullSettings = {
                        startActivity(Intent(this, TvLinkActivity::class.java))
                    },
                )
            }
        }
    }
}

@Composable
private fun TvHomeScreen(
    viewModel: TvLinkViewModel,
    isLowRam: Boolean,
    onPlayVideo: (RemoteLocalItem) -> Unit,
    onOpenGeneric: (RemoteLocalItem) -> Unit,
    onOpenFullSettings: () -> Unit,
) {
    val account by viewModel.accountFlow.collectAsStateWithLifecycle()
    val pairingCode by viewModel.pairingCodeFlow.collectAsStateWithLifecycle()
    val serverState by viewModel.serverStateFlow.collectAsStateWithLifecycle()
    val linkedDevices by viewModel.linkedDevicesFlow.collectAsStateWithLifecycle()
    val remoteItems by viewModel.remoteLocalItemsFlow.collectAsStateWithLifecycle()
    val crepoExtensions by viewModel.crepoExtensionsFlow.collectAsStateWithLifecycle()
    val crepoReady by viewModel.crepoReadyFlow.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusyFlow.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessageFlow.collectAsStateWithLifecycle()

    val videos = remember(remoteItems) { remoteItems.filter { it.mediaKind == "video" } }
    val others = remember(remoteItems) { remoteItems.filterNot { it.mediaKind == "video" } }
    val pairingInfo = remember(pairingCode, serverState.host, serverState.port) {
        viewModel.currentPairingInfo()
    }
    val qrBitmap = remember(pairingInfo.deepLinkUri) {
        TvLinkQrHelper.generateQrBitmap(pairingInfo.deepLinkUri, sizePx = 384)
    }

    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { primaryFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1114)),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Tv,
                            contentDescription = "Yokai TV",
                            tint = Color(0xFF80CBC4),
                            modifier = Modifier.size(34.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Yokai TV",
                                color = Color.White,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = buildString {
                                    append(account?.displayName ?: "Not linked yet")
                                    append(" • ")
                                    append(
                                        if (serverState.isRunning) {
                                            "Wi-Fi Ready (${serverState.host ?: "LAN"})"
                                        } else {
                                            "Starting server..."
                                        },
                                    )
                                    if (isLowRam) append(" • Lite Mode")
                                },
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                color = Color(0xFF80CBC4),
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                        if (linkedDevices.isNotEmpty()) {
                            TvHomeActionChip(
                                label = "Sync Now",
                                icon = Icons.Filled.Sync,
                                onClick = { viewModel.syncDevice(linkedDevices.first()) },
                                testTag = "tv_home_sync_button",
                            )
                        }
                        TvHomeActionChip(
                            label = "Account / Setup",
                            icon = Icons.Filled.Settings,
                            onClick = onOpenFullSettings,
                            testTag = "tv_home_settings_button",
                            focusRequester = if (videos.isEmpty()) primaryFocus else null,
                        )
                    }
                }
            }

            statusMessage?.let { msg ->
                item {
                    Surface(
                        color = Color(0xFF173230),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF80CBC4).copy(alpha = 0.45f)),
                    ) {
                        Text(
                            text = msg,
                            color = Color(0xFFB2DFDB),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // Easy QR / Code pairing panel when not yet linked (always accessible below too)
            if (linkedDevices.isEmpty() || account == null) {
                item {
                    Surface(
                        color = Color(0xFF151C21),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (qrBitmap != null) {
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "Scan with Yokai on phone to link TV",
                                        modifier = Modifier
                                            .size(168.dp)
                                            .padding(8.dp),
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.QrCode2,
                                    contentDescription = "Pairing QR",
                                    tint = Color.White,
                                    modifier = Modifier.size(120.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Link from Smartphone",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Open Yokai on your phone → Account & TV Link → Scan QR code (or type the 6-digit code below on the same Wi-Fi).",
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = pairingInfo.pairingCode.chunked(3).joinToString("  "),
                                    color = Color(0xFF80CBC4),
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "TV Wi-Fi IP: ${pairingInfo.host}:${pairingInfo.port}",
                                    color = Color.White.copy(alpha = 0.6f),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Spacer(Modifier.height(4.dp))
                                TvHomeActionChip(
                                    label = "New Code",
                                    icon = Icons.Filled.Refresh,
                                    onClick = viewModel::regenerateCode,
                                    testTag = "tv_home_new_code_button",
                                )
                            }
                        }
                    }
                }
            }

            // Streamable Videos from Phone
            item {
                Text(
                    text = "Videos from Phone (${videos.size})",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (videos.isEmpty()) {
                item {
                    Text(
                        text = "No videos synced yet. Link your phone on the same Wi-Fi to stream downloaded videos smoothly with 10s / 15s / 30s remote seek.",
                        color = Color.White.copy(alpha = 0.62f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(videos, key = { "${it.hostAddress}:${it.id}" }) { item ->
                            val isFirst = item == videos.first()
                            TvMediaTile(
                                title = item.title,
                                subtitle = "${item.hostDeviceName} • ${formatTvBytes(item.sizeBytes)}",
                                icon = Icons.Filled.PlayArrow,
                                accent = Color(0xFF00897B),
                                onClick = { onPlayVideo(item) },
                                testTag = "tv_video_tile_${item.id}",
                                focusRequester = if (isFirst) primaryFocus else null,
                            )
                        }
                    }
                }
            }

            // Other Phone Downloads (Manga / Novels / Audio)
            if (others.isNotEmpty()) {
                item {
                    Text(
                        text = "Other Phone Downloads (${others.size})",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(others, key = { "other_${it.hostAddress}:${it.id}" }) { item ->
                            TvMediaTile(
                                title = item.title,
                                subtitle = "${item.mediaKind.uppercase()} • ${formatTvBytes(item.sizeBytes)}",
                                icon = Icons.Filled.FolderShared,
                                accent = Color(0xFF3949AB),
                                onClick = { onOpenGeneric(item) },
                                testTag = "tv_other_tile_${item.id}",
                            )
                        }
                    }
                }
            }

            // Built-in Extensions (saimon-9898/crepo)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Built-in Extensions — crepo (${crepoExtensions.size})",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvHomeActionChip(
                            label = "Refresh",
                            icon = Icons.Filled.Refresh,
                            onClick = viewModel::refreshCrepoExtensions,
                            testTag = "tv_crepo_refresh_button",
                        )
                        if (crepoExtensions.isNotEmpty()) {
                            TvHomeActionChip(
                                label = "Install All",
                                icon = Icons.Filled.Extension,
                                onClick = viewModel::installAllCrepoExtensions,
                                testTag = "tv_crepo_install_all_button",
                            )
                        }
                    }
                }
            }
            if (crepoExtensions.isEmpty()) {
                item {
                    Text(
                        text = if (crepoReady) {
                            "crepo is registered and ready. Any .cs3 plugins bundled in the TV APK are auto-loaded on startup."
                        } else {
                            "Press Refresh to load extensions from github.com/saimon-9898/crepo (or pre-bundle them in the TV build)."
                        },
                        color = Color.White.copy(alpha = 0.62f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(crepoExtensions, key = { "crepo_${it.pkgName}" }) { ext ->
                            TvMediaTile(
                                title = ext.name,
                                subtitle = "v${ext.versionName} • ${ext.lang.uppercase()}",
                                icon = Icons.Filled.Extension,
                                accent = Color(0xFF6A1B9A),
                                onClick = { viewModel.installCrepoExtension(ext) },
                                testTag = "tv_crepo_tile_${ext.pkgName}",
                            )
                        }
                    }
                }
            }

            // Account & Linked Device Summary Footer
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (linkedDevices.isNotEmpty()) {
                            "Linked with ${linkedDevices.joinToString { it.deviceName }} • Remote tips: Left/Right skips 10/15/30s, OK pauses, Back hides overlay."
                        } else {
                            "Optimized for low-RAM TVs: flat UI, small buffers, automatic resume."
                        },
                        color = Color.White.copy(alpha = 0.58f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHomeActionChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val mod = Modifier
        .testTag(testTag)
        .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
        .onFocusChanged { focused = it.isFocused }
        .focusable()

    Surface(
        onClick = onClick,
        color = if (focused) Color.White else Color(0xFF1F2A30),
        shape = RoundedCornerShape(10.dp),
        border = if (focused) BorderStroke(3.dp, Color(0xFF80CBC4)) else BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        modifier = mod,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (focused) Color.Black else Color.White,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = if (focused) Color.Black else Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun TvMediaTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val mod = Modifier
        .width(240.dp)
        .height(126.dp)
        .testTag(testTag)
        .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
        .onFocusChanged { focused = it.isFocused }
        .focusable()

    Surface(
        onClick = onClick,
        color = if (focused) Color(0xFF233238) else Color(0xFF151C21),
        shape = RoundedCornerShape(14.dp),
        border = if (focused) BorderStroke(3.dp, Color(0xFF80CBC4)) else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = mod,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                color = if (focused) Color.White else accent,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (focused) Color.Black else Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatTvBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
