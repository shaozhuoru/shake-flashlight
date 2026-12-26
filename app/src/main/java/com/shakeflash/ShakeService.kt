package com.shakeflash

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * 前台服务：持有 PARTIAL_WAKE_LOCK 保证黑屏时 CPU 不深度休眠，
 * 从而加速度计事件能持续送达，实现"黑屏摇一摇"。
 *
 * 电池说明：加速度计本身功耗很低，主要开销是阻止 CPU 休眠。
 * 实测此类常驻监听大约增加少量耗电；如需省电可改为只在充电/特定场景启用。
 */
class ShakeService : Service(), SensorEventListener {

    companion object {
        const val ACTION_STOP = "com.shakeflash.action.STOP"

        private const val CHANNEL_ID = "shakeflash_status"
        private const val NOTIFICATION_ID = 1

        /** 手电筒点亮超过此时长自动关闭 */
        private const val TORCH_TIMEOUT_MS = 5 * 60 * 1000L

        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ShakeService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ShakeService::class.java))
        }
    }

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gravitySensor: Sensor? = null
    private lateinit var torch: TorchController
    private var wakeLock: PowerManager.WakeLock? = null

    private val detector = ShakeDetector { onShake() }

    private val handler = Handler(Looper.getMainLooper())

    /** 手电筒超时自动关闭：点亮满 5 分钟仍开着就熄灭 */
    private val torchTimeoutRunnable = Runnable {
        if (torch.isEnabled) {
            torch.toggle()
            playToggleTone(torch.isEnabled)
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(torch.isEnabled))
        }
    }

    private var toneGenerator: ToneGenerator? = null

    /** 切换反馈音：开灯=高音 beep，关灯=低音 beep；跟随系统通知音量 */
    private fun playToggleTone(torchOn: Boolean) {
        try {
            val tg = toneGenerator
                ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
                    .also { toneGenerator = it }
            tg.startTone(
                if (torchOn) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP,
                150
            )
        } catch (e: Exception) {
            // 音频流不可用时静默跳过，不影响手电筒功能
        }
    }

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        torch = TorchController(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(torch.isEnabled))
        isRunning = true

        // 关键：黑屏时保持 CPU 清醒，传感器事件才能继续送达
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shakeflash:wakelock")
            wakeLock?.acquire()
        }

        detector.reset()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        // 重力传感器用于精确扣除重力分量（设备没有时检测器自动退回滤波估计）
        gravitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(torchTimeoutRunnable)
        toneGenerator?.release()
        toneGenerator = null
        sensorManager.unregisterListener(this)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun onShake() {
        val result = torch.toggle()
        playToggleTone(torch.isEnabled)
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(torch.isEnabled))

        // 点亮后启动 5 分钟自动关闭计时；熄灭则取消计时
        handler.removeCallbacks(torchTimeoutRunnable)
        if (result == true) {
            handler.postDelayed(torchTimeoutRunnable, TORCH_TIMEOUT_MS)
        }
    }

    /** 通知/频道名称按应用内所选语言本地化 */
    private fun localizedContext(): Context = LocaleHelper.wrap(this)

    private fun buildNotification(torchOn: Boolean): Notification {
        val ctx = localizedContext()
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, ShakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentIntent = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bolt)
            .setContentTitle(ctx.getString(R.string.notif_title))
            .setContentText(
                ctx.getString(if (torchOn) R.string.notif_torch_on else R.string.notif_torch_off)
            )
            .setContentIntent(contentIntent)
            .addAction(Notification.Action.Builder(
                null, ctx.getString(R.string.notif_stop), stopIntent).build())
            .setOngoing(true)
            .build()
    }

    private fun createChannel() {
        // 语言切换后名称可更新：重复创建同一 ID 的频道会刷新名称
        val channel = NotificationChannel(
            CHANNEL_ID,
            localizedContext().getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }


    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER ->
                // timestamp 为纳秒，检测器按毫秒计算间隔
                detector.onAccelerationChanged(x, y, z, event.timestamp / 1_000_000)
            Sensor.TYPE_GRAVITY ->
                detector.onGravityChanged(x, y, z)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // 无需处理
    }
}