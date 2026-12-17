package com.example.bigbattery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.IOException

class BatteryMonitorService : Service() {
    private val preferences by lazy { PreferencesManager(this) }
    private val alarmAudioController by lazy { AlarmAudioController(this) }
    private val alarmTimeoutHandler = Handler(Looper.getMainLooper())
    private val alarmTimeoutRunnable = Runnable {
        if (alarmRinging) dismissAlarm()
    }
    private var batteryReceiverRegistered = false
    private var foregroundStarted = false
    private var alarmTriggeredForCurrentChargeCycle = false
    private var alarmRinging = false
    private var batteryPercentage = 0
    private var charging = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                processBatteryStatus(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val stickyIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(batteryReceiver, filter)
        }
        batteryReceiverRegistered = true
        stickyIntent?.let(::processBatteryStatus)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS_ALARM -> {
                dismissAlarm()
                return START_STICKY
            }
        }

        if (!preferences.serviceEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            preferences.serviceEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        foregroundStarted = true
        updateNotification()
        return START_STICKY
    }

    override fun onDestroy() {
        foregroundStarted = false
        if (batteryReceiverRegistered) {
            unregisterReceiver(batteryReceiver)
            batteryReceiverRegistered = false
        }
        dismissAlarm()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun processBatteryStatus(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return

        batteryPercentage = (level * 100 / scale.toFloat()).toInt()
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val target = preferences.targetPercentage
        if (!charging || batteryPercentage < target - RESET_HYSTERESIS_PERCENT) {
            alarmTriggeredForCurrentChargeCycle = false
        }
        if (charging && batteryPercentage >= target && !alarmTriggeredForCurrentChargeCycle) {
            alarmTriggeredForCurrentChargeCycle = true
            startAlarm()
        }
        updateNotification()
    }

    private fun startAlarm() {
        try {
            alarmAudioController.play(
                preferences.alarmVolumePercent,
                preferences.alarmMode,
                preferences.alarmText,
                preferences.customAudioUri,
            )
            alarmRinging = true
            acquireWakeLock()
            alarmTimeoutHandler.removeCallbacks(alarmTimeoutRunnable)
            alarmTimeoutHandler.postDelayed(alarmTimeoutRunnable, MAX_ALARM_DURATION_MILLIS)
        } catch (exception: IOException) {
            Log.e(TAG, "Unable to start the charging alarm", exception)
        } catch (exception: IllegalArgumentException) {
            Log.e(TAG, "Invalid alarm sound configuration", exception)
        } catch (exception: SecurityException) {
            Log.e(TAG, "Permission denied while starting the charging alarm", exception)
        } catch (exception: IllegalStateException) {
            Log.e(TAG, "Alarm player could not be started", exception)
        }
        updateNotification()
    }

    private fun dismissAlarm() {
        alarmTimeoutHandler.removeCallbacks(alarmTimeoutRunnable)
        alarmAudioController.stop()
        alarmRinging = false
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
        updateNotification()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:charging-alarm",
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_ALARM_DURATION_MILLIS)
        }
    }

    private fun updateNotification() {
        if (!foregroundStarted) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Notification permission was revoked; stopping the monitor")
            preferences.serviceEnabled = false
            stopSelf()
            return
        }
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val dismissIntent = PendingIntent.getService(
            this,
            DISMISS_REQUEST_CODE,
            Intent(this, BatteryMonitorService::class.java).setAction(ACTION_DISMISS_ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentView = RemoteViews(packageName, R.layout.notification_battery).apply {
            setTextViewText(R.id.battery_percentage, "$batteryPercentage%")
            setTextViewText(
                R.id.battery_status,
                when {
                    alarmRinging -> getString(R.string.charging_alarm)
                    charging -> getString(R.string.charging)
                    else -> getString(R.string.not_charging)
                },
            )
            setViewVisibility(
                R.id.stop_alarm_button,
                if (alarmRinging) View.VISIBLE else View.GONE,
            )
            setOnClickPendingIntent(R.id.stop_alarm_button, dismissIntent)
        }
        val notificationBuilder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_battery_stat)
            .setContentTitle("Battery: $batteryPercentage%")
            .setContentText(
                if (charging) getString(R.string.charging) else getString(R.string.not_charging),
            )
            .setCustomContentView(contentView)
            .setCustomBigContentView(contentView)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (alarmRinging) {
            notificationBuilder.addAction(
                R.drawable.ic_stop_alarm,
                getString(R.string.notification_stop_alarm),
                dismissIntent,
            )
        }
        return notificationBuilder.build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Battery monitor",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows live battery percentage on the lock screen"
            setSound(null, null)
            enableVibration(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_DISMISS_ALARM = "com.example.bigbattery.action.DISMISS_ALARM"

        private const val TAG = "BatteryMonitorService"
        private const val CHANNEL_ID = "battery_monitor"
        private const val NOTIFICATION_ID = 1001
        private const val DISMISS_REQUEST_CODE = 1002
        private const val RESET_HYSTERESIS_PERCENT = 2
        private const val MAX_ALARM_DURATION_MILLIS = 60 * 1000L
    }
}
