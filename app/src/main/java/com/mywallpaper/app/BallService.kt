package com.mywallpaper.app

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mywallpaper.Action
import com.mywallpaper.ShakeDetector
import com.mywallpaper.SwitchController
import com.mywallpaper.Target

/**
 * Foreground service that owns the floating ball and every "go back to default" trigger:
 * ball tap, shake and the notification's "Default" button act at once; when the chosen
 * time is over, the default comes back the next time the phone is locked.
 */
class BallService : Service() {
    private lateinit var settings: SettingsStore
    private lateinit var images: ImageStore
    private lateinit var switcher: WallpaperSwitcher
    private lateinit var controller: SwitchController
    private lateinit var shake: ShakeDetector
    private lateinit var sensors: SensorManager
    private val handler = Handler(Looper.getMainLooper())
    private var ball: BallView? = null
    private var initialized = false
    private var shakeListening = false

    private val timerRunnable = Runnable { lockCheck(locked = isLocked()) }
    private lateinit var alarms: AlarmManager
    private lateinit var timerAlarm: PendingIntent

    private val shakeListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (shake.onSample(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000)) revert()
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    ball?.hideMenu()
                    stopShake()
                    lockCheck(locked = true)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    // Screen on at the lock screen after the time ran out: restore before unlock.
                    lockCheck(locked = isLocked())
                    startShake()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        images = ImageStore(this)
        switcher = WallpaperSwitcher(this, images)
        controller = SwitchController(settings.timerMinutes) { images.hasDefault() }
        shake = ShakeDetector(settings.sensitivity)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        alarms = getSystemService(AlarmManager::class.java)
        timerAlarm = PendingIntent.getService(
            this, 2, Intent(this, BallService::class.java).setAction(ACTION_TIMER), PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!initialized) {
            if (!Settings.canDrawOverlays(this)) {
                // startForegroundService() was called, so we must enter the foreground before stopping.
                startInForeground()
                stopSelf()
                return START_NOT_STICKY
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

            // Show the ball window first: on Android 15 a visible overlay is what allows this
            // foreground service to start when the system restarts it in the background.
            val view = BallView(this, settings, images, onTap = { revert() }, onChoose = { choose(it) })
            val shown = view.show()
            if (!startInForeground() || !shown) {
                // Overlay permission was revoked or the service may not run: stop cleanly, no crash.
                view.remove()
                runCatching { unregisterReceiver(screenReceiver) }
                stopSelf()
                return START_NOT_STICKY
            }
            initialized = true
            ball = view
            if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) startShake()
            // Safe state first: on every (re)start, including after the system killed us.
            execute(controller.onServiceStart())
        }
        when (intent?.action) {
            ACTION_REVERT -> revert()
            ACTION_RELOAD -> reload()
            ACTION_TIMER -> lockCheck(locked = isLocked())
            ACTION_DEFAULT_CHANGED -> {
                controller.onDefaultChanged()
                revert()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        cancelTimer()
        if (initialized) runCatching { unregisterReceiver(screenReceiver) }
        stopShake()
        ball?.remove()
        ball = null
        // Never leave a chosen wallpaper behind: once this service is gone nothing else restores it.
        // shutdown() still runs tasks already queued.
        if (initialized && images.hasDefault() && controller.current != Target.Default) {
            switcher.set(Target.Default) {}
        }
        switcher.shutdown()
        super.onDestroy()
    }

    private fun revert() = execute(controller.onRevert())

    private fun choose(slot: Int) = execute(controller.onChoose(slot, SystemClock.elapsedRealtime()))

    private fun lockCheck(locked: Boolean) =
        execute(controller.onLockCheck(SystemClock.elapsedRealtime(), locked))

    /** Screen off, or on but still at the lock screen. */
    private fun isLocked(): Boolean =
        !(getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun cancelTimer() {
        handler.removeCallbacks(timerRunnable)
        alarms.cancel(timerAlarm)
    }

    private fun scheduleTimer(delayMs: Long) {
        cancelTimer()
        // Handler: on time while the phone is awake. Alarm: also wakes a sleeping phone
        // (may arrive a few minutes late in deep sleep; screen-on check covers that).
        handler.postDelayed(timerRunnable, delayMs)
        alarms.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, timerAlarm
        )
    }

    private fun reload() {
        controller.timerMinutes = settings.timerMinutes
        shake.sensitivity = settings.sensitivity
        stopShake()
        if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) startShake()
    }

    private fun execute(actions: List<Action>) {
        for (action in actions) when (action) {
            Action.CancelRevert -> cancelTimer()
            is Action.ScheduleRevert -> scheduleTimer(action.delayMs)
            is Action.SetWallpaper -> switcher.set(action.target) { ok ->
                if (!ok) controller.onWallpaperSetFailed()
            }
            Action.NeedDefault ->
                Toast.makeText(this, R.string.need_default, Toast.LENGTH_LONG).show()
        }
    }

    private fun startShake() {
        if (shakeListening || !settings.shakeEnabled) return
        val accel = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        shakeListening = sensors.registerListener(shakeListener, accel, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopShake() {
        if (!shakeListening) return
        sensors.unregisterListener(shakeListener)
        shakeListening = false
    }

    /** Returns false if Android refused to start the foreground service. */
    private fun startInForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val revertIntent = PendingIntent.getService(
            this, 1, Intent(this, BallService::class.java).setAction(ACTION_REVERT), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_ball)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.action_default), revertIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val ACTION_REVERT = "com.mywallpaper.app.REVERT"
        const val ACTION_RELOAD = "com.mywallpaper.app.RELOAD"
        const val ACTION_TIMER = "com.mywallpaper.app.TIMER"
        const val ACTION_DEFAULT_CHANGED = "com.mywallpaper.app.DEFAULT_CHANGED"
        private const val CHANNEL = "ball"
        private const val NOTIFICATION_ID = 1

        fun start(ctx: Context) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, BallService::class.java))

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BallService::class.java))
        }

        /** Tell a running service that settings changed. Does nothing if the ball is off. */
        fun reload(ctx: Context) = send(ctx, ACTION_RELOAD)

        /** Tell a running service the default photo was replaced, so it is applied now. */
        fun defaultChanged(ctx: Context) = send(ctx, ACTION_DEFAULT_CHANGED)

        private fun send(ctx: Context, action: String) {
            if (SettingsStore(ctx).ballEnabled && Settings.canDrawOverlays(ctx)) {
                ContextCompat.startForegroundService(ctx, Intent(ctx, BallService::class.java).setAction(action))
            }
        }
    }
}
