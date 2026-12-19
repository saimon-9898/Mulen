package org.skepsun.kototoro.tvlink

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * Runtime hardware profile helper tailored for low-end older Android TVs (1 GB RAM).
 * Keeps buffer memory tight, disables heavy visual effects, and works down to API 21.
 */
object TvLowRamConfig {

    private const val LOW_RAM_BYTES_THRESHOLD = 1_600L * 1024L * 1024L // ~1.6 GB

    fun isTelevision(context: Context): Boolean {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    fun isLowRam(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        if (am.isLowRamDevice) return true
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return memInfo.totalMem in 1L..LOW_RAM_BYTES_THRESHOLD
    }

    /**
     * Smaller HTTP streaming buffer on 1 GB TVs to avoid GC pauses and OOM kills.
     */
    fun streamBufferBytes(context: Context): Int =
        if (isLowRam(context)) 64 * 1024 else 128 * 1024

    /**
     * Caps max incoming JSON body bytes for pairing/sync payloads on low-RAM TVs.
     */
    fun maxSyncBodyBytes(context: Context): Int =
        if (isLowRam(context)) 8 * 1024 * 1024 else 24 * 1024 * 1024

    /**
     * ExoPlayer LoadControl tuned so 1 GB RAM TVs start quickly without blowing heap.
     */
    @OptIn(UnstableApi::class)
    fun createLoadControl(context: Context): DefaultLoadControl {
        return if (isLowRam(context)) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 10_000,
                    /* maxBufferMs = */ 25_000,
                    /* bufferForPlaybackMs = */ 1_500,
                    /* bufferForPlaybackAfterRebufferMs = */ 3_000,
                )
                .setTargetBufferBytes(12 * 1024 * 1024) // 12 MB cap for 1 GB RAM TVs
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(0, false)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 15_000,
                    /* maxBufferMs = */ 50_000,
                    /* bufferForPlaybackMs = */ 1_500,
                    /* bufferForPlaybackAfterRebufferMs = */ 3_000,
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBackBuffer(10_000, false)
                .build()
        }
    }

    /**
     * Returns whether older Android versions need pre-Oreo service startup APIs.
     */
    fun needsNotificationChannel(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
}
