package app.yokai.reader.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.yokai.reader.R
import app.yokai.reader.YokaiApplication

class UpnpServerService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as YokaiApplication
        when (intent?.action) {
            ACTION_STOP -> {
                app.upnpServer.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                app.upnpServer.start()
                val ip = NetworkUtils.getLocalIpv4Address()
                val port = app.upnpServer.status.value.port
                startForeground(NOTIFICATION_ID, buildNotification("Serving UPnP/DLNA at http://$ip:$port"))
                return START_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Yokai UPnP/DLNA Server",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Streams local downloads to your linked TV over Wi-Fi."
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Yokai TV Link Server")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        const val ACTION_START = "app.yokai.reader.action.START_UPNP"
        const val ACTION_STOP = "app.yokai.reader.action.STOP_UPNP"
        private const val CHANNEL_ID = "yokai_upnp_channel"
        private const val NOTIFICATION_ID = 4201
    }
}
