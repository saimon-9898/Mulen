package app.yokai.reader.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.yokai.reader.data.db.MediaItemEntity
import app.yokai.reader.data.model.MediaFormat
import app.yokai.reader.ui.components.StatusPill
import app.yokai.reader.ui.components.formatBytes
import app.yokai.reader.ui.components.formatLabel
import app.yokai.reader.ui.components.resolveCoverDrawable
import app.yokai.reader.ui.theme.AstralCyan
import app.yokai.reader.ui.theme.EditorialFontFamily
import app.yokai.reader.ui.theme.InkVoid
import app.yokai.reader.ui.theme.JadeSuccess
import app.yokai.reader.ui.theme.LanternGold
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaDetailSheet(
    item: MediaItemEntity,
    progressPercent: Int?,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit,
    onOpenReader: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Image(
                    painter = painterResource(resolveCoverDrawable(item.coverResName)),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 104.dp, height = 148.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(formatLabel(item.format), LanternGold)
                    Text(item.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "by ${item.author}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Star, null, tint = LanternGold, modifier = Modifier.size(16.dp))
                        Text("${item.rating} · ${item.totalUnits} ${item.unitLabel}s", style = MaterialTheme.typography.labelMedium)
                    }
                    if (item.isRemoteFromPhone) {
                        StatusPill("Stream via Wi-Fi", AstralCyan, Icons.Rounded.Wifi)
                    } else if (item.isDownloaded) {
                        StatusPill("Downloaded (${formatBytes(item.localFileSizeBytes)})", JadeSuccess, Icons.Rounded.DownloadDone)
                    }
                }
            }

            Text(
                item.synopsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (progressPercent != null) {
                Text(
                    "Current progress: $progressPercent%",
                    style = MaterialTheme.typography.labelMedium,
                    color = AstralCyan
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenReader,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("detail_open_reader_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            item.isRemoteFromPhone -> "Stream on TV"
                            item.format == MediaFormat.ANIME.name -> "Watch"
                            else -> "Read Now"
                        }
                    )
                }
                Surface(
                    onClick = onToggleFavorite,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.testTag("detail_favorite_button")
                ) {
                    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favorite",
                            tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (!item.isRemoteFromPhone) {
                    Surface(
                        onClick = onToggleDownload,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.testTag("detail_download_button")
                    ) {
                        Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (item.isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                contentDescription = "Toggle download",
                                tint = if (item.isDownloaded) JadeSuccess else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReaderAndPlayerOverlay(
    item: MediaItemEntity,
    remotePreviewText: String?,
    isLoadingPreview: Boolean,
    initialProgress: Int,
    onClose: () -> Unit,
    onSaveProgress: (Int) -> Unit,
    onAddBookmark: (page: Int, note: String) -> Unit
) {
    BackHandler(onBack = onClose)
    var sliderProgress by remember(item.id) { mutableFloatStateOf(initialProgress.toFloat()) }
    var bookmarkNote by remember { mutableStateOf("") }
    val isVideo = item.mimeType.startsWith("video/")
    val streamTarget: Uri? = remember(item) {
        when {
            item.isRemoteFromPhone && !item.remoteStreamUrl.isNullOrBlank() -> Uri.parse(item.remoteStreamUrl)
            !item.localFilePath.isNullOrBlank() && File(item.localFilePath).exists() -> Uri.fromFile(File(item.localFilePath))
            else -> null
        }
    }
    val localTextContent = remember(item.localFilePath) {
        item.localFilePath?.let { path ->
            val f = File(path)
            if (f.exists() && !isVideo) runCatching { f.readText() }.getOrNull() else null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(InkVoid)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("reader_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        text = if (item.isRemoteFromPhone) {
                            "Streaming from ${item.remoteHostName ?: "Phone"} via UPnP Wi-Fi"
                        } else {
                            item.latestUpdateTitle
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.isRemoteFromPhone) AstralCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isVideo && streamTarget != null) {
                    ExoVideoStreamPlayer(
                        mediaUri = streamTarget,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(MaterialTheme.shapes.large)
                    )
                } else {
                    Image(
                        painter = painterResource(resolveCoverDrawable(item.coverResName)),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(MaterialTheme.shapes.large)
                    )
                }

                if (isLoadingPreview) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Fetching stream over local Wi-Fi UPnP/DLNA...", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    val bodyText = remotePreviewText ?: localTextContent ?: buildString {
                        append(item.synopsis)
                        append("\n\n")
                        append("${item.latestUpdateTitle}\n\n")
                        append("Reading mode active. Slide the progress bar below to sync your position across Phone and TV.")
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = bodyText,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = if (item.format == MediaFormat.LIGHT_NOVEL.name) EditorialFontFamily else MaterialTheme.typography.bodyLarge.fontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }

                // Progress Sync
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Reading Progress: ${sliderProgress.toInt()}%",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Slider(
                            value = sliderProgress,
                            onValueChange = { sliderProgress = it },
                            valueRange = 0f..100f
                        )
                        OutlinedButton(
                            onClick = { onSaveProgress(sliderProgress.toInt()) },
                            modifier = Modifier.testTag("reader_save_progress_button")
                        ) {
                            Text("Save & Sync Progress")
                        }
                    }
                }

                // Quick Bookmark
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Add Synced Bookmark", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = bookmarkNote,
                            onValueChange = { bookmarkNote = it },
                            label = { Text("Note (optional)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reader_bookmark_note_input")
                        )
                        Button(
                            onClick = {
                                val page = ((sliderProgress / 100f) * 24).toInt().coerceAtLeast(1)
                                onAddBookmark(page, bookmarkNote)
                                bookmarkNote = ""
                            },
                            modifier = Modifier.testTag("reader_add_bookmark_button")
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Bookmark")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExoVideoStreamPlayer(
    mediaUri: Uri,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = {
            PlayerView(it).apply {
                this.player = player
                useController = true
            }
        },
        modifier = modifier
    )
}
