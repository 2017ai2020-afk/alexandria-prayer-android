package eg.alexandria.prayerlite

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONArray

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val NOTIF_ID = 700
        const val CHANNEL_ID = "alex_prayer_alarm_high"

        fun buildBalBundle(): Bundle? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                .toBundle()
        } else null

        fun buildAlarmActivityIntent(
            context: Context,
            prayerName: String,
            prayerTimeStr: String,
            leadMin: Int,
            alarmMode: String,
            durationMin: Int,
            reminderTitle: String = "",
            reminderDetails: String = "",
            remToneSel: String = "",
            remToneUri: String = ""
        ): Intent = Intent(context, AlarmActivity::class.java).apply {
            putExtra("prayer_name", prayerName)
            putExtra("prayer_time_str", prayerTimeStr)
            putExtra("lead_minutes", leadMin)
            putExtra("alarm_mode", alarmMode)
            putExtra("duration_minutes", durationMin)
            putExtra("reminder_title", reminderTitle)
            putExtra("reminder_details", reminderDetails)
            putExtra("rem_tone_sel", remToneSel)
            putExtra("rem_tone_uri", remToneUri)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
            )
        }

        fun buildAlarmNotification(
            context: Context,
            prayerName: String,
            prayerTimeStr: String,
            leadMin: Int,
            alarmMode: String,
            durationMin: Int,
            reminderTitle: String = "",
            reminderDetails: String = "",
            remToneSel: String = "",
            remToneUri: String = ""
        ): Notification {
            val isAr = AppLocale.isAr(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    AppLocale.tr(isAr, "Prayer Alarm (High Priority)", "منبه الصلاة (أولوية قصوى)"),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    setBypassDnd(true)
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(ch)
            }

            val alarmIntent = buildAlarmActivityIntent(
                context,
                prayerName,
                prayerTimeStr,
                leadMin,
                alarmMode,
                durationMin,
                reminderTitle,
                reminderDetails,
                remToneSel,
                remToneUri
            )
            val balOpts = buildBalBundle()
            val fullScreenPending = if (balOpts != null) {
                PendingIntent.getActivity(
                    context,
                    NOTIF_ID,
                    alarmIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    balOpts
                )
            } else {
                PendingIntent.getActivity(
                    context,
                    NOTIF_ID,
                    alarmIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val cleanId = prayerName.substringBefore(" ").trim()
            val isFri = AlexandriaSchedule.isFridayInSavedZone(context, System.currentTimeMillis())
            val displayPrayer = AppLocale.trPrayerName(cleanId, isFri, isAr)
            val notifTitle = when (alarmMode) {
                "reminder", "fasting" -> reminderTitle.ifEmpty { prayerName }
                "sunrise-backup" -> AppLocale.tr(isAr, "Wake Up Before Sunrise", "استيقظ قبل الشروق")
                "adhan" -> if (isAr) displayPrayer + " · حان وقت الصلاة" else AppLocale.formatPrayerNow(displayPrayer, false)
                else -> AppLocale.formatPrayerInMinutes(displayPrayer, leadMin, isAr)
            }
            val notifText = when (alarmMode) {
                "reminder" -> reminderDetails.ifEmpty { AppLocale.tr(isAr, "Calendar Reminder", "تذكير التقويم") }
                "fasting" -> reminderDetails.ifEmpty { AppLocale.tr(isAr, "Fasting", "صيام") }
                "sunrise-backup" -> AppLocale.tr(isAr, "Fajr pre-alarm was missed · Enter stop code before sunrise", "فاتك تنبيه الفجر · أدخل رمز الإيقاف قبل الشروق")
                "adhan" -> AppLocale.tr(isAr, "Adhan is playing", "الأذان يصدح الآن")
                else -> AppLocale.tr(isAr, "Get ready to pray · Enter stop code to dismiss", "استعد للصلاة · أدخل رمز الإيقاف لإغلاق المنبه")
            }

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context).setPriority(Notification.PRIORITY_MAX)
            }

            builder
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(notifTitle)
                .setContentText(notifText)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(fullScreenPending)
                .setFullScreenIntent(fullScreenPending, true)
                .setOngoing(true)

            if (alarmMode == "adhan") {
                val stopSvcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                    action = AlarmForegroundService.ACTION_DISMISS
                }
                val stopPending = PendingIntent.getService(
                    context,
                    NOTIF_ID + 2,
                    stopSvcIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                @Suppress("DEPRECATION")
                builder.addAction(
                    0,
                    AppLocale.tr(isAr, "Stop Adhan", "إيقاف الأذان"),
                    stopPending
                )
            }

            return builder.build()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val alarmMode = intent.getStringExtra("alarm_mode") ?: "pre"
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "PrayerTimes:AlarmWake"
        ).apply { acquire(10_000L) }

        @Suppress("DEPRECATION")
        val screenLock = if (!pm.isInteractive) {
            runCatching {
                pm.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "PrayerTimes:ScreenWake"
                ).apply { acquire(8_000L) }
            }.getOrNull()
        } else null

        try {
            val prayerName = intent.getStringExtra("prayer_name") ?: "Prayer"
            val prayerTimeStr = intent.getStringExtra("prayer_time_str") ?: ""
            val reminderTitle = intent.getStringExtra("reminder_title") ?: ""
            val reminderDetails = intent.getStringExtra("reminder_details") ?: ""
            val remKey = intent.getStringExtra("rem_key") ?: ""
            val remToneSel = intent.getStringExtra("rem_tone_sel") ?: ""
            val remToneUri = intent.getStringExtra("rem_tone_uri") ?: ""
            val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            val leadMin = intent.getIntExtra("lead_minutes", settings.getInt("lead_minutes", 15))
            val defaultDur = when (alarmMode) {
                "reminder" -> settings.getInt("rem_duration_minutes", 4)
                "fasting" -> settings.getInt("fasting_duration_minutes", 4)
                else -> settings.getInt("duration_minutes", 2)
            }
            val durationMin = intent.getIntExtra("duration_minutes", defaultDur)
            val targetUtcMs = intent.getLongExtra("alarm_target_utc_ms", 0L)

            if (alarmMode == "reminder" || alarmMode == "fasting") {
                if (remKey.isNotEmpty()) {
                    val sentArr = runCatching {
                        JSONArray(settings.getString("sent_reminder_keys_json", "[]") ?: "[]")
                    }.getOrDefault(JSONArray())
                    sentArr.put(remKey)
                    settings.edit().putString("sent_reminder_keys_json", sentArr.toString()).commit()
                }
                AlarmScheduler.scheduleNextReminder(context)
            } else {
                // Queue upcoming Adhan / next prayer immediately so nothing drops even if interrupted
                val nowMs = SntpSync.exactInternetNowMs(context)
                AlarmScheduler.scheduleNext(context, maxOf(targetUtcMs, nowMs) + 1_500L)
            }

            // Start foreground playback service IMMEDIATELY so audio + 15s vibration + overlay always start over ANY app
            val svcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = AlarmForegroundService.ACTION_START
                putExtra("prayer_name", prayerName)
                putExtra("prayer_time_str", prayerTimeStr)
                putExtra("lead_minutes", leadMin)
                putExtra("alarm_mode", alarmMode)
                putExtra("duration_minutes", durationMin)
                putExtra("reminder_title", reminderTitle)
                putExtra("reminder_details", reminderDetails)
                putExtra("rem_tone_sel", remToneSel)
                putExtra("rem_tone_uri", remToneUri)
            }
            val svcStarted = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svcIntent)
                } else {
                    context.startService(svcIntent)
                }
            }.isSuccess

            if (!svcStarted) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = buildAlarmNotification(
                    context, prayerName, prayerTimeStr, leadMin, alarmMode, durationMin,
                    reminderTitle, reminderDetails, remToneSel, remToneUri
                )
                nm.notify(NOTIF_ID, notif)
            }

            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val isLockedOrScreenOff = (km?.isKeyguardLocked == true) || !pm.isInteractive
            if (!svcStarted || isLockedOrScreenOff || !Settings.canDrawOverlays(context)) {
                val alarmIntent = buildAlarmActivityIntent(
                    context, prayerName, prayerTimeStr, leadMin, alarmMode, durationMin,
                    reminderTitle, reminderDetails, remToneSel, remToneUri
                )
                val balOpts = buildBalBundle()
                runCatching {
                    if (balOpts != null) {
                        context.startActivity(alarmIntent, balOpts)
                    } else {
                        context.startActivity(alarmIntent)
                    }
                }
            }
        } finally {
            if (screenLock?.isHeld == true) {
                runCatching { screenLock.release() }
            }
            if (wakeLock.isHeld) {
                runCatching { wakeLock.release() }
            }
        }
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
