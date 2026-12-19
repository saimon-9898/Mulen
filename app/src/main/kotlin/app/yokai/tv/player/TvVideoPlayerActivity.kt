package app.yokai.tv.player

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
import app.yokai.tv.data.LowRamConfig
import app.yokai.tv.data.YokaiStore
import kotlinx.coroutines.delay

/**
 * Low-RAM (1 GB) remote-friendly TV video player with dedicated 10s / 15s / 30s
 * backward & forward seek buttons, hardware D-pad & media keys, auto-resume,
 * playback speed, aspect ratio toggle, and 4-second auto-hiding controls.
 */
class TvVideoPlayerActivity : ComponentActivity() {

    private lateinit var store: YokaiStore
    private var exoPlayer: ExoPlayer? = null

    private data class Playable(val id: String, val title: String, val url: String, val mimeType: String, val host: String)
    private var playlist: List<Playable> = emptyList()
    private var currentIndex by mutableIntStateOf(0)

    private var isPlaying by mutableStateOf(false)
    private var isBuffering by mutableStateOf(true)
    private var errorText by mutableStateOf<String?>(null)
    private var controlsVisible by mutableStateOf(true)
    private var seekFeedback by mutableStateOf<String?>(null)
    private var seekStepSeconds by mutableIntStateOf(10)
    private var speedIndex by mutableIntStateOf(1)
    private var resizeIndex by mutableIntStateOf(0)
    private var lastTouchMs by mutableLongStateOf(0L)

    private val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        store = YokaiStore.get(this)
        seekStepSeconds = store.seekStepSecondsFlow.value

        val reqUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val reqId = intent.getStringExtra(EXTRA_ID).orEmpty().ifBlank { reqUrl }
        val reqTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Video" }
        val reqMime = intent.getStringExtra(EXTRA_MIME).orEmpty().ifBlank { "video/mp4" }
        val reqHost = intent.getStringExtra(EXTRA_HOST).orEmpty()

        val remoteVideos = store.remoteItemsFlow.value.filter { it.mediaKind == "video" }
            .map { Playable(it.id, it.title, it.streamUrl, it.mimeType, it.hostDeviceName) }
        val localVideos = store.localItemsFlow.value.filter { it.mediaKind == "video" }
            .map { Playable(it.id, it.title, it.uriString, it.mimeType, "This Device") }

        val matchRemote = remoteVideos.indexOfFirst { it.url == reqUrl }
        val matchLocal = localVideos.indexOfFirst { it.url == reqUrl }
        playlist = when {
            matchRemote >= 0 -> { currentIndex = matchRemote; remoteVideos }
            matchLocal >= 0 -> { currentIndex = matchLocal; localVideos }
            reqUrl.isNotBlank() -> listOf(Playable(reqId, reqTitle, reqUrl, reqMime, reqHost))
            else -> remoteVideos.ifEmpty { localVideos }
        }

