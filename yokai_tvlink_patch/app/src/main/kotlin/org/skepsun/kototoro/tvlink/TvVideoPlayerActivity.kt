package org.skepsun.kototoro.tvlink

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import javax.inject.Inject

/**
 * Lightweight, D-pad/remote-friendly Android TV Video Player tuned for 1 GB RAM devices.
 * Supports dedicated 10s / 15s / 30s backward & forward seek buttons, hardware remote
 * media keys, resume position persistence, playback speed, aspect ratio toggle, and
 * auto-advance to the next episode streamed from the linked phone.
 */
@AndroidEntryPoint
class TvVideoPlayerActivity : ComponentActivity() {

    @Inject
    lateinit var store: TvLinkStore

    private var exoPlayer: ExoPlayer? = null
    private var playlist: List<RemoteLocalItem> = emptyList()
    private var currentIndex by mutableIntStateOf(0)

    private var isPlayingState by mutableStateOf(false)
    private var isBufferingState by mutableStateOf(true)
    private var errorTextState by mutableStateOf<String?>(null)
    private var positionMsState by mutableLongStateOf(0L)
    private var durationMsState by mutableLongStateOf(0L)
    private var controlsVisibleState by mutableStateOf(true)
    private var seekFeedbackState by mutableStateOf<String?>(null)
    private var seekStepSecondsState by mutableIntStateOf(10)
    private var speedIndexState by mutableIntStateOf(1) // 1.0x
    private var resizeModeIndexState by mutableIntStateOf(0) // Fit
    private var lastInteractionAtMs by mutableLongStateOf(0L)

    private val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    private val seekSteps = listOf(10, 15, 30)

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        seekStepSecondsState = store.getPreferredSeekSeconds()

