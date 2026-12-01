package voice.features.ebook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger
import voice.core.ui.R as UiR

/**
 * Runs while audiobook chapters are being made. Without it, Android moves Raven to the slow
 * cores when the listener leaves the app, and freezes it soon after, so a chapter that takes
 * 3 minutes on screen took far longer, or never finished, with the screen off. The wake lock
 * keeps the processor running while the screen is off.
 */
class ConversionService : Service() {

  private var wakeLock: PowerManager.WakeLock? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    goForeground(build(this, latestTitle, latestText, latestProgress))
    wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
      .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Raven:audiobook")
      .apply {
        setReferenceCounted(false)
        acquire(WAKE_LOCK_LIMIT_MS)
      }
  }

  override fun onStartCommand(
    intent: Intent?,
    flags: Int,
    startId: Int,
  ): Int {
    if (intent?.action == ACTION_STOP) {
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }
    running = true
    goForeground(build(this, latestTitle, latestText, latestProgress))
    if (intent == null) {
      // Android stopped Raven while chapters waited and has now restarted this service. Creating
      // the converter queues the saved chapters again; with none saved, the service stops.
      val converter = voice.core.common.rootGraphAs<EbookGraph>().audiobookConverter
      kotlinx.coroutines.MainScope().launch {
        converter.resumeSaved()
        if (converter.running().isEmpty()) stop(this@ConversionService)
      }
    }
    // Sticky: if Android stops the app for memory, it restarts this service when it can.
    return START_STICKY
  }

  // Android 15 limits how long this kind of service may run. The work goes on without it.
  override fun onTimeout(
    startId: Int,
    fgsType: Int,
  ) {
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  override fun onDestroy() {
    wakeLock?.takeIf { it.isHeld }?.release()
    wakeLock = null
    super.onDestroy()
  }

  private fun goForeground(notification: Notification) {
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM ->
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
      else -> startForeground(NOTIFICATION_ID, notification)
    }
  }

  companion object {
    private const val CHANNEL_ID = "audiobook_making"
    private const val NOTIFICATION_ID = 7_301
    private const val ACTION_STOP = "voice.features.ebook.STOP_CONVERSION_SERVICE"
    private const val WAKE_LOCK_LIMIT_MS = 6 * 60 * 60 * 1000L

    @Volatile private var running = false

    @Volatile private var latestTitle = "Making audiobook"

    @Volatile private var latestText = "Starting the voice"

    @Volatile private var latestProgress = 0f

    fun start(context: Context) {
      if (running) return
      running = true
      latestTitle = "Making audiobook"
      latestText = "Starting the voice"
      latestProgress = 0f
      try {
        context.startForegroundService(Intent(context, ConversionService::class.java))
      } catch (e: Exception) {
        // Android refuses a start from the background. The chapters are still made, only slower.
        running = false
        Logger.w(e, "Could not start the audiobook service")
      }
    }

    fun update(
      context: Context,
      title: String,
      text: String,
      progress: Float,
    ) {
      latestTitle = title
      latestText = text
      latestProgress = progress
      if (!running) return
      context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(context, title, text, progress))
    }

    fun stop(context: Context) {
      if (!running) return
      running = false
      context.startService(Intent(context, ConversionService::class.java).setAction(ACTION_STOP))
    }

    private fun build(
      context: Context,
      title: String,
      text: String,
      progress: Float,
    ): Notification {
      val manager = context.getSystemService(NotificationManager::class.java)
      if (manager?.getNotificationChannel(CHANNEL_ID) == null) {
        manager?.createNotificationChannel(
          NotificationChannel(CHANNEL_ID, "Audiobook making", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows the chapter being made while Raven makes audio."
            setShowBadge(false)
          },
        )
      }
      val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
        PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
      }
      return Notification.Builder(context, CHANNEL_ID)
        .setSmallIcon(UiR.drawable.ic_mage_sound_waves)
        .setContentTitle(title)
        .setContentText(text)
        .setProgress(100, (progress * 100).toInt(), progress <= 0f)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(Notification.CATEGORY_PROGRESS)
        .apply { open?.let(::setContentIntent) }
        .build()
    }
  }
}
