package eg.alexandria.prayerlite

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

object AlarmScheduler {
    private const val REQ_CODE = 515
    private const val REMINDER_REQ_CODE = 525

    fun scheduleNext(context: Context, minAnchorMs: Long = 0L) {
        val actualNowMs = SntpSync.exactInternetNowMs(context)
        val internetNowMs = maxOf(actualNowMs, minAnchorMs)
        AlexandriaSchedule.ensureDefaultSchedule(context, actualNowMs)
        scheduleNextReminder(context)

        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val leadMin = settings.getInt("lead_minutes", 15).coerceIn(5, 60)
        val durationMin = settings.getInt("duration_minutes", 2).let { if (it == 4 || it == 6) it else 2 }

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fireIntent = Intent(context, AlarmReceiver::class.java)
        val existingPending = PendingIntent.getBroadcast(
            context,
            REQ_CODE,
            fireIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        val target = AlexandriaSchedule.nextAlarmTarget(context, internetNowMs, leadMin)
        if (target == null) {
            if (existingPending != null) am.cancel(existingPending)
            return
        }

        val delayMs = (target.alarmUtcMs - actualNowMs).coerceAtLeast(20L)
        val triggerWallMs = System.currentTimeMillis() + delayMs

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            return
        }

        fireIntent.putExtra("prayer_name", target.id)
        fireIntent.putExtra("prayer_time_str", target.prayerTimeStr)
        fireIntent.putExtra("lead_minutes", leadMin)
        fireIntent.putExtra("alarm_mode", target.mode)
        fireIntent.putExtra("duration_minutes", durationMin)
        fireIntent.putExtra("alarm_target_utc_ms", target.alarmUtcMs)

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

    fun scheduleNextReminder(context: Context) {
        val internetNowMs = SntpSync.exactInternetNowMs(context)
        AlexandriaSchedule.ensureDefaultSchedule(context, internetNowMs)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val remIntent = Intent(context, AlarmReceiver::class.java).apply {
            setPackage(context.packageName)
        }
        val existing = PendingIntent.getBroadcast(
            context,
            REMINDER_REQ_CODE,
            remIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        val target = AlexandriaSchedule.nextReminderTarget(context, internetNowMs)
        if (target == null) {
            if (existing != null) am.cancel(existing)
            return
        }

        val delayMs = (target.triggerUtcMs - internetNowMs).coerceAtLeast(1000L)
        val triggerWallMs = System.currentTimeMillis() + delayMs

        if (target.alarmMode == "fasting") {
            remIntent.putExtra("alarm_mode", "fasting")
        } else {
            remIntent.putExtra("alarm_mode", "reminder")
        }
        remIntent.putExtra("prayer_name", target.title)
        remIntent.putExtra("prayer_time_str", target.timeDisplay)
        remIntent.putExtra("reminder_title", target.title)
        remIntent.putExtra("reminder_details", target.details)
        remIntent.putExtra("duration_minutes", target.durationMin)
        remIntent.putExtra("rem_key", target.key)
        remIntent.putExtra("rem_tone_sel", target.toneSel)
        remIntent.putExtra("rem_tone_uri", target.toneUri)
        remIntent.putExtra("alarm_target_utc_ms", target.triggerUtcMs)

        val pending = PendingIntent.getBroadcast(
            context,
            REMINDER_REQ_CODE,
            remIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showPending = PendingIntent.getActivity(
            context,
            REMINDER_REQ_CODE + 1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
            runCatching {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerWallMs, showPending), pending)
            }.onFailure {
                runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerWallMs, pending) }
            }
        } else {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerWallMs, pending) }
        }
    }
}
