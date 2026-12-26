package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.repository.StreamingRepository

class MovieLinkForegroundService : Service() {

  private var wakeLock: PowerManager.WakeLock? = null
  private var wifiLock: WifiManager.WifiLock? = null

  override fun onCreate() {
    super.onCreate()
    com.example.embedded.EmbeddedServer.start(this)
    createNotificationChannel(this)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent == null) {
      // Process was restarted by system without an active streaming session; tear down cleanly.
      isServiceRunning = false
      releaseLocks()
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    when (intent.action) {
      ACTION_STOP_FROM_NOTIFICATION -> {
        isServiceRunning = false
        StreamingRepository.getInstance(applicationContext).stopServer()
        releaseLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_STOP_SERVICE -> {
        isServiceRunning = false
        releaseLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_START,
      ACTION_UPDATE -> {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.status_server_live)
        val subtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: getString(R.string.app_name)
        isServiceRunning = true
        acquireLocks()
        startForeground(NOTIFICATION_ID, buildNotification(this, title, subtitle))
      }
      else -> {
        isServiceRunning = false
        releaseLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
      }
    }
    return START_NOT_STICKY
  }

  override fun onTimeout(startId: Int, fgsType: Int) {
    // Required for foregroundServiceType="dataSync" on Android 15+ (API 35+)
    isServiceRunning = false
    StreamingRepository.getInstance(applicationContext).stopServer()
    releaseLocks()
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  override fun onDestroy() {
    isServiceRunning = false
    releaseLocks()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun acquireLocks() {
    if (wakeLock?.isHeld != true) {
      val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
      wakeLock =
        pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MovieLink::StreamingHostWakeLock")?.apply {
          setReferenceCounted(false)
          acquire(6 * 60 * 60 * 1000L)
        }
    }
    if (wifiLock?.isHeld != true) {
      runCatching {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        // LOW_LATENCY only applies while the screen is on; HIGH_PERF also covers screen-off hosting.
        val mode = WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock =
          wm?.createWifiLock(mode, "MovieLink::StreamingWifiLock")?.apply {
            setReferenceCounted(false)
            acquire()
          }
      }
    }
  }

  private fun releaseLocks() {
    runCatching {
      if (wakeLock?.isHeld == true) {
        wakeLock?.release()
      }
    }
    wakeLock = null

    runCatching {
      if (wifiLock?.isHeld == true) {
        wifiLock?.release()
      }
    }
    wifiLock = null
  }

  companion object {
    const val CHANNEL_ID = "movielink_hosting"
    const val NOTIFICATION_ID = 1042
    const val ACTION_START = "com.example.movielink.ACTION_START"
    const val ACTION_UPDATE = "com.example.movielink.ACTION_UPDATE"
    const val ACTION_STOP_SERVICE = "com.example.movielink.ACTION_STOP_SERVICE"
    const val ACTION_STOP_FROM_NOTIFICATION = "com.example.movielink.ACTION_STOP_FROM_NOTIFICATION"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_SUBTITLE = "extra_subtitle"

    @Volatile private var isServiceRunning: Boolean = false

    fun updateNotificationIfRunning(context: Context, title: String, subtitle: String) {
      if (!isServiceRunning) return
      if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
          ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
      ) {
        return
      }
      runCatching {
        createNotificationChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(context, title, subtitle))
      }
    }

    private fun createNotificationChannel(context: Context) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            "MovieLink Hosting Server",
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = "Keeps your MovieLink remote streaming session alive in the background."
            setShowBadge(false)
          }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(channel)
      }
    }

    private fun buildNotification(context: Context, title: String, subtitle: String): Notification {
      val openIntent =
        PendingIntent.getActivity(
          context,
          0,
          Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
          },
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

      val stopIntent =
        PendingIntent.getService(
          context,
          1,
          Intent(context, MovieLinkForegroundService::class.java).apply {
            action = ACTION_STOP_FROM_NOTIFICATION
          },
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

      return NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle(title)
        .setContentText(subtitle)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openIntent)
        .addAction(
          android.R.drawable.ic_menu_close_clear_cancel,
          context.getString(R.string.stop_server),
          stopIntent,
        )
        .build()
    }
  }
}