        val renderers = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(LowRamConfig.createLoadControl(this))
            .build()
            .also { exo ->
                exo.addListener(
                    object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            isPlaying = playing
                            if (!playing) persistPosition()
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            isBuffering = state == Player.STATE_BUFFERING
                            if (state == Player.STATE_READY) {
                                errorText = null
                            } else if (state == Player.STATE_ENDED) {
                                persistPosition(reset = true)
                                if (currentIndex + 1 < playlist.size) {
                                    playIndex(currentIndex + 1)
                                } else {
                                    controlsVisible = true
                                }
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            errorText = error.localizedMessage ?: error.errorCodeName
                            controlsVisible = true
                        }
                    },
                )
            }
        exoPlayer = player

        if (playlist.isNotEmpty()) {
            playIndex(currentIndex.coerceIn(0, playlist.lastIndex))
        } else {
            errorText = "No video selected."
        }
        touch()

        setContent {
            LaunchedEffect(lastTouchMs, isPlaying, controlsVisible, errorText) {
                if (controlsVisible && isPlaying && errorText == null) {
                    val mark = lastTouchMs
                    delay(4_000L)
                    if (lastTouchMs == mark && isPlaying && errorText == null) {
                        controlsVisible = false
                    }
                }
            }
            MaterialTheme {
                PlayerOverlay(
                    player = player,
                    title = playlist.getOrNull(currentIndex)?.title ?: reqTitle,
                    subtitle = buildSubtitle(),
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    errorText = errorText,
                    controlsVisible = controlsVisible,
                    seekFeedback = seekFeedback,
                    seekStepSeconds = seekStepSeconds,
                    speedLabel = "${speeds[speedIndex]}x",
                    resizeMode = currentResizeMode(),
                    resizeLabel = currentResizeLabel(),
                    hasPrevious = currentIndex > 0,
                    hasNext = currentIndex + 1 < playlist.size,
                    onSeek = { seekBy(it) },
                    onTogglePlay = { togglePlayPause() },
                    onPrev = { if (currentIndex > 0) playIndex(currentIndex - 1) },
                    onNext = { if (currentIndex + 1 < playlist.size) playIndex(currentIndex + 1) },
                    onCycleStep = { cycleStep() },
                    onCycleSpeed = { cycleSpeed() },
                    onCycleResize = { cycleResize() },
                    onBack = { finish() },
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlayPause(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { exoPlayer?.play(); touch(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { exoPlayer?.pause(); touch(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(seekStepSeconds); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-seekStepSeconds); return true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { if (currentIndex + 1 < playlist.size) playIndex(currentIndex + 1); return true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (currentIndex > 0) playIndex(currentIndex - 1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!controlsVisible) { seekBy(-seekStepSeconds); return true }
                    touch()
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!controlsVisible) { seekBy(seekStepSeconds); return true }
                    touch()
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                -> {
                    if (!controlsVisible) { togglePlayPause(); return true }
                    touch()
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_MENU,
                -> touch()
                KeyEvent.KEYCODE_BACK -> {
                    if (controlsVisible && errorText == null) {
                        controlsVisible = false
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        persistPosition()
        exoPlayer?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        persistPosition()
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }

    private fun playIndex(index: Int) {
        val player = exoPlayer ?: return
        val item = playlist.getOrNull(index) ?: return
        persistPosition()
        currentIndex = index
        errorText = null
        isBuffering = true
        player.setMediaItem(MediaItem.Builder().setMediaId(item.id).setUri(item.url).build())
        val resume = store.getPlaybackPosition(item.id)
        if (resume > 3_000L) {
            player.seekTo(resume)
            showFeedback("Resumed ${formatMs(resume)}")
        }
        player.prepare()
        player.playWhenReady = true
        player.setPlaybackSpeed(speeds[speedIndex])
        touch()
    }

    private fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
            showFeedback("Paused")
        } else {
            player.play()
            showFeedback("Playing")
        }
        touch()
    }

    private fun seekBy(seconds: Int) {
        val player = exoPlayer ?: return
        val cur = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        val target = if (dur > 0L) (cur + seconds * 1000L).coerceIn(0L, dur) else (cur + seconds * 1000L).coerceAtLeast(0L)
        player.seekTo(target)
        val sign = if (seconds > 0) "+" else ""
        showFeedback("${sign}${seconds}s → ${formatMs(target)}")
        touch()
    }

    private fun cycleStep() {
        val steps = YokaiStore.SEEK_STEPS
        val next = steps[(steps.indexOf(seekStepSeconds) + 1) % steps.size]
        seekStepSeconds = next
        store.setSeekStepSeconds(next)
        showFeedback("Remote Left/Right step: ${next}s")
        touch()
    }

    private fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % speeds.size
        exoPlayer?.setPlaybackSpeed(speeds[speedIndex])
        showFeedback("Speed: ${speeds[speedIndex]}x")
        touch()
    }

    private fun cycleResize() {
        resizeIndex = (resizeIndex + 1) % 3
        showFeedback("Aspect: ${currentResizeLabel()}")
        touch()
    }

    @OptIn(UnstableApi::class)
    private fun currentResizeMode(): Int = when (resizeIndex) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    private fun currentResizeLabel(): String = when (resizeIndex) {
        1 -> "Zoom"
        2 -> "Stretch"
        else -> "Fit"
    }

    private fun buildSubtitle(): String {
        val item = playlist.getOrNull(currentIndex) ?: return ""
        return buildString {
            if (item.host.isNotBlank()) append(item.host)
            if (playlist.size > 1) append(" • ${currentIndex + 1}/${playlist.size}")
            if (LowRamConfig.isLowRam(this@TvVideoPlayerActivity)) append(" • Low-RAM")
        }
    }

    private fun touch() {
        controlsVisible = true
        lastTouchMs = System.currentTimeMillis()
    }

    private fun showFeedback(msg: String) {
        seekFeedback = msg
        lastTouchMs = System.currentTimeMillis()
    }

    private fun persistPosition(reset: Boolean = false) {
        val item = playlist.getOrNull(currentIndex) ?: return
        val player = exoPlayer ?: return
        val pos = if (reset) 0L else player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        if (reset || pos > 2_000L) {
            store.recordPlayback(item.id, item.title, item.url, item.mimeType, pos, dur, item.host)
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_URL = "url"
        private const val EXTRA_MIME = "mime"
        private const val EXTRA_HOST = "host"

        fun createIntent(context: Context, id: String, title: String, url: String, mimeType: String, host: String = ""): Intent =
            Intent(context, TvVideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_MIME, mimeType)
                putExtra(EXTRA_HOST, host)
            }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerOverlay(
    player: ExoPlayer,
    title: String,
    subtitle: String,
    isPlaying: Boolean,
    isBuffering: Boolean,
    errorText: String?,
    controlsVisible: Boolean,
    seekFeedback: String?,
    seekStepSeconds: Int,
    speedLabel: String,
    resizeMode: Int,
    resizeLabel: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onSeek: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onCycleStep: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleResize: () -> Unit,
    onBack: () -> Unit,
) {
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    var toast by remember { mutableStateOf<String?>(null) }
    val playFocus = remember { FocusRequester() }

    LaunchedEffect(player) {
        while (true) {
            posMs = player.currentPosition.coerceAtLeast(0L)
            durMs = player.duration.coerceAtLeast(0L)
            delay(500L)
        }
    }
    LaunchedEffect(seekFeedback) {
        toast = seekFeedback
        if (seekFeedback != null) {
            delay(1_800L)
            if (toast == seekFeedback) toast = null
        }
    }
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) runCatching { playFocus.requestFocus() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    this.player = player
                    this.resizeMode = resizeMode
                }
            },
            update = { view -> view.resizeMode = resizeMode },
            modifier = Modifier.fillMaxSize(),
        )

        if (isBuffering && errorText == null) {
            CircularProgressIndicator(
                color = Color(0xFF4FD1C5),
                modifier = Modifier.align(Alignment.Center).size(48.dp),
            )
        }

        toast?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.88f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFF4FD1C5).copy(alpha = 0.7f)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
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
                Text("Playback error: $err", color = Color(0xFFFF8A80))
                PlayerRemoteButton("Back", Icons.AutoMirrored.Filled.ArrowBack, onBack, "player_err_back")
            }
        }

        if (controlsVisible && errorText == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                Column(modifier = Modifier.align(Alignment.TopStart)) {
                    Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val progress = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
                    Box(
                        modifier = Modifier.fillMaxWidth().height(8.dp).background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(4.dp)),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(progress).height(8.dp).background(Color(0xFF4FD1C5), RoundedCornerShape(4.dp)),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatMs(posMs), color = Color.White, style = MaterialTheme.typography.labelLarge)
                        Text(formatMs(durMs), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelLarge)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayerRemoteButton("-30s", Icons.Filled.FastRewind, { onSeek(-30) }, "player_back_30")
                        PlayerRemoteButton("-15s", Icons.Filled.FastRewind, { onSeek(-15) }, "player_back_15")
                        PlayerRemoteButton("-10s", Icons.Filled.FastRewind, { onSeek(-10) }, "player_back_10")
                        PlayerRemoteButton(
                            label = if (isPlaying) "Pause" else "Play",
                            icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            onClick = onTogglePlay,
                            tag = "player_play_pause",
                            accent = true,
                            focusRequester = playFocus,
                        )
                        PlayerRemoteButton("+10s", Icons.Filled.FastForward, { onSeek(10) }, "player_fwd_10")
                        PlayerRemoteButton("+15s", Icons.Filled.FastForward, { onSeek(15) }, "player_fwd_15")
                        PlayerRemoteButton("+30s", Icons.Filled.FastForward, { onSeek(30) }, "player_fwd_30")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasPrevious) PlayerRemoteButton("Prev", Icons.Filled.SkipPrevious, onPrev, "player_prev")
                        if (hasNext) PlayerRemoteButton("Next", Icons.Filled.SkipNext, onNext, "player_next")
                        PlayerRemoteButton("D-Pad ${seekStepSeconds}s", Icons.Filled.FastForward, onCycleStep, "player_step")
                        PlayerRemoteButton("Speed $speedLabel", Icons.Filled.Speed, onCycleSpeed, "player_speed")
                        PlayerRemoteButton("Aspect $resizeLabel", Icons.Filled.AspectRatio, onCycleResize, "player_aspect")
                        PlayerRemoteButton("Back", Icons.AutoMirrored.Filled.ArrowBack, onBack, "player_back")
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerRemoteButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tag: String,
    accent: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        accent -> Color(0xFF00897B)
        else -> Color(0xFF1A2226)
    }
    val fg = if (focused) Color.Black else Color.White
    val border = if (focused) BorderStroke(3.dp, Color(0xFF4FD1C5)) else BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
    val mod = Modifier
        .testTag(tag)
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .onFocusChanged { focused = it.isFocused }
        .focusable()

    Surface(onClick = onClick, color = bg, shape = RoundedCornerShape(10.dp), border = border, modifier = mod) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private fun formatMs(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
