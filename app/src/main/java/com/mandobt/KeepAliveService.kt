package com.mandobt

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Mantiene vivo el proceso en segundo plano para que no se cierre la app
 * ni se corte la conexión Bluetooth HID / USB al salir a otras apps.
 */
class KeepAliveService : Service() {

    companion object {
        private const val CHANNEL_ID = "mandobt_keepalive"
        private const val NOTIF_ID = 101
        const val ACTION_STOP = "com.mandobt.ACTION_STOP"
        const val ACTION_UPDATE = "com.mandobt.ACTION_UPDATE"

        @Volatile
        var running = false
            private set

        @Volatile
        private var instance: KeepAliveService? = null

        var onCloseRequested: (() -> Unit)? = null

        fun start(c: Context) {
            val appCtx = c.applicationContext
            if (Build.VERSION.SDK_INT >= 31 &&
                appCtx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val i = Intent(appCtx, KeepAliveService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(i)
                } else {
                    appCtx.startService(i)
                }
            } catch (_: Exception) { }
        }

        fun update(c: Context) {
            if (!running) return
            instance?.refreshNotification()
        }

        fun stop(c: Context) {
            running = false
            try {
                c.applicationContext.stopService(Intent(c.applicationContext, KeepAliveService::class.java))
            } catch (_: Exception) { }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Hid.disconnect()
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            onCloseRequested?.invoke()
            return START_NOT_STICKY
        }

        val notif = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            running = true
        } catch (_: SecurityException) {
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        running = false
        super.onDestroy()
    }

    private fun refreshNotification() {
        try {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NOTIF_ID, buildNotification())
        } catch (_: Exception) { }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "MandoBT-Pro en segundo plano",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Mantiene activa la conexión Bluetooth y USB al cambiar de aplicación"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val stopIntent = Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags)

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("MandoBT-Pro activo")
            .setContentText(Hid.status())
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Desconectar y cerrar", stopPi).build())
            .build()
    }
}
