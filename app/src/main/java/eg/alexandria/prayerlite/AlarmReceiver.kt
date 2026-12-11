package eg.alexandria.prayerlite

import android.app.ActivityOptions
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import org.json.JSONArray

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmMode = intent.getStringExtra("alarm_mode") ?: "pre"
        if (alarmMode == "reminder") {
            postCalendarReminderNotification(context, intent)
            AlarmScheduler.scheduleNextReminder(context)
            return
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "PrayerTimes:AlarmWake"
        )
        wakeLock.acquire(380_000L)

        @Suppress("DEPRECATION")
        val screenLock = runCatching {
            pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "PrayerTimes:ScreenWake"
            ).apply { acquire(15_000L) }
        }.getOrNull()

        val prayerName = intent.getStringExtra("prayer_name") ?: "Prayer"
        val prayerTimeStr = intent.getStringExtra("prayer_time_str") ?: ""
        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val isAr = AppLocale.isAr(context)
        val leadMin = intent.getIntExtra("lead_minutes", settings.getInt("lead_minutes", 15))
        val durationMin = intent.getIntExtra("duration_minutes", settings.getInt("duration_minutes", 2))

        val alarmIntent = Intent(context, AlarmActivity::class.java).apply {
            putExtra("prayer_name", prayerName)
            putExtra("prayer_time_str", prayerTimeStr)
            putExtra("lead_minutes", leadMin)
            putExtra("alarm_mode", alarmMode)
            putExtra("duration_minutes", durationMin)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
            )
        }

        val balOpts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                .toBundle()
        } else null

        val fullScreenPending = if (balOpts != null) {
            PendingIntent.getActivity(
                context,
                700,
                alarmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                balOpts
            )
        } else {
            PendingIntent.getActivity(
                context,
                700,
                alarmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "alex_prayer_alarm_high"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                AppLocale.tr(isAr, "Prayer Alarm (High Priority)", "منبه الصلاة (أولوية قصوى)"),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setBypassDnd(true)
                setSound(null, null)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context).setPriority(android.app.Notification.PRIORITY_MAX)
        }

        val isFri = AlexandriaSchedule.isFridayInSavedZone(context, System.currentTimeMillis())
        val displayPrayer = AppLocale.trPrayerName(prayerName, isFri, isAr)
        val notifTitle = when (alarmMode) {
            "sunrise-backup" -> AppLocale.tr(isAr, "Wake Up Before Sunrise", "استيقظ قبل الشروق")
            "adhan" -> if (isAr) displayPrayer + " · حان وقت الصلاة" else AppLocale.formatPrayerNow(displayPrayer, false)
            else -> AppLocale.formatPrayerInMinutes(displayPrayer, leadMin, isAr)
        }
        val notifText = when (alarmMode) {
            "sunrise-backup" -> AppLocale.tr(isAr, "Fajr pre-alarm was missed · Enter stop code before sunrise", "فاتك تنبيه الفجر · أدخل رمز الإيقاف قبل الشروق")
            "adhan" -> AppLocale.tr(isAr, "Adhan is playing", "الأذان يصدح الآن")
            else -> AppLocale.tr(isAr, "Get ready to pray · Enter stop code to dismiss", "استعد للصلاة · أدخل رمز الإيقاف لإغلاق المنبه")
        }

        val notif = builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(notifTitle)
            .setContentText(notifText)
            .setCategory(android.app.Notification.CATEGORY_ALARM)
            .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenPending, true)
            .setOngoing(true)
            .build()

        nm.notify(700, notif)
        runCatching {
            if (balOpts != null) {
                context.startActivity(alarmIntent, balOpts)
            } else {
                context.startActivity(alarmIntent)
            }
        }
        if (screenLock?.isHeld == true) {
            runCatching { screenLock.release() }
        }
    }

    private fun postCalendarReminderNotification(context: Context, intent: Intent) {
        val remKey = intent.getStringExtra("rem_key") ?: return
        val isAr = AppLocale.isAr(context)
        val remCat = intent.getStringExtra("rem_cat") ?: "custom"
        val remTitle = intent.getStringExtra("rem_title") ?: AppLocale.trReminderCategory(remCat, isAr)
        val remSlot = intent.getStringExtra("rem_slot") ?: "Fajr"

        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val sentArr = runCatching {
            JSONArray(settings.getString("sent_reminder_keys_json", "[]") ?: "[]")
        }.getOrDefault(JSONArray())
        sentArr.put(remKey)
        settings.edit().putString("sent_reminder_keys_json", sentArr.toString()).apply()

        val catLabel = AppLocale.trReminderCategory(remCat, isAr)
        val slotLabel = AppLocale.trPrayerName(remSlot, false, isAr)

        val openPending = PendingIntent.getActivity(
            context,
            801,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chId = "alex_prayer_reminders"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                chId,
                AppLocale.tr(isAr, "Holiday & Event Reminders", "تذكير العطلات والمناسبات"),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = AppLocale.tr(isAr, "Day-before Fajr and Maghrib notifications for pinned calendar events", "تنبيهات الفجر والمغرب قبل بيوم للمناسبات المثبّتة")
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, chId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }

        val notif = builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(AppLocale.formatTomorrowReminder(remTitle, isAr))
            .setContentText(AppLocale.formatReminderSub(catLabel, slotLabel, isAr))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .build()

        nm.notify(800 + (remKey.hashCode() and 0x7FFF), notif)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            SntpSync.clearAnchor(context)
        }
        AlarmScheduler.scheduleNext(context)
    }
}
