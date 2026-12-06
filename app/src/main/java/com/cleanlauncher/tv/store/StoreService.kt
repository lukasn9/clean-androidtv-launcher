package com.cleanlauncher.tv.store

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.cleanlauncher.tv.R

/**
 * Keeps the launcher's process alive while App Store downloads run, so they finish while you watch something
 * else. It does no work itself (StoreManager does); it only holds a foreground notification until the queue is empty.
 */
class StoreService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "App Store downloads", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_store)
            .setContentTitle("Downloading apps")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!StoreManager.downloading) stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "store"
        private const val ID = 7

        fun start(context: Context) {
            // Only allowed while the launcher is on screen, which is when installs are started.
            runCatching { context.startForegroundService(Intent(context, StoreService::class.java)) }
        }

        fun stopIfIdle(context: Context) {
            if (!StoreManager.downloading) context.stopService(Intent(context, StoreService::class.java))
        }
    }
}
