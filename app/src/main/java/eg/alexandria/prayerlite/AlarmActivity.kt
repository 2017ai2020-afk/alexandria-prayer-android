package eg.alexandria.prayerlite

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class AlarmForegroundService : Service() {
    companion object {
        const val ACTION_START = "eg.alexandria.prayerlite.ACTION_ALARM_START"
        const val ACTION_DISMISS = "eg.alexandria.prayerlite.ACTION_ALARM_DISMISS"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS) {
            ActiveAlarmEngine.finishAlarmAndReschedule(applicationContext, stoppedByUser = true)
            return START_NOT_STICKY
        }

        val rawName = intent?.getStringExtra("prayer_name") ?: "Prayer"
        val prayerTimeStr = intent?.getStringExtra("prayer_time_str") ?: ""
        val alarmMode = intent?.getStringExtra("alarm_mode") ?: "pre"
        val reminderTitle = intent?.getStringExtra("reminder_title") ?: ""
        val reminderDetails = intent?.getStringExtra("reminder_details") ?: ""
        val remToneSel = intent?.getStringExtra("rem_tone_sel") ?: ""
        val remToneUri = intent?.getStringExtra("rem_tone_uri") ?: ""
        val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val leadMin = intent?.getIntExtra("lead_minutes", settings.getInt("lead_minutes", 15))
            ?: settings.getInt("lead_minutes", 15)
        val defaultDur = when (alarmMode) {
            "reminder" -> settings.getInt("rem_duration_minutes", 4)
            "fasting" -> settings.getInt("fasting_duration_minutes", 4)
            else -> settings.getInt("duration_minutes", 2)
        }
        val durationMin = intent?.getIntExtra("duration_minutes", defaultDur) ?: defaultDur

        val notif = AlarmReceiver.buildAlarmNotification(
            this,
            rawName,
            prayerTimeStr,
            leadMin,
            alarmMode,
            durationMin,
            reminderTitle,
            reminderDetails,
            remToneSel,
            remToneUri
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AlarmReceiver.NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(AlarmReceiver.NOTIF_ID, notif)
        }

        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val isLockedOrScreenOff = (km?.isKeyguardLocked == true) || !pm.isInteractive
        val showOverlayNow = Settings.canDrawOverlays(this) &&
            !isLockedOrScreenOff &&
            (ActiveAlarmEngine.activeActivity == null)
        val alreadyStarted = intent?.getBooleanExtra("already_started", false) ?: false

        ActiveAlarmEngine.activeService = this
        if (!alreadyStarted || !ActiveAlarmEngine.isActive()) {
            ActiveAlarmEngine.startOrUpdate(
                applicationContext,
                rawName,
                prayerTimeStr,
                alarmMode,
                leadMin,
                durationMin,
                showOverlayNow = showOverlayNow,
                reminderTitle = reminderTitle,
                reminderDetails = reminderDetails,
                remToneSel = remToneSel,
                remToneUri = remToneUri
            )
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (ActiveAlarmEngine.activeService === this) {
            ActiveAlarmEngine.activeService = null
        }
        super.onDestroy()
    }
}

object ActiveAlarmEngine {
    var activeService: AlarmForegroundService? = null
    var activeActivity: AlarmActivity? = null

    private var player: MediaPlayer? = null
    private var timer: CountDownTimer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var prevAlarmStreamVol: Int? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var sysWindowManager: WindowManager? = null
    private var overlayWindowView: View? = null
    private var vibrator: Vibrator? = null
    private val vibHandler = Handler(Looper.getMainLooper())
    private val stopVibrationRunnable = Runnable { stopVibrationOnly() }
    private val screenOnTimeoutRunnable = Runnable { clearKeepScreenOnFlags() }

    private var isPlaying = false
    private var isDismissed = false
    private var activeInstanceId = 0L

    private var currentAlarmMode = "pre"
    private var currentPrayerId = "Prayer"
    private var currentRawName = "Prayer"
    private var currentPrayerTimeStr = ""
    private var currentReminderTitle = ""
    private var currentReminderDetails = ""
    private var currentReminderToneSel = ""
    private var currentReminderToneUri = ""
    private var currentLeadMin = 15
    private var currentDurationSec = 120
    private var totalTimerSec = 120
    private var remainingSec = 120
    private var enteredCode = ""

    private var tickUpdater: ((Int, Int) -> Unit)? = null
    private var onFinishedAction: (() -> Unit)? = null

