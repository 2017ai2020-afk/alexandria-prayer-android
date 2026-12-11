package eg.alexandria.prayerlite

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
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
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class AlarmActivity : Activity() {
    private var player: MediaPlayer? = null
    private var timer: CountDownTimer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var sysWindowManager: WindowManager? = null
    private var overlayWindowView: View? = null
    private var vibrator: Vibrator? = null
    private val vibHandler = Handler(Looper.getMainLooper())
    private val stopVibrationRunnable = Runnable { stopVibrationOnly() }
    private var isDismissed = false
    private var enteredCode = ""
    private var currentAlarmMode = "pre"
    private var currentPrayerId = "Prayer"

    private fun stopVibrationOnly() {
        vibHandler.removeCallbacks(stopVibrationRunnable)
        runCatching { vibrator?.cancel() }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun attachSplashWindow(rootSplash: View) {
        if (Settings.canDrawOverlays(this)) {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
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
            }
            val added = runCatching {
                wm.addView(rootSplash, lp)
                sysWindowManager = wm
                overlayWindowView = rootSplash
            }.isSuccess
            if (added) {
                setContentView(View(this).apply { setBackgroundColor(Color.parseColor("#0D5F56")) })
                return
            }
        }
        setContentView(rootSplash)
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

        val rawName = intent.getStringExtra("prayer_name") ?: "Prayer"
        val prayerTimeStr = intent.getStringExtra("prayer_time_str") ?: ""
        val alarmMode = intent.getStringExtra("alarm_mode") ?: "pre"
        currentAlarmMode = alarmMode
        val isTest = rawName.contains("Test", ignoreCase = true)
        val cleanPrayerId = rawName.substringBefore(" ").trim()
        currentPrayerId = cleanPrayerId
        val isFri = AlexandriaSchedule.isFridayInSavedZone(this, SntpSync.exactInternetNowMs(this))
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val isAr = AppLocale.isAr(this)
        val isRtl = AppLocale.isRtlLang()
        val isArScript = isAr || AppLocale.isArScript()
        val prayerName = if (isTest) {
            AppLocale.trPrayerName(cleanPrayerId, isFri, isAr) + " (" + AppLocale.tr(isAr, "Test", "تجربة") + ")"
        } else {
            AppLocale.trPrayerName(cleanPrayerId, isFri, isAr)
        }
        val expectedCode = prefs.getString("stop_code", "1234") ?: "1234"
        val leadMin = intent.getIntExtra("lead_minutes", prefs.getInt("lead_minutes", 15))
        val rawDur = intent.getIntExtra("duration_minutes", prefs.getInt("duration_minutes", 2))
        val durationMin = if (rawDur == 4 || rawDur == 6) rawDur else 2
        val durationSec = durationMin * 60
        val ringtoneStr = prefs.getString("ringtone_uri", null)
        val selectedTone = prefs.getString("selected_tone", "medina") ?: "medina"
        val defAdhanTone = prefs.getString("default_adhan_tone", "medina") ?: "medina"
        val maxVolPct = prefs.getInt("max_volume", 85).coerceIn(20, 100)
        val gentleFade = prefs.getBoolean("gentle_fade_in", true)

        val uri: Uri? = if (alarmMode == "adhan") {
            val prayerSel = prefs.getString("adhan_sel_" + cleanPrayerId, "default") ?: "default"
            val prayerCustomStr = prefs.getString("prayer_uri_" + cleanPrayerId, null)
            val defaultAdhanStr = prefs.getString("default_adhan_uri", null)
            when {
                prayerSel == "prayer-custom" && !prayerCustomStr.isNullOrEmpty() -> Uri.parse(prayerCustomStr)
                prayerSel == "default" && defAdhanTone == "custom" && !defaultAdhanStr.isNullOrEmpty() -> Uri.parse(defaultAdhanStr)
                else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            }
        } else {
            if (selectedTone == "custom" && !ringtoneStr.isNullOrEmpty()) {
                Uri.parse(ringtoneStr)
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            }
        }

        val placeName = AppLocale.trCityName(AlexandriaSchedule.savedPlaceName(this), isAr)

        val rootBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#0D5F56"), Color.parseColor("#083D37"))
        )

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            fitsSystemWindows = true
            background = rootBg
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        if (alarmMode == "adhan") {
            container.gravity = Gravity.CENTER
            val badgeSize = dp(128)
            val logoBadge = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.argb(32, 255, 255, 255))
                    cornerRadius = dp(32).toFloat()
                    setStroke(dp(1), Color.argb(76, 255, 255, 255))
                }
                addView(ImageView(context).apply {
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

            container.addView(TextView(this).apply {
                text = prayerName
                textSize = 38f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                letterSpacing = if (isArScript) 0f else -0.02f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
            container.addView(TextView(this).apply {
                text = if (prayerTimeStr.isNotEmpty()) prayerTimeStr + " · " + placeName else placeName
                textSize = 16f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(Color.parseColor("#FDE68A"))
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(30))
            })

            val adhanTimerCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(14), dp(20), dp(14))
                background = GradientDrawable().apply {
                    setColor(Color.argb(28, 255, 255, 255))
                    cornerRadius = dp(22).toFloat()
                    setStroke(dp(1), Color.argb(64, 255, 255, 255))
                }
            }
            adhanTimerCard.addView(TextView(this).apply {
                text = AppLocale.tr(isAr, "Adhan Playing", "الأذان يصدح الآن")
                textSize = 13f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(Color.parseColor("#D1FAE5"))
                gravity = Gravity.CENTER
            })
            val adhanClockTv = TextView(this).apply {
                text = "03:00"
                textSize = 36f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, dp(8))
            }
            adhanTimerCard.addView(adhanClockTv)
            val adhanProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 180
                progress = 180
                progressTintList = ColorStateList.valueOf(Color.parseColor("#FDE68A"))
                progressBackgroundTintList = ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
            }
            adhanTimerCard.addView(adhanProgress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(7)))
            container.addView(adhanTimerCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(22)
            })

            val dismissBtn = Button(this).apply {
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
                setOnClickListener { finishAlarmAndReschedule() }
            }
            container.addView(dismissBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            scrollView.addView(container)
            attachSplashWindow(scrollView)

            val gain = maxVolPct / 100f
            startAlarmSound(uri, gain, loop = false, vibrateFirst15Sec = false)
            val adhanSec = ((player?.duration ?: 180_000) / 1000).coerceIn(10, 360)
            adhanProgress.max = adhanSec
            adhanProgress.progress = adhanSec
            adhanClockTv.text = String.format(Locale.US, "%02d:%02d", adhanSec / 60, adhanSec % 60)
            timer = object : CountDownTimer(adhanSec * 1000L, 1000L) {
                override fun onTick(msLeft: Long) {
                    val sec = (msLeft / 1000L).toInt().coerceIn(0, adhanSec)
                    adhanClockTv.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                    adhanProgress.progress = sec
                }
                override fun onFinish() = finishAlarmAndReschedule()
            }.start()
            return
        }

        // Pre-prayer Hero Splash Badge matching Dec 6 release
        val logoBadge = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(30, 255, 255, 255))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(76, 255, 255, 255))
            }
            elevation = dp(8).toFloat()
            addView(ImageView(context).apply {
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

        container.addView(TextView(this).apply {
            text = AppLocale.tr(isAr, "Prayer Times", "مواقيت الصلاة")
            textSize = 28f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = if (isArScript) 0f else -0.02f
            includeFontPadding = false
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        container.addView(TextView(this).apply {
            text = if (alarmMode == "sunrise-backup") {
                AppLocale.tr(isAr, "Wake up before sunrise", "استيقظ قبل الشروق")
            } else {
                AppLocale.tr(isAr, "Get ready to pray", "استعد للصلاة")
            }
            isAllCaps = !isArScript
            textSize = if (isArScript) 14f else 12f
            setTypeface(Typeface.DEFAULT_BOLD)
            letterSpacing = if (isArScript) 0f else 0.22f
            setTextColor(Color.parseColor("#FDE68A"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(12))
        })

        // Prayer Reminder Pill / Time Info
        val detailText = when {
            isTest -> AppLocale.tr(isAr, "Test Alarm", "منبه تجريبي") + " · " + placeName
            alarmMode == "sunrise-backup" -> AppLocale.tr(isAr, "Sunrise Backup", "منبه احتياطي للشروق") + " (" + prayerTimeStr + ")"
            else -> AppLocale.formatMinutesBeforePrayer(leadMin, prayerName, prayerTimeStr, isAr)
        }
        container.addView(TextView(this).apply {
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

        // Alarm Duration Clock Card
        val clockCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.argb(28, 255, 255, 255))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(64, 255, 255, 255))
            }
        }
        clockCard.addView(TextView(this).apply {
            text = AppLocale.tr(isAr, "AUTO-STOPS IN", "يتوقف تلقائياً خلال")
            textSize = 13f
            setTypeface(Typeface.DEFAULT_BOLD)
            letterSpacing = if (isArScript) 0f else 0.18f
            setTextColor(Color.parseColor("#D1FAE5"))
            gravity = Gravity.CENTER
        })
        val countdownLabel = TextView(this).apply {
            text = String.format(Locale.US, "%02d:%02d", durationSec / 60, durationSec % 60)
            textSize = 44f
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(10))
        }
        clockCard.addView(countdownLabel)

        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = durationSec
            progress = durationSec
            progressTintList = ColorStateList.valueOf(Color.parseColor("#FDE68A"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
        }
        clockCard.addView(progressBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)))

        container.addView(clockCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(16)
        })

        // Stop-code Prompt & Controls
        container.addView(TextView(this).apply {
            text = AppLocale.tr(isAr, "Enter stop code", "أدخل رمز الإيقاف")
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })

        val errorLabel = TextView(this).apply {
            text = AppLocale.tr(isAr, "Incorrect code — try again", "الرمز غير صحيح — حاول مجدداً")
            textSize = 13f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.parseColor("#FECACA"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(8))
        }

        val isNumeric = expectedCode.isNotEmpty() && expectedCode.all { it.isDigit() }
        if (isNumeric) {
            val dotViews = ArrayList<TextView>()
            val dotsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER
            }
            for (i in expectedCode.indices) {
                val dotBox = TextView(this).apply {
                    text = ""
                    textSize = 22f
                    setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    setTextColor(Color.parseColor("#FDE68A"))
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(Color.argb(28, 255, 255, 255))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.argb(80, 255, 255, 255))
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
                    finishAlarmAndReschedule()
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
            val padWrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            for (r in rows) {
                val rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (lbl in r) {
                    val keyBtn = Button(this).apply {
                        text = lbl
                        isAllCaps = false
                        textSize = if (lbl == clearLbl) 14f else 21f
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
            val codeInput = EditText(this).apply {
                hint = AppLocale.tr(isAr, "Enter stop code", "أدخل رمز الإيقاف")
                setHintTextColor(Color.argb(170, 255, 255, 255))
                setTextColor(Color.WHITE)
                textSize = 18f
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.argb(32, 255, 255, 255))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.argb(80, 255, 255, 255))
                }
            }
            val stopBtn = Button(this).apply {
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
                        finishAlarmAndReschedule()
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

        scrollView.addView(container)
        attachSplashWindow(scrollView)

        val targetGain = maxVolPct / 100f
        startAlarmSound(uri, if (gentleFade) targetGain * 0.15f else targetGain, loop = true, vibrateFirst15Sec = true)

        timer = object : CountDownTimer(durationSec * 1000L, 1000L) {
            override fun onTick(msLeft: Long) {
                val sec = (msLeft / 1000L).toInt().coerceIn(0, durationSec)
                countdownLabel.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                progressBar.progress = sec
                val elapsedSec = durationSec - sec
                if (elapsedSec >= 15) {
                    stopVibrationOnly()
                }
                if (gentleFade) {
                    val ramp = if (elapsedSec >= 12) 1f else (0.15f + 0.85f * (elapsedSec / 12f))
                    val gain = (targetGain * ramp).coerceIn(0.05f, 1f)
                    runCatching { player?.setVolume(gain, gain) }
                }
            }
            override fun onFinish() = finishAlarmAndReschedule(stoppedByUser = false)
        }.start()
    }

    private fun startAlarmSound(
        uri: Uri?,
        initialGain: Float,
        loop: Boolean = true,
        vibrateFirst15Sec: Boolean = false
    ) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = am
        val inCall = am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
        val focusMode = if (inCall) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
        focusRequest = AudioFocusRequest.Builder(focusMode)
            .setAudioAttributes(attrs)
            .build()
            .also { am.requestAudioFocus(it) }

        stopVibrationOnly()
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            }.getOrNull()
        } else {
            @Suppress("DEPRECATION")
            runCatching { getSystemService(Context.VIBRATOR_SERVICE) as Vibrator }.getOrNull()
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
                        val afd = assets.openFd(assetName)
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                    } else {
                        setDataSource(this@AlarmActivity, primaryUri)
                    }
                    isLooping = loop
                    if (!loop) {
                        setOnCompletionListener { runOnUiThread { finishAlarmAndReschedule(stoppedByUser = true) } }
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
                    setDataSource(this@AlarmActivity, defaultUri)
                    isLooping = loop
                    if (!loop) {
                        setOnCompletionListener { runOnUiThread { finishAlarmAndReschedule(stoppedByUser = true) } }
                    }
                    prepare()
                    setVolume(initialGain, initialGain)
                    start()
                }
            }
        }
    }

    private fun removeSplashWindow() {
        overlayWindowView?.let { v ->
            runCatching { sysWindowManager?.removeViewImmediate(v) }
        }
        overlayWindowView = null
    }

    private fun finishAlarmAndReschedule(stoppedByUser: Boolean = true) {
        if (isDismissed) return
        isDismissed = true
        timer?.cancel()
        stopVibrationOnly()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        removeSplashWindow()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(700)
        val nowMs = SntpSync.exactInternetNowMs(this)
        if (currentAlarmMode == "pre" && currentPrayerId.equals("Fajr", ignoreCase = true)) {
            AlexandriaSchedule.setSunriseBackupArmedToday(this, nowMs, !stoppedByUser)
        } else if (currentAlarmMode == "sunrise-backup") {
            AlexandriaSchedule.setSunriseBackupArmedToday(this, nowMs, false)
        }
        AlarmScheduler.scheduleNext(this)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isDismissed) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        timer?.cancel()
        stopVibrationOnly()
        runCatching { player?.release() }
        removeSplashWindow()
        super.onDestroy()
    }
}
