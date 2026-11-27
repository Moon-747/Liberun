package dev.locationlab

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * 看门狗：注入期间每 2 分钟醒一次，若服务已经不在了就按上次跑道把它拉起来。
 * 华为会在后台清进程，START_STICKY 不一定生效，这里补一道兜底。
 */
class InjectWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("track-inject", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("running", false)) {
            Log.i(TAG, "watchdog: 未处于注入状态，停止看门")
            return
        }
        if (TrackInjectState.running) {
            Log.i(TAG, "watchdog: 服务仍在运行，跳过重启")
            schedule(context, true)
            return
        }
        Log.i(TAG, "watchdog: 服务不在，按上次进度拉起")
        val service = Intent(context, TrackInjectService::class.java)
            .setAction(TrackInjectService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service)
            else context.startService(service)
        } catch (error: RuntimeException) {
            // 后台启动前台服务被限制时退一步，至少让服务对象存在
            runCatching { context.startService(service) }
            Log.w(TAG, "watchdog: 拉起注入服务被拒绝", error)
        }
        schedule(context, prefs.getBoolean("running", false))
    }

    companion object {
        private const val TAG = "LocationLabWatchdog"
        private const val INTERVAL_MS = 120_000L
        private const val REQUEST_CODE = 4711

        fun schedule(context: Context, enabled: Boolean) {
            val manager = context.getSystemService(AlarmManager::class.java) ?: return
            val pending = pendingIntent(context, PendingIntent.FLAG_NO_CREATE)
            if (!enabled) {
                if (pending != null) manager.cancel(pending)
                return
            }
            val intent = pendingIntent(context, PendingIntent.FLAG_NO_CREATE)
                ?: pendingIntent(context, PendingIntent.FLAG_UPDATE_CURRENT)
                ?: return
            manager.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + INTERVAL_MS,
                INTERVAL_MS,
                intent,
            )
        }

        private fun pendingIntent(context: Context, flags: Int): PendingIntent? {
            val intent = Intent(context, InjectWatchdogReceiver::class.java)
                .setAction("dev.locationlab.WATCHDOG")
            var merged = flags
            if (Build.VERSION.SDK_INT >= 23) merged = merged or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, merged)
        }
    }
}
