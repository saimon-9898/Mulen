package app.yokai.tv.data

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * Hardware profile helper tuned for old 1 GB RAM Android TVs running Android 5.0+.
 */
object LowRamConfig {
    private const val LOW_RAM_BYTES_THRESHOLD = 1_600L * 1024L * 1024L

    fun isTelevision(context: Context): Boolean {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    fun isLowRam(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT && am.isLowRamDevice) return true
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return memInfo.totalMem in 1L..LOW_RAM_BYTES_THRESHOLD
    }

    fun streamBufferBytes(context: Context): Int =
        if (isLowRam(context)) 64 * 1024 else 128 * 1024

    fun maxBodyBytes(context: Context): Int =
        if (isLowRam(context)) 4 * 1024 * 1024 else 12 * 1024 * 1024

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
                .setTargetBufferBytes(12 * 1024 * 1024)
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
}