        val singleUrl = intent.getStringExtra(EXTRA_STREAM_URL).orEmpty()
        val singleTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Video" }
        val singleId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty().ifBlank { singleUrl }
        val allVideos = store.remoteLocalItemsFlow.value.filter { it.mediaKind == "video" }
        playlist = if (allVideos.isNotEmpty() && singleUrl.isNotBlank()) {
            val found = allVideos.indexOfFirst { it.streamUrl == singleUrl }
            if (found >= 0) {
                currentIndex = found
                allVideos
            } else {
                listOf(
                    RemoteLocalItem(
                        id = singleId,
                        title = singleTitle,
                        fileName = singleTitle,
                        relativeGroup = "Phone",
                        mimeType = intent.getStringExtra(EXTRA_MIME_TYPE) ?: "video/mp4",
                        sizeBytes = 0L,
                        lastModified = 0L,
                        mediaKind = "video",
                        streamUrl = singleUrl,
                        hostDeviceName = "Phone",
                        hostAddress = "",
                    ),
                )
            }
        } else if (singleUrl.isNotBlank()) {
            listOf(
                RemoteLocalItem(
                    id = singleId,
                    title = singleTitle,
                    fileName = singleTitle,
                    relativeGroup = "Phone",
                    mimeType = intent.getStringExtra(EXTRA_MIME_TYPE) ?: "video/mp4",
                    sizeBytes = 0L,
                    lastModified = 0L,
                    mediaKind = "video",
                    streamUrl = singleUrl,
                    hostDeviceName = "Phone",
                    hostAddress = "",
                ),
            )
        } else {
            allVideos
        }

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(TvLowRamConfig.createLoadControl(this))
            .build()
            .also { exo ->
                exo.addListener(
                    object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            isPlayingState = isPlaying
                            if (!isPlaying) saveCurrentPosition()
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            isBufferingState = state == Player.STATE_BUFFERING
                            if (state == Player.STATE_READY) {
                                durationMsState = exo.duration.coerceAtLeast(0L)
                                errorTextState = null
                            } else if (state == Player.STATE_ENDED) {
                                saveCurrentPosition(clear = true)
                                if (currentIndex + 1 < playlist.size) {
                                    playIndex(currentIndex + 1)
                                } else {
                                    controlsVisibleState = true
                                }
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            errorTextState = "Playback error: ${error.localizedMessage ?: error.errorCodeName}"
                            controlsVisibleState = true
                        }
                    },
                )
            }
        exoPlayer = player

        if (playlist.isNotEmpty()) {
            playIndex(currentIndex.coerceIn(0, playlist.lastIndex))
        } else {
            errorTextState = "No video URL provided. Link your phone first."
        }

        touchControls()

        setContent {
            LaunchedEffect(lastInteractionAtMs, isPlayingState, controlsVisibleState, errorTextState) {
                if (controlsVisibleState && isPlayingState && errorTextState == null) {
                    val startedAt = lastInteractionAtMs
                    delay(4_000L)
                    if (lastInteractionAtMs == startedAt && isPlayingState && errorTextState == null) {
                        controlsVisibleState = false
                    }
                }
            }
            MaterialTheme {
                TvPlayerScreen(
                    player = player,
                    title = playlist.getOrNull(currentIndex)?.title ?: singleTitle,
                    subtitle = buildSubtitle(),
                    isPlaying = isPlayingState,
                    isBuffering = isBufferingState,
                    errorText = errorTextState,
                    positionMs = positionMsState,
                    durationMs = durationMsState,
                    controlsVisible = controlsVisibleState,
                    seekFeedback = seekFeedbackState,
                    seekStepSeconds = seekStepSecondsState,
                    speedLabel = "${speeds[speedIndexState]}x",
                    resizeMode = currentResizeMode(),
                    resizeLabel = currentResizeLabel(),
                    hasPrevious = currentIndex > 0,
                    hasNext = currentIndex + 1 < playlist.size,
                    onSeekBySeconds = { delta -> seekBySeconds(delta) },
                    onTogglePlayPause = { togglePlayPause() },
                    onPrevious = { if (currentIndex > 0) playIndex(currentIndex - 1) },
                    onNext = { if (currentIndex + 1 < playlist.size) playIndex(currentIndex + 1) },
                    onCycleSeekStep = { cycleSeekStep() },
                    onCycleSpeed = { cycleSpeed() },
                    onCycleResize = { cycleResizeMode() },
                    onBack = { finish() },
                    onInteract = { touchControls() },
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    exoPlayer?.play()
                    touchControls()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    exoPlayer?.pause()
                    touchControls()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekBySeconds(seekStepSecondsState)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekBySeconds(-seekStepSecondsState)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (currentIndex + 1 < playlist.size) playIndex(currentIndex + 1)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (currentIndex > 0) playIndex(currentIndex - 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!controlsVisibleState) {
                        seekBySeconds(-seekStepSecondsState)
                        return true
                    }
                    touchControls()
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!controlsVisibleState) {
                        seekBySeconds(seekStepSecondsState)
                        return true
                    }
                    touchControls()
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                -> {
                    if (!controlsVisibleState) {
                        togglePlayPause()
                        return true
                    }
                    touchControls()
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_MENU,
                -> {
                    touchControls()
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (controlsVisibleState && errorTextState == null) {
                        controlsVisibleState = false
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        saveCurrentPosition()
        exoPlayer?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        saveCurrentPosition()
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }

    private fun playIndex(index: Int) {
        val player = exoPlayer ?: return
        val item = playlist.getOrNull(index) ?: return
        saveCurrentPosition()
        currentIndex = index
        errorTextState = null
        isBufferingState = true
        val mediaItem = MediaItem.Builder()
            .setMediaId(item.id)
            .setUri(item.streamUrl)
            .build()
        player.setMediaItem(mediaItem)
        val resumeAt = store.getPlaybackPosition(item.id)
        if (resumeAt > 3_000L) {
            player.seekTo(resumeAt)
            showSeekFeedback("Resumed ${formatDuration(resumeAt)}")
        }
        player.prepare()
        player.playWhenReady = true
        player.setPlaybackSpeed(speeds[speedIndexState])
        touchControls()
    }

    private fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
            showSeekFeedback("Paused")
        } else {
            player.play()
            showSeekFeedback("Playing")
        }
        touchControls()
    }

    private fun seekBySeconds(seconds: Int) {
        val player = exoPlayer ?: return
        val current = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        val rawTarget = current + seconds * 1000L
        val target = if (dur > 0L) rawTarget.coerceIn(0L, dur) else rawTarget.coerceAtLeast(0L)
        player.seekTo(target)
        positionMsState = target
        val sign = if (seconds > 0) "+" else ""
        showSeekFeedback("${sign}${seconds}s → ${formatDuration(target)}")
        touchControls()
    }

    private fun cycleSeekStep() {
        val idx = seekSteps.indexOf(seekStepSecondsState)
        val next = seekSteps[(idx + 1) % seekSteps.size]
        seekStepSecondsState = next
        store.setPreferredSeekSeconds(next)
        showSeekFeedback("Remote D-pad step: ${next}s")
        touchControls()
    }

    private fun cycleSpeed() {
        speedIndexState = (speedIndexState + 1) % speeds.size
        val speed = speeds[speedIndexState]
        exoPlayer?.setPlaybackSpeed(speed)
        showSeekFeedback("Speed: ${speed}x")
        touchControls()
    }

    private fun cycleResizeMode() {
        resizeModeIndexState = (resizeModeIndexState + 1) % 3
        showSeekFeedback("Aspect: ${currentResizeLabel()}")
        touchControls()
    }

    @OptIn(UnstableApi::class)
    private fun currentResizeMode(): Int = when (resizeModeIndexState) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    private fun currentResizeLabel(): String = when (resizeModeIndexState) {
        1 -> "Zoom"
        2 -> "Stretch"
        else -> "Fit"
    }

    private fun buildSubtitle(): String {
        val item = playlist.getOrNull(currentIndex) ?: return ""
        return buildString {
            append(item.hostDeviceName)
            if (playlist.size > 1) append(" • ${currentIndex + 1}/${playlist.size}")
            if (TvLowRamConfig.isLowRam(this@TvVideoPlayerActivity)) append(" • Low-RAM mode")
        }
    }

    private fun touchControls() {
        controlsVisibleState = true
        lastInteractionAtMs = System.currentTimeMillis()
    }

    private fun showSeekFeedback(message: String) {
        seekFeedbackState = message
        lastInteractionAtMs = System.currentTimeMillis()
    }

    private fun saveCurrentPosition(clear: Boolean = false) {
        val item = playlist.getOrNull(currentIndex) ?: return
        val player = exoPlayer ?: return
        if (clear) {
            store.savePlaybackPosition(item.id, 0L)
        } else {
            val pos = player.currentPosition
            if (pos > 2_000L) {
                store.savePlaybackPosition(item.id, pos)
            }
        }
    }

    companion object {
        const val EXTRA_STREAM_URL = "extra_stream_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_MIME_TYPE = "extra_mime_type"

        fun createIntent(context: Context, item: RemoteLocalItem): Intent =
            Intent(context, TvVideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_STREAM_URL, item.streamUrl)
                putExtra(EXTRA_TITLE, item.title)
                putExtra(EXTRA_ITEM_ID, item.id)
                putExtra(EXTRA_MIME_TYPE, item.mimeType)
            }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TvPlayerScreen(
    player: ExoPlayer,
    title: String,
    subtitle: String,
    isPlaying: Boolean,
    isBuffering: Boolean,
    errorText: String?,
    positionMs: Long,
    durationMs: Long,
    controlsVisible: Boolean,
    seekFeedback: String?,
    seekStepSeconds: Int,
    speedLabel: String,
    resizeMode: Int,
    resizeLabel: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onSeekBySeconds: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCycleSeekStep: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleResize: () -> Unit,
    onBack: () -> Unit,
    onInteract: () -> Unit,
) {
    var displayPos by remember { mutableLongStateOf(positionMs) }
    var displayDur by remember { mutableLongStateOf(durationMs) }
    var visibleFeedback by remember { mutableStateOf<String?>(null) }
    val playFocusRequester = remember { FocusRequester() }

    LaunchedEffect(player) {
        while (true) {
            displayPos = player.currentPosition.coerceAtLeast(0L)
            displayDur = player.duration.coerceAtLeast(0L)
            delay(500L)
        }
    }

    LaunchedEffect(seekFeedback) {
        visibleFeedback = seekFeedback
        if (seekFeedback != null) {
            delay(1_800L)
            if (visibleFeedback == seekFeedback) visibleFeedback = null
        }
    }

    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible) {
            runCatching { playFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setKeepContentOnPlayerReset(false)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    this.player = player
                    this.resizeMode = resizeMode
                }
            },
            update = { view ->
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (isBuffering && errorText == null) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp),
            )
        }

        visibleFeedback?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.85f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp),
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }

        errorText?.let { err ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.9f), RoundedCornerShape(16.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(err, color = Color(0xFFFF8A80), style = MaterialTheme.typography.titleMedium)
                TvFocusButton(
                    label = "Go Back",
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onBack,
                    testTag = "tv_player_error_back",
                )
            }
        }

        if (controlsVisible && errorText == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 28.dp, vertical = 24.dp),
            ) {
                // Top title bar
                Column(modifier = Modifier.align(Alignment.TopStart)) {
                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                // Bottom remote-friendly controls (10s / 15s / 30s seek + transport + utilities)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Simple flat progress bar (zero animation churn on 1 GB TVs)
                    val fraction = if (displayDur > 0L) (displayPos.toFloat() / displayDur.toFloat()).coerceIn(0f, 1f) else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .background(Color.White.copy(alpha = 0.28f), RoundedCornerShape(4.dp)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .height(8.dp)
                                    .background(Color(0xFF80CBC4), RoundedCornerShape(4.dp)),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(formatDuration(displayPos), color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Text(formatDuration(displayDur), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    // Main transport + 10s/15s/30s seek buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TvFocusButton("-30s", Icons.Filled.FastRewind, { onSeekBySeconds(-30) }, "tv_seek_back_30")
                        TvFocusButton("-15s", Icons.Filled.FastRewind, { onSeekBySeconds(-15) }, "tv_seek_back_15")
                        TvFocusButton("-10s", Icons.Filled.FastRewind, { onSeekBySeconds(-10) }, "tv_seek_back_10")
                        TvFocusButton(
                            label = if (isPlaying) "Pause" else "Play",
                            icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            onClick = onTogglePlayPause,
                            testTag = "tv_play_pause",
                            highlighted = true,
                            focusRequester = playFocusRequester,
                        )
                        TvFocusButton("+10s", Icons.Filled.FastForward, { onSeekBySeconds(10) }, "tv_seek_fwd_10")
                        TvFocusButton("+15s", Icons.Filled.FastForward, { onSeekBySeconds(15) }, "tv_seek_fwd_15")
                        TvFocusButton("+30s", Icons.Filled.FastForward, { onSeekBySeconds(30) }, "tv_seek_fwd_30")
                    }

                    // Secondary TV utility row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasPrevious) {
                            TvFocusButton("Prev", Icons.Filled.SkipPrevious, onPrevious, "tv_prev_video")
                        }
                        if (hasNext) {
                            TvFocusButton("Next", Icons.Filled.SkipNext, onNext, "tv_next_video")
                        }
                        TvFocusButton("D-Pad: ${seekStepSeconds}s", Icons.Filled.FastForward, onCycleSeekStep, "tv_cycle_step")
                        TvFocusButton("Speed $speedLabel", Icons.Filled.Speed, onCycleSpeed, "tv_cycle_speed")
                        TvFocusButton("Aspect $resizeLabel", Icons.Filled.AspectRatio, onCycleResize, "tv_cycle_resize")
                        TvFocusButton("Back", Icons.AutoMirrored.Filled.ArrowBack, onBack, "tv_player_back")
                    }
                }
            }
        }

        DisposableEffect(Unit) {
            onDispose { onInteract() }
        }
    }
}

@Composable
private fun TvFocusButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    highlighted: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        focused -> Color.White
        highlighted -> Color(0xFF00897B)
        else -> Color(0xFF1E2428)
    }
    val fgColor = if (focused) Color.Black else Color.White
    val border = if (focused) {
        BorderStroke(3.dp, Color(0xFF80CBC4))
    } else {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
    }

    val baseModifier = Modifier
        .testTag(testTag)
        .let { mod -> if (focusRequester != null) mod.focusRequester(focusRequester) else mod }
        .onFocusChanged { focused = it.isFocused }
        .focusable()

    Surface(
        onClick = onClick,
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        border = border,
        modifier = baseModifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fgColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = fgColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused || highlighted) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
