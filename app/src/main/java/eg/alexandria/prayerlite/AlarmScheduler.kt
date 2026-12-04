package eg.alexandria.prayerlite

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Uses AlarmManager.setAlarmClock() so Android wakes a locked phone out of deep
 * Doze sleep at exact second precision with 0% background CPU or RAM when idle.
 */
object AlarmScheduler {
    private const val REQ_CODE = 515

    fun scheduleNext(context: Context) {
        val internetNowMs = SntpSync.exactInternetNowMs(context)
        val target = AlexandriaSchedule.nextAlarmTarget(context, internetNowMs, 15) ?: return

        // Translate exact internet delay onto system wall time for AlarmClockInfo
        val delayMs = (target.alarmUtcMs - internetNowMs).coerceAtLeast(1000L)
        val triggerWallMs = System.currentTimeMillis() + delayMs

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            return
        }

        val fireIntent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("prayer_name", target.id)
        }
        val firePending = PendingIntent.getBroadcast(
            context,
            REQ_CODE,
            fireIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showPending = PendingIntent.getActivity(
            context,
            REQ_CODE + 1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val info = AlarmManager.AlarmClockInfo(triggerWallMs, showPending)
        am.setAlarmClock(info, firePending)
    }
}