    fun isActive(): Boolean = isPlaying && !isDismissed

    private fun stopVibrationOnly() {
        vibHandler.removeCallbacks(stopVibrationRunnable)
        runCatching { vibrator?.cancel() }
    }

    private fun clearKeepScreenOnFlags() {
        val ov = overlayWindowView
        val wm = sysWindowManager
        if (ov != null && wm != null) {
            runCatching {
                val lp = ov.layoutParams as? WindowManager.LayoutParams
                if (lp != null && (lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0) {
                    lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
                    wm.updateViewLayout(ov, lp)
                }
            }
        }
        activeActivity?.let { act ->
            runCatching { act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }

    private fun scheduleScreenTimeout() {
        vibHandler.removeCallbacks(screenOnTimeoutRunnable)
        vibHandler.postDelayed(screenOnTimeoutRunnable, 45_000L)
    }

    private fun detachOverlayOnly() {
        vibHandler.removeCallbacks(screenOnTimeoutRunnable)
        overlayWindowView?.let { v ->
            runCatching { sysWindowManager?.removeViewImmediate(v) }
        }
        overlayWindowView = null
        sysWindowManager = null
    }

    fun startOrUpdate(
        context: Context,
        rawName: String,
        prayerTimeStr: String,
        alarmMode: String,
        leadMin: Int,
        rawDur: Int,
        showOverlayNow: Boolean,
        reminderTitle: String = "",
        reminderDetails: String = "",
        remToneSel: String = "",
        remToneUri: String = ""
    ) {
        val appCtx = context.applicationContext
        if (isPlaying && !isDismissed) {
            stopMediaAndTimerOnly(appCtx, restoreVol = true)
            detachOverlayOnly()
        }

        isDismissed = false
        isPlaying = true
        activeInstanceId += 1L
        val myId = activeInstanceId

        currentRawName = rawName
        currentPrayerTimeStr = prayerTimeStr
        currentAlarmMode = alarmMode
        currentReminderTitle = reminderTitle
        currentReminderDetails = reminderDetails
        currentReminderToneSel = remToneSel
        currentReminderToneUri = remToneUri
        currentPrayerId = rawName.substringBefore(" ").trim()
        val prefs = appCtx.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        currentLeadMin = leadMin.coerceIn(5, 60)
        val durationMin = if (rawDur == 2 || rawDur == 4 || rawDur == 6) rawDur else 2
        currentDurationSec = durationMin * 60
        enteredCode = ""

        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            val wakeMs = if (alarmMode == "adhan") {
                (6 * 60_000L) + 15_000L
            } else {
                (durationMin * 60_000L) + 15_000L
            }
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PrayerTimes:EngineWake").apply {
                acquire(wakeMs)
            }
        }

        val ringtoneStr = prefs.getString("ringtone_uri", null)
        val selectedTone = prefs.getString("selected_tone", "medina") ?: "medina"
        val defAdhanTone = prefs.getString("default_adhan_tone", "medina") ?: "medina"
        val maxVolPct = prefs.getInt("max_volume", 85).coerceIn(20, 100)
        val gentleFade = prefs.getBoolean("gentle_fade_in", true)

        val uri: Uri? = when (alarmMode) {
            "adhan" -> {
                val prayerSel = prefs.getString("adhan_sel_" + currentPrayerId, "default") ?: "default"
                val prayerCustomStr = prefs.getString("prayer_uri_" + currentPrayerId, null)
                val defaultAdhanStr = prefs.getString("default_adhan_uri", null)
                when {
                    prayerSel == "prayer-custom" && !prayerCustomStr.isNullOrEmpty() -> Uri.parse(prayerCustomStr)
                    prayerSel == "default" && defAdhanTone == "custom" && !defaultAdhanStr.isNullOrEmpty() -> Uri.parse(defaultAdhanStr)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                }
            }
            "reminder" -> {
                val effSel = if (currentReminderToneSel.isNotEmpty()) currentReminderToneSel else (prefs.getString("rem_tone_sel", "default") ?: "default")
                val effUri = currentReminderToneUri.ifEmpty { prefs.getString("rem_tone_uri", null) ?: "" }
                when {
                    (effSel == "custom" || effSel == "reminder-custom" || effSel == "fasting-custom") && effUri.isNotEmpty() -> Uri.parse(effUri)
                    effSel == "default" && selectedTone == "custom" && !ringtoneStr.isNullOrEmpty() -> Uri.parse(ringtoneStr)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                }
            }
            "fasting" -> {
                val effSel = if (currentReminderToneSel.isNotEmpty()) currentReminderToneSel else (prefs.getString("fasting_tone_sel", "default") ?: "default")
                val effUri = currentReminderToneUri.ifEmpty { prefs.getString("fasting_tone_uri", null) ?: "" }
                when {
                    (effSel == "custom" || effSel == "fasting-custom" || effSel == "reminder-custom") && effUri.isNotEmpty() -> Uri.parse(effUri)
                    effSel == "default" && selectedTone == "custom" && !ringtoneStr.isNullOrEmpty() -> Uri.parse(ringtoneStr)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                }
            }
            else -> {
                if (selectedTone == "custom" && !ringtoneStr.isNullOrEmpty()) {
                    Uri.parse(ringtoneStr)
                } else {
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                }
            }
        }

        val targetGain = maxVolPct / 100f
        if (alarmMode == "adhan") {
            startAlarmSound(appCtx, uri, targetGain, maxVolPct, loop = false, vibrateFirst15Sec = false, myId = myId)
            totalTimerSec = ((player?.duration ?: 180_000) / 1000).coerceIn(10, 360)
        } else {
            val startGain = if (gentleFade) targetGain * 0.15f else targetGain
            startAlarmSound(appCtx, uri, startGain, maxVolPct, loop = true, vibrateFirst15Sec = true, myId = myId)
            totalTimerSec = currentDurationSec
        }
        remainingSec = totalTimerSec

        if (showOverlayNow) {
            val themedCtx = ContextThemeWrapper(appCtx, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
            val (splashView, updater) = buildSplashView(themedCtx)
            if (attachSplashWindow(appCtx, splashView)) {
                tickUpdater = updater
                updater(remainingSec, totalTimerSec)
            }
        }

        timer?.cancel()
        var vibStopped = false
        var fadeComplete = !gentleFade || (alarmMode == "adhan")
        timer = object : CountDownTimer(totalTimerSec * 1000L, 1000L) {
            override fun onTick(msLeft: Long) {
                if (activeInstanceId != myId || isDismissed) return
                val sec = (msLeft / 1000L).toInt().coerceIn(0, totalTimerSec)
                remainingSec = sec
                if (pm.isInteractive) {
                    tickUpdater?.invoke(sec, totalTimerSec)
                }
                if (alarmMode != "adhan") {
                    val elapsedSec = totalTimerSec - sec
                    if (!vibStopped && elapsedSec >= 15) {
                        vibStopped = true
                        stopVibrationOnly()
                    }
                    if (!fadeComplete) {
                        if (elapsedSec >= 12) {
                            fadeComplete = true
                            val g = targetGain.coerceIn(0.05f, 1f)
                            runCatching { player?.setVolume(g, g) }
                        } else {
                            val ramp = 0.15f + 0.85f * (elapsedSec / 12f)
                            val gain = (targetGain * ramp).coerceIn(0.05f, 1f)
                            runCatching { player?.setVolume(gain, gain) }
                        }
                    }
                }
            }

            override fun onFinish() {
                if (activeInstanceId != myId || isDismissed) return
                finishAlarmAndReschedule(appCtx, stoppedByUser = (alarmMode == "adhan"))
            }
        }.start()
    }

    fun attachActivityUi(activity: AlarmActivity): View {
        detachOverlayOnly()
        activeActivity = activity
        val (splashView, updater) = buildSplashView(activity)
        tickUpdater = updater
        updater(remainingSec, totalTimerSec)
        scheduleScreenTimeout()
        onFinishedAction = {
            if (!activity.isFinishing) activity.finish()
        }
        return splashView
    }

    fun attachSplashWindow(ctx: Context, rootSplash: View): Boolean {
        if (!Settings.canDrawOverlays(ctx)) return false
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR
        }
        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        return runCatching {
            wm.addView(rootSplash, lp)
            sysWindowManager = wm
            overlayWindowView = rootSplash
            scheduleScreenTimeout()
        }.isSuccess
    }

    private fun startAlarmSound(
        appCtx: Context,
        uri: Uri?,
        initialGain: Float,
        maxVolPct: Int,
        loop: Boolean = true,
        vibrateFirst15Sec: Boolean = false,
        myId: Long
    ) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = am
        val inCall = am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
        if (!inCall) {
            runCatching {
                val curVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                if (curVol == 0 && maxVol > 0) {
                    prevAlarmStreamVol = curVol
                    val targetIdx = (maxVol * (maxVolPct / 100f)).toInt().coerceIn(1, maxVol)
                    am.setStreamVolume(AudioManager.STREAM_ALARM, targetIdx, 0)
                }
            }
        }
        val focusMode = if (inCall) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
        focusRequest = AudioFocusRequest.Builder(focusMode)
            .setAudioAttributes(attrs)
            .build()
            .also { am.requestAudioFocus(it) }

        stopVibrationOnly()
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            }.getOrNull()
        } else {
            @Suppress("DEPRECATION")
            runCatching { appCtx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator }.getOrNull()
        }
        vibrator = vib
        if (vib != null && vib.hasVibrator()) {
            runCatching {
                val pattern = if (vibrateFirst15Sec) {
                    longArrayOf(0L, 650L, 350L)
                } else {
                    longArrayOf(0L, 450L, 250L, 450L, 900L)
                }
                val repeatIdx = if (vibrateFirst15Sec || loop) 0 else -1
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    @Suppress("DEPRECATION")
                    vib.vibrate(VibrationEffect.createWaveform(pattern, repeatIdx), attrs)
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(pattern, repeatIdx)
                }
                if (vibrateFirst15Sec) {
                    vibHandler.postDelayed(stopVibrationRunnable, 15_000L)
                }
            }
        }

        val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val primaryUri = uri ?: defaultUri
        val started = if (primaryUri != null) {
            runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    if (primaryUri.scheme == "asset") {
                        val assetName = primaryUri.toString().removePrefix("asset://").trimStart('/')
                        val afd = appCtx.assets.openFd(assetName)
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                    } else {
                        setDataSource(appCtx, primaryUri)
                    }
                    isLooping = loop
                    if (!loop) {
                        setOnCompletionListener {
                            vibHandler.post {
                                if (activeInstanceId == myId) {
                                    finishAlarmAndReschedule(appCtx, stoppedByUser = true)
                                }
                            }
                        }
                    }
                    prepare()
                    setVolume(initialGain, initialGain)
                    start()
                }
            }.isSuccess
        } else false

        if (!started && defaultUri != null && defaultUri != primaryUri) {
            runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(appCtx, defaultUri)
                    isLooping = loop
                    if (!loop) {
                        setOnCompletionListener {
                            vibHandler.post {
                                if (activeInstanceId == myId) {
                                    finishAlarmAndReschedule(appCtx, stoppedByUser = true)
                                }
                            }
                        }
                    }
                    prepare()
                    setVolume(initialGain, initialGain)
                    start()
                }
            }
        }
    }

    private fun stopMediaAndTimerOnly(appCtx: Context, restoreVol: Boolean) {
        vibHandler.removeCallbacks(screenOnTimeoutRunnable)
        timer?.cancel()
        timer = null
        stopVibrationOnly()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        focusRequest?.let { runCatching { audioManager?.abandonAudioFocusRequest(it) } }
        focusRequest = null
        if (restoreVol) {
            prevAlarmStreamVol?.let { orig ->
                runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, orig, 0) }
            }
            prevAlarmStreamVol = null
        }
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    fun finishAlarmAndReschedule(context: Context, stoppedByUser: Boolean = true) {
        if (isDismissed) return
        val appCtx = context.applicationContext
        isDismissed = true
        isPlaying = false
        stopMediaAndTimerOnly(appCtx, restoreVol = true)
        detachOverlayOnly()
        tickUpdater = null

        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(AlarmReceiver.NOTIF_ID)

        val nowMs = SntpSync.exactInternetNowMs(appCtx)
        if (currentAlarmMode == "pre" && currentPrayerId.equals("Fajr", ignoreCase = true)) {
            AlexandriaSchedule.setSunriseBackupArmedToday(appCtx, nowMs, !stoppedByUser)
        } else if (currentAlarmMode == "sunrise-backup") {
            AlexandriaSchedule.setSunriseBackupArmedToday(appCtx, nowMs, false)
        }
        AlarmScheduler.scheduleNext(appCtx)

        onFinishedAction?.invoke()
        onFinishedAction = null
        activeActivity?.let { act ->
            if (!act.isFinishing) act.finish()
        }
        activeActivity = null
        activeService?.let { svc ->
            runCatching { svc.stopForeground(Service.STOP_FOREGROUND_REMOVE) }
            runCatching { svc.stopSelf() }
        }
        activeService = null
    }

    private fun buildSplashView(uiCtx: Context): Pair<View, (Int, Int) -> Unit> {
        fun dp(v: Int): Int =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), uiCtx.resources.displayMetrics).toInt()

        val prefs = uiCtx.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val isAr = AppLocale.isAr(uiCtx)
        val isRtl = AppLocale.isRtlLang()
        val isArScript = isAr || AppLocale.isArScript()
        val isFri = AlexandriaSchedule.isFridayInSavedZone(uiCtx, SntpSync.exactInternetNowMs(uiCtx))
        val isTest = currentRawName.contains("Test", ignoreCase = true)
        val cleanPrayerId = currentPrayerId
        val prayerName = if (isTest) {
            AppLocale.trPrayerName(cleanPrayerId, isFri, isAr) + " (" + AppLocale.tr(isAr, "Test", "تجربة") + ")"
        } else {
            AppLocale.trPrayerName(cleanPrayerId, isFri, isAr)
        }
        val expectedCode = prefs.getString("stop_code", "1234") ?: "1234"
        val placeName = AppLocale.trCityName(AlexandriaSchedule.savedPlaceName(uiCtx), isAr)

        val rootBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#0D5F56"), Color.parseColor("#083D37"))
        )

        val scrollView = ScrollView(uiCtx).apply {
            isFillViewport = true
            fitsSystemWindows = true
            isFocusableInTouchMode = true
            background = rootBg
        }

        val container = LinearLayout(uiCtx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(20), dp(12), dp(20))
        }

        if (currentAlarmMode == "adhan") {
            container.gravity = Gravity.CENTER
            val badgeSize = dp(128)
            val logoBadge = LinearLayout(uiCtx).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.argb(32, 255, 255, 255))
                    cornerRadius = dp(32).toFloat()
                    setStroke(dp(1), Color.argb(76, 255, 255, 255))
                }
                addView(ImageView(uiCtx).apply {
                    setImageResource(R.drawable.ic_launcher)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, dp(18).toFloat())
                        }
                    }
                }, LinearLayout.LayoutParams(dp(92), dp(92)))
            }
            container.addView(logoBadge, LinearLayout.LayoutParams(badgeSize, badgeSize).apply {
                bottomMargin = dp(22)
            })

            container.addView(TextView(uiCtx).apply {
                text = prayerName
                textSize = 38f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                letterSpacing = if (isArScript) 0f else -0.02f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
            val pAlt = AppLocale.trPrayerAlt(cleanPrayerId, isFri, isAr)
            if (pAlt.isNotEmpty() && pAlt != prayerName) {
                container.addView(TextView(uiCtx).apply {
                    text = pAlt
                    textSize = 18f
                    setTypeface(Typeface.DEFAULT_BOLD)
                    setTextColor(Color.parseColor("#A7F3D0"))
                    gravity = Gravity.CENTER
                    setPadding(0, dp(2), 0, 0)
                })
            }
            container.addView(TextView(uiCtx).apply {
                text = if (currentPrayerTimeStr.isNotEmpty()) "⁦" + currentPrayerTimeStr + "⁩ · " + placeName else placeName
                textSize = 16f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(Color.parseColor("#FDE68A"))
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(30))
            })

            val adhanTimerCard = LinearLayout(uiCtx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(14), dp(20), dp(14))
                background = GradientDrawable().apply {
                    setColor(Color.argb(28, 255, 255, 255))
                    cornerRadius = dp(22).toFloat()
                    setStroke(dp(1), Color.argb(64, 255, 255, 255))
                }
            }
            adhanTimerCard.addView(TextView(uiCtx).apply {
                text = AppLocale.tr(isAr, "Adhan Playing", "الأذان يصدح الآن")
                textSize = 13.5f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(Color.parseColor("#D1FAE5"))
                gravity = Gravity.CENTER
            })
            val adhanClockTv = TextView(uiCtx).apply {
                text = String.format(Locale.US, "%02d:%02d", remainingSec / 60, remainingSec % 60)
                textSize = 36f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                fontFeatureSettings = "tnum"
                textDirection = View.TEXT_DIRECTION_LTR
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, dp(8))
            }
            adhanTimerCard.addView(adhanClockTv)
            val adhanProgress = ProgressBar(uiCtx, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = totalTimerSec.coerceAtLeast(1)
                progress = remainingSec
                progressTintList = ColorStateList.valueOf(Color.parseColor("#FDE68A"))
                progressBackgroundTintList = ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
            }
            adhanTimerCard.addView(adhanProgress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(7)))
            container.addView(adhanTimerCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(22)
            })

            val dismissBtn = Button(uiCtx).apply {
                text = AppLocale.tr(isAr, "Stop Adhan", "إيقاف الأذان")
                isAllCaps = false
                textSize = 16f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(26), dp(12), dp(26), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.argb(32, 255, 255, 255))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.argb(76, 255, 255, 255))
                }
                setOnClickListener { finishAlarmAndReschedule(uiCtx, stoppedByUser = true) }
            }
            container.addView(dismissBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            scrollView.addView(container, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            return Pair(scrollView) { sec, tot ->
                adhanProgress.max = tot.coerceAtLeast(1)
                adhanProgress.progress = sec.coerceIn(0, tot.coerceAtLeast(1))
                adhanClockTv.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
            }
        }

        // Pre-prayer Hero Splash Badge
        val logoBadge = LinearLayout(uiCtx).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(30, 255, 255, 255))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(76, 255, 255, 255))
            }
            elevation = dp(8).toFloat()
            addView(ImageView(uiCtx).apply {
                setImageResource(R.drawable.ic_launcher)
                scaleType = ImageView.ScaleType.FIT_CENTER
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(14).toFloat())
                    }
                }
            }, LinearLayout.LayoutParams(dp(56), dp(56)))
        }
        container.addView(logoBadge, LinearLayout.LayoutParams(dp(80), dp(80)).apply {
            bottomMargin = dp(12)
        })

        container.addView(TextView(uiCtx).apply {
            text = when (currentAlarmMode) {
                "reminder" -> currentReminderTitle.ifEmpty { AppLocale.tr(isAr, "Calendar Reminder", "تذكير التقويم") }
                "fasting" -> currentReminderTitle.ifEmpty { AppLocale.tr(isAr, "Fasting", "صيام") }
                else -> AppLocale.tr(isAr, "Prayer Times", "مواقيت الصلاة")
            }
            textSize = if (currentAlarmMode == "reminder" || currentAlarmMode == "fasting") 26f else 28f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = if (isArScript) 0f else -0.02f
            includeFontPadding = false
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        container.addView(TextView(uiCtx).apply {
            text = when (currentAlarmMode) {
                "reminder" -> AppLocale.tr(isAr, "Calendar Reminder", "تذكير التقويم")
                "fasting" -> AppLocale.tr(isAr, "Fasting", "صيام")
                "sunrise-backup" -> AppLocale.tr(isAr, "Wake up before sunrise", "استيقظ قبل الشروق")
                else -> AppLocale.tr(isAr, "Get ready to pray", "استعد للصلاة")
            }
            isAllCaps = !isArScript
            textSize = if (isArScript) 14.5f else 12.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            letterSpacing = if (isArScript) 0f else 0.20f
            setTextColor(Color.parseColor("#FDE68A"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(12))
        })

        val detailText = when {
            currentAlarmMode == "reminder" || currentAlarmMode == "fasting" -> currentReminderDetails.ifEmpty {
                if (currentPrayerTimeStr.isNotEmpty()) currentPrayerTimeStr else placeName
            }
            isTest -> AppLocale.tr(isAr, "Test Alarm", "منبه تجريبي") + " · " + placeName
            currentAlarmMode == "sunrise-backup" -> AppLocale.tr(isAr, "Sunrise Backup", "منبه احتياطي للشروق") + " (⁦" + currentPrayerTimeStr + "⁩)"
            else -> AppLocale.formatMinutesBeforePrayer(currentLeadMin, prayerName, currentPrayerTimeStr, isAr)
        }
        container.addView(TextView(uiCtx).apply {
            text = detailText
            textSize = 16f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#FDE68A"))
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(28, 255, 255, 255))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(64, 255, 255, 255))
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        val clockCard = LinearLayout(uiCtx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.argb(28, 255, 255, 255))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(64, 255, 255, 255))
            }
        }
        clockCard.addView(TextView(uiCtx).apply {
            text = AppLocale.tr(isAr, "AUTO-STOPS IN", "يتوقف تلقائياً خلال")
            textSize = 13f
            setTypeface(Typeface.DEFAULT_BOLD)
            letterSpacing = if (isArScript) 0f else 0.18f
            setTextColor(Color.parseColor("#D1FAE5"))
            gravity = Gravity.CENTER
        })
        val countdownLabel = TextView(uiCtx).apply {
            text = String.format(Locale.US, "%02d:%02d", remainingSec / 60, remainingSec % 60)
            textSize = 44f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            textDirection = View.TEXT_DIRECTION_LTR
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(10))
        }
        clockCard.addView(countdownLabel)

        val progressBar = ProgressBar(uiCtx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = totalTimerSec.coerceAtLeast(1)
            progress = remainingSec
            progressTintList = ColorStateList.valueOf(Color.parseColor("#FDE68A"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
        }
        clockCard.addView(progressBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)))
        container.addView(clockCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(16)
        })

        container.addView(TextView(uiCtx).apply {
            text = AppLocale.tr(isAr, "Enter stop code", "أدخل رمز الإيقاف")
            textSize = 16.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })

        val errorLabel = TextView(uiCtx).apply {
            text = AppLocale.tr(isAr, "Incorrect code — try again", "الرمز غير صحيح — حاول مجدداً")
            textSize = 16f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#FECACA"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(8))
        }

        val isNumeric = expectedCode.isNotEmpty() && expectedCode.all { it.isDigit() }
        if (isNumeric) {
            val dotViews = ArrayList<TextView>()
            val dotsRow = LinearLayout(uiCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER
            }
            for (i in expectedCode.indices) {
                val dotBox = TextView(uiCtx).apply {
                    text = if (i < enteredCode.length) "•" else ""
                    textSize = 24f
                    setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    setTextColor(Color.parseColor("#FDE68A"))
                    gravity = Gravity.CENTER
                    val filled = i < enteredCode.length
                    background = GradientDrawable().apply {
                        setColor(if (filled) Color.argb(65, 253, 230, 138) else Color.argb(28, 255, 255, 255))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), if (filled) Color.parseColor("#FDE68A") else Color.argb(80, 255, 255, 255))
                    }
                }
                dotViews.add(dotBox)
                dotsRow.addView(dotBox, LinearLayout.LayoutParams(dp(44), dp(46)).apply {
                    setMargins(dp(5), 0, dp(5), 0)
                })
            }
            container.addView(dotsRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            })
            container.addView(errorLabel)

            fun refreshDots() {
                for (i in dotViews.indices) {
                    val filled = i < enteredCode.length
                    dotViews[i].text = if (filled) "•" else ""
                    dotViews[i].background = GradientDrawable().apply {
                        setColor(if (filled) Color.argb(65, 253, 230, 138) else Color.argb(28, 255, 255, 255))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), if (filled) Color.parseColor("#FDE68A") else Color.argb(80, 255, 255, 255))
                    }
                }
            }

            fun onDigitTap(d: String) {
                errorLabel.visibility = View.GONE
                enteredCode += d
                if (enteredCode == expectedCode) {
                    refreshDots()
                    finishAlarmAndReschedule(uiCtx, stoppedByUser = true)
                    return
                }
                if (enteredCode.length >= expectedCode.length) {
                    enteredCode = ""
                    errorLabel.visibility = View.VISIBLE
                }
                refreshDots()
            }

            val clearLbl = AppLocale.tr(isAr, "Clear", "مسح")
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf(clearLbl, "0", "⌫")
            )
            val padWrap = LinearLayout(uiCtx).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            for (r in rows) {
                val rowLayout = LinearLayout(uiCtx).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (lbl in r) {
                    val keyBtn = Button(uiCtx).apply {
                        text = lbl
                        isAllCaps = false
                        textSize = if (lbl == clearLbl) 16f else 25f
                        setTypeface(Typeface.DEFAULT_BOLD)
                        setTextColor(if (lbl == clearLbl || lbl == "⌫") Color.parseColor("#FDE68A") else Color.WHITE)
                        background = GradientDrawable().apply {
                            setColor(Color.argb(34, 255, 255, 255))
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), Color.argb(55, 255, 255, 255))
                        }
                        setOnClickListener {
                            when (lbl) {
                                clearLbl -> {
                                    enteredCode = ""
                                    errorLabel.visibility = View.GONE
                                    refreshDots()
                                }
                                "⌫" -> {
                                    if (enteredCode.isNotEmpty()) {
                                        enteredCode = enteredCode.dropLast(1)
                                    }
                                    errorLabel.visibility = View.GONE
                                    refreshDots()
                                }
                                else -> onDigitTap(lbl)
                            }
                        }
                    }
                    rowLayout.addView(keyBtn, LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    })
                }
                padWrap.addView(rowLayout)
            }
            container.addView(padWrap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        } else {
            val codeInput = EditText(uiCtx).apply {
                hint = AppLocale.tr(isAr, "Enter stop code", "أدخل رمز الإيقاف")
                setHintTextColor(Color.argb(170, 255, 255, 255))
                setTextColor(Color.WHITE)
                textSize = 18f
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                textDirection = View.TEXT_DIRECTION_LTR
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.argb(32, 255, 255, 255))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.argb(80, 255, 255, 255))
                }
            }
            val stopBtn = Button(uiCtx).apply {
                text = AppLocale.tr(isAr, "Stop Alarm", "إيقاف المنبه")
                isAllCaps = false
                textSize = 16f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(Color.parseColor("#0D5F56"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FDE68A"))
                    cornerRadius = dp(14).toFloat()
                }
                setOnClickListener {
                    if (codeInput.text.toString().trim() == expectedCode) {
                        finishAlarmAndReschedule(uiCtx, stoppedByUser = true)
                    } else {
                        codeInput.text.clear()
                        errorLabel.visibility = View.VISIBLE
                    }
                }
            }
            container.addView(codeInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
                bottomMargin = dp(8)
            })
            container.addView(errorLabel)
            container.addView(stopBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
                topMargin = dp(4)
            })
        }

        scrollView.addView(container, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        return Pair(scrollView) { sec, tot ->
            progressBar.max = tot.coerceAtLeast(1)
            progressBar.progress = sec.coerceIn(0, tot.coerceAtLeast(1))
            countdownLabel.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
        }
    }
}

class AlarmActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
        window.statusBarColor = Color.parseColor("#0D5F56")

        bindOrStartAlarm(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        bindOrStartAlarm(intent)
    }

    private fun bindOrStartAlarm(intent: Intent?) {
        val rawName = intent?.getStringExtra("prayer_name") ?: "Prayer"
        val prayerTimeStr = intent?.getStringExtra("prayer_time_str") ?: ""
        val alarmMode = intent?.getStringExtra("alarm_mode") ?: "pre"
        val reminderTitle = intent?.getStringExtra("reminder_title") ?: ""
        val reminderDetails = intent?.getStringExtra("reminder_details") ?: ""
        val remToneSel = intent?.getStringExtra("rem_tone_sel") ?: ""
        val remToneUri = intent?.getStringExtra("rem_tone_uri") ?: ""
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val leadMin = intent?.getIntExtra("lead_minutes", prefs.getInt("lead_minutes", 15))
            ?: prefs.getInt("lead_minutes", 15)
        val rawDur = intent?.getIntExtra(
            "duration_minutes",
            if (alarmMode == "reminder") prefs.getInt("rem_duration_minutes", 4) else prefs.getInt("duration_minutes", 2)
        ) ?: if (alarmMode == "reminder") prefs.getInt("rem_duration_minutes", 4) else prefs.getInt("duration_minutes", 2)

        if (!ActiveAlarmEngine.isActive()) {
            ActiveAlarmEngine.startOrUpdate(
                applicationContext,
                rawName,
                prayerTimeStr,
                alarmMode,
                leadMin,
                rawDur,
                showOverlayNow = false,
                reminderTitle = reminderTitle,
                reminderDetails = reminderDetails,
                remToneSel = remToneSel,
                remToneUri = remToneUri
            )
            val svcIntent = Intent(this, AlarmForegroundService::class.java).apply {
                action = AlarmForegroundService.ACTION_START
                putExtra("prayer_name", rawName)
                putExtra("prayer_time_str", prayerTimeStr)
                putExtra("lead_minutes", leadMin)
                putExtra("alarm_mode", alarmMode)
                putExtra("duration_minutes", rawDur)
                putExtra("reminder_title", reminderTitle)
                putExtra("reminder_details", reminderDetails)
                putExtra("rem_tone_sel", remToneSel)
                putExtra("rem_tone_uri", remToneUri)
                putExtra("already_started", true)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svcIntent)
                } else {
                    startService(svcIntent)
                }
            }
        }
        setContentView(ActiveAlarmEngine.attachActivityUi(this))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!ActiveAlarmEngine.isActive()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (ActiveAlarmEngine.activeActivity === this) {
            ActiveAlarmEngine.activeActivity = null
        }
        super.onDestroy()
    }
}
