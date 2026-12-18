package eg.alexandria.prayerlite

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.Dialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

class MainActivity : Activity(), SensorEventListener {
    private var darkMode = false
    private var appLang = "en"
    private var activeSection = "schedule" // schedule | alarm | quran | qibla | calendar | holidaysList
    private var scheduleSubView = "today" // today | week
    private var activeBottomSheet: Dialog? = null
    private var lastPermSig = ""
    private var pendingPermWizardAfterNotif = false

    private fun isAr(): Boolean = appLang == "ar"
    private fun isRtl(): Boolean = AppLocale.isRtlLang(appLang)
    private fun isArScript(): Boolean = AppLocale.isArScript(appLang)

    private fun switchLanguage(newLang: String) {
        val norm = AppLocale.normalizeLang(newLang)
        appLang = norm
        AppLocale.setLangCommit(this, norm)
        AlarmScheduler.scheduleNext(this)
        AlarmScheduler.scheduleNextReminder(this)
        activeBottomSheet?.dismiss()
        activeBottomSheet = null
        AppLocale.skipNextSplash = false
        val restartIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(restartIntent)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
    }

    private var pendingRingtoneSlot = "pre-prayer"
    private var playingPreviewKey: String? = null
    private var customRingtoneCallback: ((String, String) -> Unit)? = null

    fun openRingtonePickerWithCallback(cb: (String, String) -> Unit) {
        customRingtoneCallback = cb
        pendingRingtoneSlot = "callback"
        chooseRingtone()
    }

    private var sensorManager: SensorManager? = null
    private var qiblaCompassWanted = false
    private var sensorsRegistered = false
    private var accelReading = FloatArray(3)
    private var magReading = FloatArray(3)
    private val compassRotMatrix = FloatArray(9)
    private val compassOrientation = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false
    private var smoothedHeading = 0f
    private var lastCompassEmitMs = 0L
    private var lastCompassUiHeading = -999f
    private var compassLowAcc = false
    private var compassAvailable = true

    private var cachedDeclinationKey = ""
    private var cachedDeclinationDeg = 0f
    private var cachedQiblaMetaKey = ""
    private var cachedQiblaDegVal: Float? = null
    private var cachedQiblaLat = 0f
    private var cachedQiblaLng = 0f
    private var hasCachedQiblaCoords = false

    private var locationManager: LocationManager? = null
    private var activeGpsListener: LocationListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var gpsTimeoutRunnable: Runnable? = null
    private var pendingGpsPermCity: String? = null
    private var pendingGpsSettingsCity: String? = null
    private var gpsLocating = false

    private var quranController: QuranReaderController? = null
    private var calendarController: HolidayCalendarController? = null
    private var holidaysListController: HolidaysFestivalsListController? = null

    private lateinit var rootFrame: FrameLayout
    private lateinit var rootScaffold: LinearLayout
    private lateinit var contentScroll: ScrollView
    private lateinit var contentContainer: LinearLayout
    private lateinit var quranHost: FrameLayout
    private lateinit var bottomNavBar: LinearLayout
    private var splashOverlay: LinearLayout? = null
    private var splashShowing = true

    // Live Schedule dynamic view references updated every 1s
    private var heroDateMetaTv: TextView? = null
    private var clockDigitsTv: TextView? = null
    private var clockPeriodTv: TextView? = null
    private var clockMetaTv: TextView? = null
    private var countdownSubTv: TextView? = null
    private var countdownDigitsTv: TextView? = null
    private var countdownAdhanTv: TextView? = null
    private var countdownRingView: CountdownRingView? = null
    private var sunriseBadgeTv: TextView? = null
    private var sunriseSubTv: TextView? = null
    private var dhuhrTitleTv: TextView? = null
    private var dhuhrArTv: TextView? = null
    private var scheduleListCard: LinearLayout? = null

    // Schedule ticker caches to avoid per-second allocations & JSON reparses
    private var cachedFmtKey = ""
    private var cachedClockFmt: SimpleDateFormat? = null
    private var cachedAmPmFmt: SimpleDateFormat? = null
    private var cachedDateShortFmt: SimpleDateFormat? = null
    private var cachedMinuteKey = -1L
    private var cachedDateMetaStr = ""
    private var cachedIsFri = false
    private var cachedSrArmed = false
    private var cachedSyncLineStr = ""
    private var cachedNextTarget: PrayerTarget? = null
    private var cachedLeadMin = 15
    private var scheduleCacheDirty = true

    // Live Qibla dynamic view references
    private var qiblaCompassView: QiblaCompassView? = null
    private var qiblaHeadingTv: TextView? = null
    private var qiblaGuidanceTv: TextView? = null
    private var qiblaSensorNoteTv: TextView? = null
    private var qiblaErrorTv: TextView? = null

    private var lastSyncedInfo: SntpSync.SyncInfo? = null
    private val tickRunnable = object : Runnable {
        override fun run() {
            if (activeSection == "schedule") {
                updateLiveScheduleViews()
            }
            val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
            val delayMs = (1000L - (nowMs % 1000L)).coerceIn(150L, 1000L)
            mainHandler.postDelayed(this, delayMs)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        darkMode = settings.getBoolean("dark_mode", false)
        appLang = AppLocale.syncLang(this)
        Locale.setDefault(AppLocale.localeFor(appLang))
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        NativeHolidays.init(this)
        if (!settings.getBoolean("builtin_mp3_defaults_v1", false)) {
            settings.edit().apply {
                if (settings.getString("ringtone_uri", null).isNullOrEmpty()) {
                    putString("ringtone_uri", "asset://default_alarm.mp3")
                    putString("ringtone_name", "Wake-Up Eastern Instrumental (Free CC0).mp3")
                    putString("selected_tone", "custom")
                }
                if (settings.getString("default_adhan_uri", null).isNullOrEmpty()) {
                    putString("default_adhan_uri", "asset://default_adhan.mp3")
                    putString("default_adhan_name", "Full Adhan (Free CC0).mp3")
                    putString("default_adhan_tone", "custom")
                }
                putBoolean("builtin_mp3_defaults_v1", true)
            }.apply()
        }

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        quranController = QuranReaderController(this) {
            switchSection("schedule")
        }
        calendarController = HolidayCalendarController(this) {
            switchSection("schedule")
        }
        holidaysListController = HolidaysFestivalsListController(this) {
            switchSection("schedule")
        }

        ensureAndroidPermissions()
        lastSyncedInfo = SntpSync.currentSyncInfo(this)

        rootFrame = FrameLayout(this).apply {
            fitsSystemWindows = true
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val ins = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(ins.left, ins.top, ins.right, ins.bottom)
                    WindowInsets.CONSUMED
                } else {
                    @Suppress("DEPRECATION")
                    val cut = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) insets.displayCutout else null
                    @Suppress("DEPRECATION")
                    val l = maxOf(insets.systemWindowInsetLeft, cut?.safeInsetLeft ?: 0)
                    @Suppress("DEPRECATION")
                    val t = maxOf(insets.systemWindowInsetTop, cut?.safeInsetTop ?: 0)
                    @Suppress("DEPRECATION")
                    val r = maxOf(insets.systemWindowInsetRight, cut?.safeInsetRight ?: 0)
                    @Suppress("DEPRECATION")
                    val b = maxOf(insets.systemWindowInsetBottom, cut?.safeInsetBottom ?: 0)
                    v.setPadding(l, t, r, b)
                    @Suppress("DEPRECATION")
                    insets.consumeSystemWindowInsets()
                }
            }
        }
        rootScaffold = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        rootFrame.addView(rootScaffold, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val skipSplash = savedInstanceState != null || AppLocale.skipNextSplash
        AppLocale.skipNextSplash = false
        if (!skipSplash) {
            val splash = buildStartupSplashView()
            splashOverlay = splash
            rootFrame.addView(splash, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            splashShowing = true
        } else {
            splashOverlay = null
            splashShowing = false
        }

        setContentView(rootFrame)
        rebuildAllUi()

        if (!skipSplash) {
            mainHandler.postDelayed({
                dismissStartupSplash()
            }, 3000L)
        }

        thread(start = true) {
            runCatching {
                val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
                AlexandriaSchedule.ensureDefaultSchedule(this@MainActivity, nowMs)
                AlarmScheduler.scheduleNext(this@MainActivity)
            }
        }

        mainHandler.postDelayed({
            thread(start = true) {
                runCatching {
                    val wifiOnly = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                        .getBoolean("wifi_only", true)
                    if (isOnWifi() || !wifiOnly) {
                        val info = if (SntpSync.needsWeeklySync(this@MainActivity)) {
                            SntpSync.syncNowWithInfo(this@MainActivity)
                        } else {
                            SntpSync.currentSyncInfo(this@MainActivity)
                        }
                        AlexandriaSchedule.syncWeek(this@MainActivity, info.utcMs, null, false)
                        lastSyncedInfo = info
                        val calPlace = AlexandriaSchedule.savedPlaceName(this@MainActivity)
                        val calTz = AlexandriaSchedule.savedTimezone(this@MainActivity)
                        val calCc = NativeHolidays.countryCode(calPlace, calTz)
                        val calDk = AlexandriaSchedule.todayDateKey(this@MainActivity, info.utcMs)
                        val calParts = calDk.split("-")
                        val calHijri = if (calParts.size == 3) {
                            NativeHolidays.hijriPartsForYmd(
                                calParts[0].toInt(),
                                calParts[1].toInt(),
                                calParts[2].toInt(),
                                false,
                                calCc
                            )
                        } else null
                        val maghribMs = AlexandriaSchedule.prayerTimestampForDate(this@MainActivity, calDk, "Maghrib")
                        val afterMaghribDay29 = (calHijri?.day == 29) && (maghribMs != null && info.utcMs >= maghribMs)
                        if (afterMaghribDay29 || calHijri?.day != 29) {
                            NativeHolidays.syncCalendarAndMoonNow(
                                this@MainActivity,
                                calCc,
                                calDk,
                                force = afterMaghribDay29
                            )
                        }
                        AlarmScheduler.scheduleNext(this@MainActivity)
                        scheduleCacheDirty = true
                        runOnUiThread { rebuildSectionBody() }
                    }
                }
            }
        }, if (skipSplash) 0L else 3200L)
    }

    private fun buildStartupSplashView(): LinearLayout {
        val emerald = Color.parseColor("#0D5F56")
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(emerald)
            setPadding(dp(this@MainActivity, 24), dp(this@MainActivity, 24), dp(this@MainActivity, 24), dp(this@MainActivity, 24))
            isClickable = true
            isFocusable = true
        }

        val logoCard = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            alpha = 0f
            scaleX = 0.92f
            scaleY = 0.92f
            background = roundBox(
                this@MainActivity,
                Color.argb(26, 255, 255, 255),
                36,
                Color.argb(72, 255, 255, 255),
                1
            )
            elevation = dpf(this@MainActivity, 10f)
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_launcher)
                scaleType = ImageView.ScaleType.FIT_CENTER
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dpf(this@MainActivity, 26f))
                    }
                }
            }, LinearLayout.LayoutParams(dp(this@MainActivity, 132), dp(this@MainActivity, 132)))
        }
        overlay.addView(logoCard, LinearLayout.LayoutParams(dp(this@MainActivity, 168), dp(this@MainActivity, 168)).apply {
            bottomMargin = dp(this@MainActivity, 28)
        })

        val ar = isAr()
        val arScript = isArScript()
        val titleTv = TextView(this).apply {
            text = AppLocale.tr(ar, "Prayer Times", "مواقيت الصلاة")
            textSize = 40f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = if (arScript) 0f else -0.02f
            gravity = Gravity.CENTER
            alpha = 0f
            translationY = dpf(this@MainActivity, 8f)
        }
        overlay.addView(titleTv)

        val taglineTv = TextView(this).apply {
            text = ""
            textSize = 22f
            setTextColor(Color.parseColor("#FDE68A"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = if (arScript) 0f else 0.08f
            gravity = Gravity.CENTER
            minimumHeight = dp(this@MainActivity, 36)
            setPadding(0, dp(this@MainActivity, 12), 0, 0)
        }
        overlay.addView(taglineTv)

        overlay.post {
            logoCard.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(950L).start()
        }
        mainHandler.postDelayed({
            if (splashShowing) {
                titleTv.animate().alpha(1f).translationY(0f).setDuration(700L).start()
            }
        }, 700L)

        val fullTagline = AppLocale.tr(ar, "Get ready to pray", "استعد للصلاة")
        var typedIdx = 0
        val typeNext = object : Runnable {
            override fun run() {
                if (!splashShowing) return
                if (typedIdx < fullTagline.length) {
                    typedIdx += 1
                    taglineTv.text = fullTagline.substring(0, typedIdx)
                    mainHandler.postDelayed(this, 50L)
                }
            }
        }
        mainHandler.postDelayed(typeNext, 1450L)

        return overlay
    }

    private fun dismissStartupSplash() {
        val overlay = splashOverlay ?: run {
            splashShowing = false
            updateStatusBarStyle()
            return
        }
        overlay.animate()
            .alpha(0f)
            .setDuration(450L)
            .withEndAction {
                splashShowing = false
                splashOverlay = null
                rootFrame.removeView(overlay)
                updateStatusBarStyle()
            }
            .start()
    }

    @Suppress("DEPRECATION")
    private fun updateStatusBarStyle() {
        val pal = appPalette(darkMode)
        val decor = window.decorView
        when {
            splashShowing -> {
                window.statusBarColor = Color.parseColor("#0D5F56")
                decor.systemUiVisibility = decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
            activeSection == "quran" -> {
                window.statusBarColor = Color.parseColor("#0F172A")
                decor.systemUiVisibility = decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
            darkMode -> {
                window.statusBarColor = pal.card
                decor.systemUiVisibility = decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
            else -> {
                window.statusBarColor = pal.card
                decor.systemUiVisibility = decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }
    }

    override fun onResume() {
        super.onResume()
        scheduleCacheDirty = true
        cachedQiblaMetaKey = ""
        lastCompassUiHeading = -999f
        val curSig = permissionSignature()
        if (lastPermSig.isNotEmpty() && curSig != lastPermSig) {
            lastPermSig = curSig
            AlarmScheduler.scheduleNext(this)
            AlarmScheduler.scheduleNextReminder(this)
            rebuildSectionBody()
        } else {
            lastPermSig = curSig
        }
        mainHandler.removeCallbacks(tickRunnable)
        mainHandler.post(tickRunnable)
        if (qiblaCompassWanted) startCompassSensors()

        val waitingCity = pendingGpsSettingsCity
        if (waitingCity != null) {
            pendingGpsSettingsCity = null
            if (locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
            ) {
                startSingleGpsFix(waitingCity)
            } else {
                showQiblaError(AppLocale.tr(isAr(), "GPS off. Turn GPS on to set Qibla.", "GPS مغلق. فعّل الموقع لتحديد القبلة."))
            }
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(tickRunnable)
        stopCompassSensors()
        cancelActiveGps()
        TonePreviewPlayer.stop()
        playingPreviewKey = null
        super.onPause()
    }

    private fun switchSection(target: String) {
        if (activeSection != target) {
            TonePreviewPlayer.stop()
            playingPreviewKey = null
        }
        activeBottomSheet?.dismiss()
        activeBottomSheet = null
        activeSection = target
        if (target != "quran") {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        qiblaCompassWanted = (target == "qibla")
        if (qiblaCompassWanted) startCompassSensors() else stopCompassSensors()
        rebuildAllUi()
    }

    private fun showInfoSheet(title: String, bodyText: String) {
        activeBottomSheet?.dismiss()
        val pal = appPalette(darkMode)
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val ar = isAr()
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(this@MainActivity, 18), dp(this@MainActivity, 12), dp(this@MainActivity, 18), dp(this@MainActivity, 20))
            background = roundBox(this@MainActivity, pal.card, 16, pal.border, 1)
        }
        val handle = View(this).apply {
            background = roundBox(this@MainActivity, pal.border, 4)
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(this@MainActivity, 14)
        })
        sheet.addView(makeLabel(this, title, 18f, pal.text, bold = true))
        sheet.addView(makeLabel(this, bodyText, 15f, pal.subText).apply {
            setLineSpacing(0f, 1.25f)
            setPadding(0, dp(this@MainActivity, 8), 0, dp(this@MainActivity, 16))
        })

        val closeBtn = makeLabel(this, AppLocale.tr(ar, "Got it", "حسناً"), 16f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.teal, 12)
            setOnClickListener { dialog.dismiss() }
        }
        sheet.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 46)))

        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        activeBottomSheet = dialog
        dialog.show()
    }

    private fun openQuickMenuSheet() {
        activeBottomSheet?.dismiss()
        val pal = appPalette(darkMode)
        val ar = isAr()
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 12), dp(this@MainActivity, 16), dp(this@MainActivity, 18))
            background = roundBox(this@MainActivity, pal.card, 16, pal.border, 1)
        }
        val handle = View(this).apply {
            background = roundBox(this@MainActivity, pal.border, 4)
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(this@MainActivity, 12)
        })
        sheet.addView(makeLabel(this, AppLocale.tr(ar, "Options", "الخيارات"), 18f, pal.text, bold = true).apply {
            setPadding(dp(this@MainActivity, 4), 0, dp(this@MainActivity, 4), dp(this@MainActivity, 10))
        })

        fun addSheetOption(iconName: String, title: String, subtitle: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
                background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            }
            val iconBox = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.tealSoft, 10, pal.tealBorder, 1)
                addView(VectorIconView(this@MainActivity, iconName, pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)))
            }
            row.addView(iconBox, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
                marginEnd = dp(this@MainActivity, 12)
            })
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(makeLabel(this, title, 15.5f, pal.text, bold = true))
            col.addView(makeLabel(this, subtitle, 14f, pal.mutedText).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col)
            row.addView(VectorIconView(this, if (ar) "chevron_left" else "chevron_right", pal.mutedText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)))
            sheet.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 8)
            })
        }

        addSheetOption("bell", AppLocale.tr(ar, "Alarm & Tone", "المنبه والنغمة"), AppLocale.tr(ar, "Timing, stop code, chimes", "الموعد ورمز الإيقاف والنغمات")) {
            switchSection("alarm")
        }
        addSheetOption("sparkles", AppLocale.tr(ar, "Holiday and Festival", "العطلات والمناسبات"), AppLocale.tr(ar, "Next 3 months holidays, vacations & AI updates", "العطلات الرسمية والمناسبات خلال ٣ أشهر")) {
            switchSection("holidaysList")
        }
        addSheetOption("refresh", AppLocale.tr(ar, "Sync Clock", "مزامنة الساعة"), AppLocale.tr(ar, "Update exact internet time", "تحديث التوقيت الذري عبر الإنترنت")) {
            syncTimeManually()
        }
        addSheetOption(
            "globe",
            AppLocale.tr(ar, "Language / اللغة", "اللغة / Language"),
            AppLocale.nativeLabelFor(appLang) + " · " + AppLocale.tr(ar, "Choose Language", "اختيار اللغة")
        ) {
            openLanguageSelectionDialog()
        }

        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        activeBottomSheet = dialog
        dialog.show()
    }

    private fun openLanguageSelectionDialog() {
        activeBottomSheet?.dismiss()
        val pal = appPalette(darkMode)
        val ar = isAr()
        var draftLang = appLang

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val modal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 16), dp(this@MainActivity, 16), dp(this@MainActivity, 16))
            background = roundBox(this@MainActivity, pal.card, 18, pal.border, 1)
        }

        // Header: Globe badge + Choose Language + Restart Hint + Close X
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(this@MainActivity, 10))
        }
        val globeBadge = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.tealSoft, 11, pal.tealBorder, 1)
            addView(VectorIconView(this@MainActivity, "globe", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 19), dp(this@MainActivity, 19)))
        }
        hdr.addView(globeBadge, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
            marginEnd = dp(this@MainActivity, 10)
        })
        val hdrTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        }
        hdrTextCol.addView(makeLabel(this, AppLocale.tr(ar, "Choose Language", "اختيار اللغة"), 17.5f, pal.text, bold = true))
        hdrTextCol.addView(makeLabel(this, AppLocale.tr(ar, "The app will restart in the selected language", "سيعاد تشغيل التطبيق باللغة المحددة"), 13f, pal.mutedText))
        hdr.addView(hdrTextCol)
        val xBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.cardAlt, 10, pal.border, 1)
            setOnClickListener { dialog.dismiss() }
            addView(VectorIconView(this@MainActivity, "close", pal.mutedText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)))
        }
        hdr.addView(xBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 34), dp(this@MainActivity, 34)))
        modal.addView(hdr)
        modal.addView(dividerLine(this, pal.borderLight, 0, 12))

        val gridHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val gridScroll = ScrollView(this).apply {
            addView(gridHost)
        }

        fun renderLangGrid() {
            gridHost.removeAllViews()
            for ((rIdx, pair) in AppLocale.SUPPORTED_LANGS.chunked(2).withIndex()) {
                val gRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                pair.forEachIndexed { cIdx, (lCode, lNative) ->
                    val isSel = (draftLang == lCode)
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(this@MainActivity, 11), dp(this@MainActivity, 10), dp(this@MainActivity, 11), dp(this@MainActivity, 10))
                        background = roundBox(
                            this@MainActivity,
                            if (isSel) pal.tealSoft else pal.cardAlt,
                            12,
                            if (isSel) pal.teal else pal.border,
                            if (isSel) 2 else 1
                        )
                        setOnClickListener {
                            draftLang = lCode
                            renderLangGrid()
                        }
                    }
                    val txtCol = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = dp(this@MainActivity, 8)
                        }
                    }
                    txtCol.addView(makeLabel(this, lNative, 15.5f, if (isSel) pal.tealHeading else pal.text, bold = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    txtCol.addView(makeLabel(this, AppLocale.SUPPORTED_LANG_SUBTITLES[lCode] ?: lNative, 13f, pal.mutedText).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    card.addView(txtCol)

                    val chkCircle = LinearLayout(this).apply {
                        gravity = Gravity.CENTER
                        background = circleBox(
                            this@MainActivity,
                            if (isSel) pal.teal else pal.card,
                            if (isSel) pal.teal else pal.border,
                            1
                        )
                        if (isSel) {
                            addView(VectorIconView(this@MainActivity, "check", Color.WHITE, 2.4f), LinearLayout.LayoutParams(dp(this@MainActivity, 12), dp(this@MainActivity, 12)))
                        }
                    }
                    card.addView(chkCircle, LinearLayout.LayoutParams(dp(this@MainActivity, 22), dp(this@MainActivity, 22)))

                    gRow.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (cIdx == 0) marginEnd = dp(this@MainActivity, 8)
                    })
                }
                gridHost.addView(gRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (rIdx < 3) bottomMargin = dp(this@MainActivity, 8)
                })
            }
        }
        renderLangGrid()
        modal.addView(gridScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        modal.addView(dividerLine(this, pal.borderLight, 12, 12))

        // Footer: Close + Apply buttons
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val closeBtn = makeLabel(this, AppLocale.tr(ar, "Close", "إغلاق"), 15f, pal.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(this@MainActivity, 16), 0, dp(this@MainActivity, 16), 0)
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            setOnClickListener { dialog.dismiss() }
        }
        footer.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 44)).apply {
            marginEnd = dp(this@MainActivity, 8)
        })

        val applyBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(this@MainActivity, 20), 0, dp(this@MainActivity, 20), 0)
            background = roundBox(this@MainActivity, pal.teal, 12)
            setOnClickListener {
                dialog.dismiss()
                if (draftLang != appLang) {
                    switchLanguage(draftLang)
                }
            }
            addView(VectorIconView(this@MainActivity, "check", Color.WHITE, 2.3f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply {
                marginEnd = dp(this@MainActivity, 6)
            })
            addView(makeLabel(this@MainActivity, AppLocale.tr(ar, "Apply", "تطبيق"), 16f, Color.WHITE, bold = true))
        }
        footer.addView(applyBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 44)))
        modal.addView(footer)

        dialog.setContentView(modal)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            val w = (resources.displayMetrics.widthPixels * 0.94f).toInt()
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        activeBottomSheet = dialog
        dialog.show()
    }

    private fun makeHelpBtn(pal: AppPalette, title: String, detail: String): LinearLayout =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.cardAlt, 10, pal.border, 1)
            setOnClickListener { showInfoSheet(title, detail) }
            addView(
                VectorIconView(this@MainActivity, "help", pal.mutedText, 1.9f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16))
            )
        }

    private fun rebuildAllUi() {
        val ar = isAr()
        val arScript = isArScript()
        val dirMode = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        window.decorView.layoutDirection = dirMode
        val pal = appPalette(darkMode)
        updateStatusBarStyle()
        rootScaffold.removeAllViews()
        rootScaffold.layoutDirection = dirMode
        rootScaffold.setBackgroundColor(pal.bg)

        val isQuran = (activeSection == "quran")

        // Header with 48dp Rounded Mosque Logo + Stacked Bold Title matching Web Display Font
        if (!isQuran) {
            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 8), dp(this@MainActivity, 12), dp(this@MainActivity, 8))
                setBackgroundColor(pal.card)
            }

            // Start: Day View -> Sun icon | Night Mode -> Moon icon
            val themeBtn = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
                setOnClickListener {
                    darkMode = !darkMode
                    getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                        .edit().putBoolean("dark_mode", darkMode).apply()
                    rebuildAllUi()
                }
                addView(
                    VectorIconView(
                        this@MainActivity,
                        if (darkMode) "moon" else "sun",
                        if (darkMode) Color.parseColor("#FCD34D") else Color.parseColor("#D97706"),
                        2.0f,
                        if (darkMode) Color.argb(65, 252, 211, 77) else Color.argb(45, 217, 119, 6)
                    ),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20))
                )
            }
            topBar.addView(themeBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 40), dp(this@MainActivity, 40)))

            // Center: 48dp Rounded Mosque Logo + Stacked Brand Title & Subtitle equal to logo height
            val brandWrap = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { switchSection("schedule") }
            }
            val logoWrap = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, Color.parseColor("#0D5F56"), 14, pal.tealBorder, 1)
                elevation = dpf(this@MainActivity, 2f)
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_launcher)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, dpf(this@MainActivity, 13f))
                        }
                    }
                }, LinearLayout.LayoutParams(dp(this@MainActivity, 48), dp(this@MainActivity, 48)))
            }
            brandWrap.addView(logoWrap, LinearLayout.LayoutParams(dp(this@MainActivity, 48), dp(this@MainActivity, 48)).apply {
                marginEnd = dp(this@MainActivity, 12)
            })

            val textStack = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(this@MainActivity, 48)
            }
            textStack.addView(TextView(this).apply {
                text = AppLocale.tr(ar, "Prayer Times", "مواقيت الصلاة")
                textSize = 21f
                setTextColor(pal.text)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                letterSpacing = if (arScript) 0f else -0.02f
                includeFontPadding = false
                setLineSpacing(0f, 1.0f)
            })
            textStack.addView(TextView(this).apply {
                text = AppLocale.tr(ar, "Get ready to pray", "استعد للصلاة")
                isAllCaps = !arScript
                val curFs = resources.configuration.fontScale.coerceAtLeast(1f)
                val subSp = if (arScript) 13.5f else 11.5f
                textSize = if (curFs > 1.15f) subSp * (1.15f / curFs) else subSp
                setTextColor(pal.tealText)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                letterSpacing = if (arScript) 0f else 0.11f
                includeFontPadding = false
                setLineSpacing(0f, 1.0f)
                setPadding(0, dp(this@MainActivity, 4), 0, 0)
            })
            brandWrap.addView(textStack)
            topBar.addView(brandWrap)

            // End: Settings Gear Icon -> Bottom Sheet Menu
            val gearBox = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(
                    this@MainActivity,
                    if (activeSection == "alarm" || activeSection == "calendar" || activeSection == "holidaysList") pal.tealSoft else pal.cardAlt,
                    12,
                    if (activeSection == "alarm" || activeSection == "calendar" || activeSection == "holidaysList") pal.tealBorder else pal.border,
                    1
                )
                setOnClickListener { openQuickMenuSheet() }
                addView(
                    VectorIconView(this@MainActivity, "settings", pal.tealText, 1.9f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20))
                )
            }
            topBar.addView(gearBox, LinearLayout.LayoutParams(dp(this@MainActivity, 40), dp(this@MainActivity, 40)))

            rootScaffold.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 64)))
            rootScaffold.addView(dividerLine(this, pal.border))
        }

        // Scrollable Body Containers
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = dirMode
            setPadding(0, dp(this@MainActivity, 4), 0, 0)
        }
        contentScroll = ScrollView(this).apply {
            isFillViewport = true
            visibility = if (isQuran) View.GONE else View.VISIBLE
            addView(contentContainer, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        quranHost = FrameLayout(this).apply {
            visibility = if (isQuran) View.VISIBLE else View.GONE
        }

        rootScaffold.addView(contentScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            if (isQuran) 0f else 1f
        ))
        rootScaffold.addView(quranHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            if (isQuran) 1f else 0f
        ))

        // Clean Flat 56dp 3-Tab Bottom Navigation Bar
        if (!isQuran) {
            rootScaffold.addView(dividerLine(this, pal.border))
            bottomNavBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(pal.navBg)
            }
            val tabs = listOf(
                Triple("schedule", AppLocale.tr(ar, "Schedule", "المواقيت"), "calendar"),
                Triple("quran", AppLocale.tr(ar, "Quran", "القرآن"), "book"),
                Triple("qibla", AppLocale.tr(ar, "Qibla", "القبلة"), "compass")
            )
            for ((id, label, iconName) in tabs) {
                val active = (activeSection == id)
                val tint = if (active) pal.tealText else pal.mutedText
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setOnClickListener { switchSection(id) }
                    addView(
                        VectorIconView(this@MainActivity, iconName, tint, 2.0f),
                        LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20))
                    )
                    addView(makeLabel(this@MainActivity, label, 13f, tint, medium = !active, bold = active, maxFontScale = 1.15f).apply {
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        setPadding(0, dp(this@MainActivity, 3), 0, 0)
                    })
                }
                bottomNavBar.addView(item, LinearLayout.LayoutParams(0, dp(this@MainActivity, 56), 1f))
            }
            rootScaffold.addView(bottomNavBar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(this@MainActivity, 56)
            ))
        }

        rebuildSectionBody()
    }

    private fun rebuildSectionBody() {
        contentContainer.removeAllViews()
        quranHost.removeAllViews()
        heroDateMetaTv = null
        clockDigitsTv = null
        clockPeriodTv = null
        clockMetaTv = null
        countdownSubTv = null
        countdownDigitsTv = null
        countdownAdhanTv = null
        countdownRingView = null
        sunriseBadgeTv = null
        sunriseSubTv = null
        dhuhrTitleTv = null
        dhuhrArTv = null
        scheduleListCard = null
        qiblaCompassView = null
        qiblaHeadingTv = null
        qiblaGuidanceTv = null
        qiblaSensorNoteTv = null
        qiblaErrorTv = null

        val pal = appPalette(darkMode)
        when (activeSection) {
            "alarm" -> buildAlarmSettingsUi(pal)
            "quran" -> quranHost.addView(
                quranController!!.createView(pal),
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
            "qibla" -> buildQiblaUi(pal)
            "calendar" -> {
                val nowMs = SntpSync.exactInternetNowMs(this)
                contentContainer.addView(
                    calendarController!!.createView(
                        pal,
                        nowMs,
                        AlexandriaSchedule.savedPlaceName(this),
                        AlexandriaSchedule.savedTimezone(this)
                    ),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
            }
            "holidaysList" -> {
                val nowMs = SntpSync.exactInternetNowMs(this)
                contentContainer.addView(
                    holidaysListController!!.createView(
                        pal,
                        nowMs,
                        AlexandriaSchedule.savedPlaceName(this),
                        AlexandriaSchedule.savedTimezone(this)
                    ),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
            }
            else -> buildScheduleUi(pal)
        }
    }

    private fun buildScheduleUi(pal: AppPalette) {
        scheduleCacheDirty = true
        val ar = isAr()
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 8), dp(this@MainActivity, 6), dp(this@MainActivity, 8), dp(this@MainActivity, 12))
        }
        addPermissionBannerIfNeeded(wrap, pal)

        val nowMs = SntpSync.exactInternetNowMs(this)
        val place = AlexandriaSchedule.savedPlaceName(this)
        val tzId = AlexandriaSchedule.savedTimezone(this)
        val tz = TimeZone.getTimeZone(tzId)
        val isDefaultPlace = place.lowercase(Locale.US).contains("alexandria")

        // ============================================================
        // CARD 1: Countdown & Internet Clock (14dp corners, 12dp pad)
        // ============================================================
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
            background = roundBox(this@MainActivity, pal.card, 14, pal.border, 1)
        }

        // Top Row: Short Date | Calendar icon | Sync chip
        val heroTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
        }
        val dateShortFmt = SimpleDateFormat("EEE, MMM d", AppLocale.localeFor(appLang)).apply { timeZone = tz }
        val shortPlace = AppLocale.trCityName(place, ar).substringBefore(",").substringBefore("،").trim().ifEmpty { place }
        val dmTv = makeLabel(
            this,
            dateShortFmt.format(Date(nowMs)),
            15.5f,
            pal.tealText,
            bold = true,
            maxFontScale = 1.25f
        ).apply {
            maxLines = 2
            setLineSpacing(0f, 1.15f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (ar) {
                    marginStart = dp(this@MainActivity, 6)
                } else {
                    marginEnd = dp(this@MainActivity, 6)
                }
            }
        }.also { heroDateMetaTv = it }
        heroTopRow.addView(dmTv)

        val calBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.tealSoft, 10, pal.tealBorder, 1)
            setOnClickListener { switchSection("calendar") }
            addView(
                VectorIconView(this@MainActivity, "calendar", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18))
            )
        }
        heroTopRow.addView(calBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
            if (ar) {
                marginStart = dp(this@MainActivity, 6)
            } else {
                marginEnd = dp(this@MainActivity, 6)
            }
        })

        val syncBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 10), 0, dp(this@MainActivity, 10), 0)
            background = roundBox(this@MainActivity, pal.cardAlt, 10, pal.border, 1)
            setOnClickListener { syncTimeManually() }
            addView(
                VectorIconView(this@MainActivity, "refresh", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply {
                    if (ar) {
                        marginStart = dp(this@MainActivity, 5)
                    } else {
                        marginEnd = dp(this@MainActivity, 5)
                    }
                }
            )
            addView(makeLabel(this@MainActivity, AppLocale.tr(ar, "Sync Clock", "ضبط الساعة"), 15f, pal.text, medium = true))
        }
        heroTopRow.addView(syncBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)))
        heroCard.addView(heroTopRow)

        // Compact Place Search Row
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(this@MainActivity, 8), dp(this@MainActivity, 8), dp(this@MainActivity, 8), dp(this@MainActivity, 8))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
        }
        val inputShell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 10), 0, dp(this@MainActivity, 4), 0)
            background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(this@MainActivity, 44), 1f).apply {
                if (ar) {
                    marginStart = dp(this@MainActivity, 6)
                } else {
                    marginEnd = dp(this@MainActivity, 6)
                }
            }
            addView(
                VectorIconView(this@MainActivity, "mappin", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply {
                    if (ar) {
                        marginStart = dp(this@MainActivity, 6)
                    } else {
                        marginEnd = dp(this@MainActivity, 6)
                    }
                }
            )
        }
        val placeInput = EditText(this).apply {
            hint = AppLocale.tr(ar, "City or place", "المدينة أو الموقع")
            setText(AppLocale.trCityName(place, ar))
            textSize = 16f
            setTextColor(pal.text)
            setHintTextColor(pal.mutedText)
            setBackgroundColor(Color.TRANSPARENT)
            setSingleLine(true)
            setSelectAllOnFocus(true)
            layoutParams = LinearLayout.LayoutParams(0, dp(this@MainActivity, 42), 1f)
        }
        val clearPlaceBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            visibility = if (placeInput.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            setOnClickListener {
                placeInput.setText("")
                placeInput.requestFocus()
            }
            addView(
                VectorIconView(this@MainActivity, "close", pal.mutedText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 14), dp(this@MainActivity, 14))
            )
        }
        placeInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
                clearPlaceBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        inputShell.addView(placeInput)
        inputShell.addView(clearPlaceBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 32), dp(this@MainActivity, 36)))
        inputRow.addView(inputShell)

        val getTimesBtn = Button(this).apply {
            text = AppLocale.tr(ar, "Get Times", "جلب المواقيت")
            isAllCaps = false
            textSize = 15f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            setTextColor(Color.WHITE)
            setPadding(dp(this@MainActivity, 12), 0, dp(this@MainActivity, 12), 0)
            background = roundBox(this@MainActivity, pal.teal, 10)
            setOnClickListener {
                val query = placeInput.text.toString().trim().ifEmpty { "Alexandria, Egypt" }
                isEnabled = false
                text = AppLocale.tr(ar, "Loading...", "جاري التحميل...")
                syncFromPlaceInput(query)
            }
        }
        inputRow.addView(getTimesBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 44)))

        if (!isDefaultPlace) {
            val resetBtn = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
                setOnClickListener {
                    placeInput.setText(AppLocale.trCityName("Alexandria, Egypt", ar))
                    syncFromPlaceInput("Alexandria, Egypt")
                }
                addView(
                    VectorIconView(this@MainActivity, "rotate_ccw", pal.text, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16))
                )
            }
            inputRow.addView(resetBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 42), dp(this@MainActivity, 44)).apply {
                if (ar) {
                    marginEnd = dp(this@MainActivity, 6)
                } else {
                    marginStart = dp(this@MainActivity, 6)
                }
            })
        }
        searchBox.addView(inputRow)
        heroCard.addView(searchBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@MainActivity, 10)
        })

        // Exact Internet Clock Header + ? Info Button
        val clockHdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(this@MainActivity, 12), 0, dp(this@MainActivity, 2))
        }
        clockHdrRow.addView(makeLabel(
            this,
            AppLocale.tr(ar, "Internet Clock", "ساعة الإنترنت"),
            14f,
            pal.tealText,
            bold = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        clockHdrRow.addView(
            makeHelpBtn(pal, AppLocale.tr(ar, "Internet Clock", "ساعة الإنترنت"), buildSyncMetaLabel() + " (" + tzId + ")"),
            LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
        )
        heroCard.addView(clockHdrRow)

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = if (ar) (Gravity.BOTTOM or Gravity.RIGHT) else (Gravity.BOTTOM or Gravity.LEFT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val cdv = makeLabel(this, "--:--:--", 36f, pal.text, bold = true, mono = true).apply {
            includeFontPadding = false
            textDirection = View.TEXT_DIRECTION_LTR
            letterSpacing = -0.02f
        }.also { clockDigitsTv = it }
        val cpv = makeLabel(this, AppLocale.compactAmPm(false, ar), 14f, pal.mutedText, bold = false, mono = true, medium = true).apply {
            includeFontPadding = false
            textDirection = View.TEXT_DIRECTION_LTR
            setPadding(dp(this@MainActivity, 6), 0, 0, dp(this@MainActivity, 3))
        }.also { clockPeriodTv = it }
        timeRow.addView(cdv)
        timeRow.addView(cpv)
        heroCard.addView(timeRow)

        val cmv = makeLabel(this, buildCompactSyncLine(), 14.5f, pal.subText).apply {
            maxLines = 2
            setLineSpacing(0f, 1.25f)
            textDirection = if (ar) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            gravity = if (ar) Gravity.RIGHT else Gravity.LEFT
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 10))
        }.also { clockMetaTv = it }
        heroCard.addView(cmv)

        // Next Alarm Inset Card (12dp radius, 12dp pad)
        val alarmInset = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        val ringView = CountdownRingView(this).also { countdownRingView = it }
        alarmInset.addView(ringView, LinearLayout.LayoutParams(dp(this@MainActivity, 76), dp(this@MainActivity, 76)).apply {
            if (ar) {
                marginStart = dp(this@MainActivity, 12)
            } else {
                marginEnd = dp(this@MainActivity, 12)
            }
        })
        val insetRight = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val cSub = makeLabel(this, AppLocale.tr(ar, "Next alarm", "المنبه القادم"), 14f, pal.subText, bold = true).apply {
            maxLines = 2
            setLineSpacing(0f, 1.2f)
            textDirection = if (ar) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            gravity = if (ar) Gravity.RIGHT else Gravity.LEFT
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }.also { countdownSubTv = it }
        val cDig = makeLabel(this, "00:00:00", 26f, pal.text, bold = true, mono = true).apply {
            includeFontPadding = false
            textDirection = View.TEXT_DIRECTION_LTR
            gravity = if (ar) Gravity.RIGHT else Gravity.LEFT
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 2))
        }.also { countdownDigitsTv = it }
        val cAdh = makeLabel(this, "", 14f, pal.tealText, bold = true).apply {
            maxLines = 2
            setLineSpacing(0f, 1.2f)
            textDirection = if (ar) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            gravity = if (ar) Gravity.RIGHT else Gravity.LEFT
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }.also { countdownAdhanTv = it }
        insetRight.addView(cSub)
        insetRight.addView(cDig)
        insetRight.addView(cAdh)
        alarmInset.addView(insetRight)
        heroCard.addView(alarmInset)

        // Hero Footer Divider + Method Name
        heroCard.addView(dividerLine(this, pal.borderLight, 10, 8))
        heroCard.addView(makeLabel(this, AppLocale.trMethodName(AlexandriaSchedule.savedMethodName(this), ar), 14f, pal.mutedText).apply {
            maxLines = 2
            setLineSpacing(0f, 1.2f)
        })

        wrap.addView(heroCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(this@MainActivity, 10)
        })

        // ============================================================
        // CARD 2: Prayer Schedule List (14dp corners, 12dp pad)
        // ============================================================
        val listCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 10))
            background = roundBox(this@MainActivity, pal.card, 14, pal.border, 1)
        }.also { scheduleListCard = it }

        val hijri = NativeHolidays.formatHijriForEpochMs(
            nowMs,
            tzId,
            ar,
            NativeHolidays.countryCode(place, tzId)
        ).ifEmpty {
            AlexandriaSchedule.savedHijri(this)
        }
        val fullDateStr = SimpleDateFormat("EEEE, MMMM d, yyyy", AppLocale.localeFor(appLang)).apply { timeZone = tz }.format(Date(nowMs))

        val listTitle = AppLocale.trPrayersHeading(shortPlace, ar)
        listCard.addView(makeLabel(this, listTitle, 18f, pal.text, bold = true))
        listCard.addView(makeLabel(
            this,
            if (hijri.isNotEmpty()) hijri + " · " + fullDateStr else fullDateStr,
            14.5f,
            pal.tealHeading,
            medium = true
        ).apply {
            maxLines = 2
            setLineSpacing(0f, 1.25f)
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 10))
        })

        // Segmented Pill Toggle: Today | 7-Day
        val segTrack = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3))
            background = roundBox(this@MainActivity, pal.insetAlt, 12)
        }
        fun addModeTab(key: String, label: String) {
            val active = (scheduleSubView == key)
            val tabBtn = TextView(this).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) pal.text else pal.subText)
                setPadding(dp(this@MainActivity, 8), dp(this@MainActivity, 7), dp(this@MainActivity, 8), dp(this@MainActivity, 7))
                background = if (active) roundBox(this@MainActivity, pal.card, 9) else null
                setOnClickListener {
                    scheduleSubView = key
                    rebuildSectionBody()
                }
            }
            segTrack.addView(tabBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addModeTab("today", AppLocale.tr(ar, "Today", "اليوم"))
        addModeTab("week", AppLocale.tr(ar, "7-Day", "٧ أيام"))
        listCard.addView(segTrack)
        listCard.addView(dividerLine(this, pal.borderLight, 10, 4))

        val weekRows = AlexandriaSchedule.loadWeekRows(this)
        val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val leadMin = settings.getInt("lead_minutes", 15).coerceIn(5, 60)
        val isFri = AlexandriaSchedule.isFridayInSavedZone(this, nowMs)
        val nextTarget = AlexandriaSchedule.nextAlarmTarget(this, nowMs, leadMin)
        val nextPid = nextTarget?.id

        if (scheduleSubView == "week") {
            val sumBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
                background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            }
            val sumHdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            sumHdr.addView(
                VectorIconView(this, "hard_drive", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)).apply {
                    marginEnd = dp(this@MainActivity, 8)
                }
            )
            sumHdr.addView(makeLabel(this, weekRows.size.toString() + " " + AppLocale.tr(ar, "days saved", "أيام محفوظة"), 15.5f, pal.text, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val lastSyncMs = AlexandriaSchedule.lastSyncMs(this)
            val syncTimeLabel = if (lastSyncMs > 0L) {
                SimpleDateFormat("MMM d, hh:mm a", AppLocale.localeFor(appLang)).apply { timeZone = tz }.format(Date(lastSyncMs))
            } else {
                AppLocale.tr(ar, "Not synced", "غير متزامن")
            }
            val dataKindLabel = if (AlexandriaSchedule.savedIsOfflineMath(this)) {
                AppLocale.tr(ar, "Offline math backup", "حساب فلكي احتياطي")
            } else {
                AppLocale.tr(ar, "Verified week data", "بيانات أسبوعية موثقة")
            }
            sumHdr.addView(
                makeHelpBtn(
                    pal,
                    AppLocale.tr(ar, "7-Day Cache", "ذاكرة ٧ أيام"),
                    AppLocale.tr(ar, "Offline schedule synced on Wi-Fi.", "جدول محفوظ يعمل بدون إنترنت ويُحدث بالواي فاي.") +
                        "\n" + AppLocale.tr(ar, "Synced: ", "المزامنة: ") + syncTimeLabel +
                        " · " + dataKindLabel
                ),
                LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
            )
            sumBox.addView(sumHdr)

            val refreshLabelTv = makeLabel(this, AppLocale.tr(ar, "Refresh Cache", "تحديث الذاكرة"), 15f, Color.WHITE, bold = true)
            val refreshCacheBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(this@MainActivity, 12), 0, dp(this@MainActivity, 12), 0)
                background = roundBox(this@MainActivity, pal.teal, 12)
                setOnClickListener {
                    isEnabled = false
                    alpha = 0.72f
                    refreshLabelTv.text = AppLocale.tr(ar, "Updating...", "جاري التحديث...")
                    syncFromPlaceInput(place)
                }
                addView(
                    VectorIconView(this@MainActivity, "refresh", Color.WHITE, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 6) }
                )
                addView(refreshLabelTv)
            }
            sumBox.addView(refreshCacheBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 44)).apply {
                topMargin = dp(this@MainActivity, 10)
            })
            listCard.addView(sumBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@MainActivity, 8)
                bottomMargin = dp(this@MainActivity, 10)
            })

            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = true
                layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            }
            val tbl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

            fun addTableRow(cells: List<String>, colWidths: List<Int>, isHeader: Boolean, highlight: Boolean) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(this@MainActivity, 6), dp(this@MainActivity, 9), dp(this@MainActivity, 6), dp(this@MainActivity, 9))
                    if (highlight) {
                        background = roundBox(this@MainActivity, pal.tealSoft, 8)
                    }
                }
                cells.forEachIndexed { idx, txt ->
                    r.addView(makeLabel(
                        this,
                        txt,
                        if (isHeader) 14f else 14.5f,
                        if (isHeader) pal.mutedText else pal.text,
                        bold = isHeader || highlight,
                        mono = !isHeader && idx > 0
                    ).apply {
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        if (!isHeader && idx > 0) textDirection = View.TEXT_DIRECTION_LTR
                        layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, colWidths[idx]), LinearLayout.LayoutParams.WRAP_CONTENT)
                    })
                }
                tbl.addView(r)
                tbl.addView(dividerLine(this, if (isHeader) pal.border else pal.borderLight))
            }

            fun compact12(t24: String): String {
                val p = t24.split(":")
                val h = p.getOrNull(0)?.toIntOrNull() ?: return t24
                val m = p.getOrNull(1)?.toIntOrNull() ?: return t24
                val h12 = if (h % 12 == 0) 12 else h % 12
                val sfx = when (appLang) {
                    "ar" -> if (h >= 12) "م" else "ص"
                    "ur" -> if (h >= 12) "ش" else "ص"
                    "ms" -> if (h >= 12) "ptg" else "pg"
                    "tr" -> if (h >= 12) "ös" else "öö"
                    "ru" -> if (h >= 12) "пп" else "дп"
                    else -> if (h >= 12) "p" else "a"
                }
                return String.format(Locale.US, "%d:%02d%s", h12, m, sfx)
            }

            val widths = listOf(92, 68, 76, 92, 68, 72, 68)
            addTableRow(
                listOf(
                    AppLocale.tr(ar, "Date", "التاريخ"),
                    AppLocale.trPrayerName("Fajr", false, ar),
                    AppLocale.trPrayerName("Sunrise", false, ar),
                    AppLocale.trPrayerName("Dhuhr", false, ar),
                    AppLocale.trPrayerName("Asr", false, ar),
                    AppLocale.trPrayerName("Maghrib", false, ar),
                    AppLocale.trPrayerName("Isha", false, ar)
                ),
                widths,
                isHeader = true,
                highlight = false
            )
            val dkParser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
            weekRows.forEachIndexed { idx, dayObj ->
                val dk = dayObj.optString("dateKey", "")
                val rowFri = runCatching {
                    val cal = Calendar.getInstance(tz).apply { time = dkParser.parse(dk) ?: Date() }
                    cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
                }.getOrDefault(false)
                val friMark = if (rowFri) when (appLang) {
                    "ar", "ur" -> " ج"
                    "tr" -> " C"
                    "fr" -> " V"
                    "ru" -> " П"
                    else -> " J"
                } else ""
                val dhuhrVal = compact12(dayObj.optString("Dhuhr")) + friMark
                val dayTag = if (rowFri) when (appLang) {
                    "ar" -> "جمع "
                    "id", "ms" -> "Jum "
                    "tr" -> "Cum "
                    "ur" -> "جمعہ "
                    "fr" -> "Ven "
                    "ru" -> "Пт "
                    else -> "Fri "
                } else ""
                addTableRow(
                    listOf(
                        dayTag + dk.takeLast(5),
                        compact12(dayObj.optString("Fajr")),
                        compact12(dayObj.optString("Sunrise", AlexandriaSchedule.savedSunrise(this))),
                        dhuhrVal,
                        compact12(dayObj.optString("Asr")),
                        compact12(dayObj.optString("Maghrib")),
                        compact12(dayObj.optString("Isha"))
                    ),
                    widths,
                    isHeader = false,
                    highlight = (idx == 0)
                )
            }
            hScroll.addView(tbl)
            listCard.addView(hScroll)
        } else {
            val todayRow = weekRows.firstOrNull() ?: JSONObject()
            val srStr = todayRow.optString("Sunrise", AlexandriaSchedule.savedSunrise(this)).ifEmpty { "06:30" }

            fun addPrayerRow(pid: String, raw24: String, isSunriseBackup: Boolean = false, showDividerAfter: Boolean = true) {
                val srArmed = if (isSunriseBackup) AlexandriaSchedule.isSunriseBackupArmedToday(this, nowMs) else false
                val armed = if (isSunriseBackup) srArmed else settings.getBoolean("enabled_" + pid, true)
                val isUpcoming = (nextPid == pid) && ((isSunriseBackup && srArmed) || (!isSunriseBackup && armed))
                val pTitle = AppLocale.trPrayerName(pid, isFri, ar)
                val pAlt = AppLocale.trPrayerAlt(pid, isFri, ar)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(this@MainActivity, 8), dp(this@MainActivity, 10), dp(this@MainActivity, 8), dp(this@MainActivity, 10))
                    when {
                        isUpcoming && isSunriseBackup -> background = roundBox(this@MainActivity, pal.goldBg, 12, pal.goldBorder, 1)
                        isUpcoming -> background = roundBox(this@MainActivity, pal.tealSoft, 12, pal.tealBorder, 1)
                    }
                }

                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(this@MainActivity, 6)
                    }
                }
                val titleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val mainTv = makeLabel(this, pTitle, 17.5f, pal.text, bold = true)
                val altTv = makeLabel(this, if (pAlt.isNotEmpty()) "  " + pAlt else "", 14.5f, pal.mutedText).apply {
                    visibility = if (pAlt.isNotEmpty() && pAlt != pTitle) View.VISIBLE else View.GONE
                }
                if (pid == "Dhuhr") {
                    dhuhrTitleTv = mainTv
                    dhuhrArTv = altTv
                }
                titleRow.addView(mainTv)
                titleRow.addView(altTv)

                if (isSunriseBackup) {
                    val sbTag = makeLabel(
                        this,
                        if (srArmed) (" · " + AppLocale.tr(ar, "Armed", "مفعّل")) else "",
                        14f,
                        if (srArmed) pal.goldText else pal.mutedText,
                        bold = true
                    ).also { sunriseBadgeTv = it }
                    titleRow.addView(sbTag)
                    titleRow.addView(
                        makeHelpBtn(
                            pal,
                            AppLocale.tr(ar, "Sunrise Backup", "تنبيه الشروق الاحتياطي"),
                            AppLocale.tr(ar, "Arms automatically if you miss stopping the Fajr alarm.", "يتفعّل تلقائياً إذا فاتك إيقاف منبه الفجر.")
                        ),
                        LinearLayout.LayoutParams(dp(this@MainActivity, 24), dp(this@MainActivity, 24)).apply {
                            marginStart = dp(this@MainActivity, 6)
                        }
                    )
                } else if (isUpcoming) {
                    titleRow.addView(makeLabel(this, " · " + AppLocale.tr(ar, "Next", "التالي"), 14f, pal.tealText, bold = true))
                }
                leftCol.addView(titleRow)

                val alarmLbl = AppLocale.tr(ar, "Alarm ", "تنبيه ")
                val subStr = if (isSunriseBackup) {
                    if (srArmed) alarmLbl + subtractMinsFormatted(raw24, leadMin) else AppLocale.tr(ar, "Auto if Fajr missed", "تلقائي عند فوات الفجر")
                } else {
                    if (armed) alarmLbl + subtractMinsFormatted(raw24, leadMin) else AppLocale.tr(ar, "Alarm off", "المنبه متوقف")
                }
                val subTv = makeLabel(this, subStr, 14.5f, pal.mutedText).apply {
                    maxLines = 2
                    setLineSpacing(0f, 1.2f)
                    setPadding(0, dp(this@MainActivity, 2), 0, 0)
                }
                if (isSunriseBackup) sunriseSubTv = subTv
                leftCol.addView(subTv)
                row.addView(leftCol)

                row.addView(makeLabel(
                    this,
                    format24To12(raw24),
                    17.5f,
                    pal.text,
                    bold = true,
                    mono = true
                ).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                    setPadding(dp(this@MainActivity, 4), 0, dp(this@MainActivity, 8), 0)
                })

                val pill = PillSwitchView(this).apply {
                    configure(
                        isChecked = armed,
                        dark = darkMode,
                        onColor = if (isSunriseBackup) Color.parseColor("#D97706") else pal.teal,
                        disabled = isSunriseBackup && !srArmed,
                        onToggle = { checked ->
                            if (isSunriseBackup) {
                                AlexandriaSchedule.setSunriseBackupArmedToday(this@MainActivity, nowMs, false)
                            } else {
                                settings.edit().putBoolean("enabled_" + pid, checked).apply()
                            }
                            scheduleCacheDirty = true
                            AlarmScheduler.scheduleNext(this@MainActivity)
                            rebuildSectionBody()
                        }
                    )
                }
                row.addView(pill, LinearLayout.LayoutParams(dp(this@MainActivity, 50), dp(this@MainActivity, 30)))

                listCard.addView(row)
                if (showDividerAfter) {
                    listCard.addView(dividerLine(this, pal.borderLight))
                }
            }

            addPrayerRow("Fajr", todayRow.optString("Fajr", "05:05"))
            addPrayerRow("Sunrise", srStr, isSunriseBackup = true)
            addPrayerRow("Dhuhr", todayRow.optString("Dhuhr", "11:51"))
            addPrayerRow("Asr", todayRow.optString("Asr", "14:38"))
            addPrayerRow("Maghrib", todayRow.optString("Maghrib", "16:59"))
            addPrayerRow("Isha", todayRow.optString("Isha", "18:21"), showDividerAfter = false)
        }

        wrap.addView(listCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        contentContainer.addView(wrap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        updateLiveScheduleViews()
    }

    private fun buildAlarmSettingsUi(pal: AppPalette) {
        val ar = isAr()
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 8), dp(this@MainActivity, 6), dp(this@MainActivity, 8), dp(this@MainActivity, 14))
        }
        addPermissionBannerIfNeeded(wrap, pal)

        val curDur = prefs.getInt("duration_minutes", 2).let { if (it == 4 || it == 6) it else 2 }
        val curLead = prefs.getInt("lead_minutes", 15).coerceIn(5, 60)
        val selectedPreTone = prefs.getString("selected_tone", "medina") ?: "medina"
        val defAdhanTone = prefs.getString("default_adhan_tone", "medina") ?: "medina"
        val maxVol = prefs.getInt("max_volume", 85).coerceIn(20, 100)

        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 14))
            background = roundBox(this@MainActivity, pal.card, 14, pal.border, 1)
        }

        // Card Header: Title + ? + Back chip
        val hdrTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdrTop.addView(makeLabel(this, AppLocale.tr(ar, "Alarm & Tone", "المنبه والنغمة"), 18f, pal.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(this@MainActivity, 6)
            }
        })
        hdrTop.addView(
            makeHelpBtn(
                pal,
                AppLocale.tr(ar, "Alarm Rules", "قواعد المنبه"),
                AppLocale.tr(ar, "Rings " + curDur + " minutes max. Stop early using your stop code.", "يرن " + curDur + " دقائق كحد أقصى. أوقفه مبكراً برمز الإيقاف.")
            ),
            LinearLayout.LayoutParams(dp(this@MainActivity, 32), dp(this@MainActivity, 32)).apply {
                marginEnd = dp(this@MainActivity, 6)
            }
        )
        val backBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 10), 0, dp(this@MainActivity, 10), 0)
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            setOnClickListener { switchSection("schedule") }
            addView(
                VectorIconView(this@MainActivity, if (ar) "arrow_right" else "arrow_left", pal.subText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply { marginEnd = dp(this@MainActivity, 5) }
            )
            addView(makeLabel(this@MainActivity, AppLocale.tr(ar, "Back", "رجوع"), 15f, pal.text, bold = true))
        }
        hdrTop.addView(backBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)))
        mainCard.addView(hdrTop)
        mainCard.addView(makeLabel(
            this,
            AppLocale.tr(ar, "Rings " + curDur + "m max with stop code", "يرن " + curDur + " د كحد أقصى مع رمز الإيقاف"),
            14f,
            pal.subText
        ).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(this@MainActivity, 2), 0, 0)
        })
        mainCard.addView(dividerLine(this, pal.borderLight, 12, 12))

        // 1. Pre-prayer Lead Time (2x2 grid)
        mainCard.addView(makeLabel(this, AppLocale.tr(ar, "Pre-Prayer Lead", "التنبيه قبل الصلاة"), 16.5f, pal.text, bold = true))
        mainCard.addView(makeLabel(this, AppLocale.tr(ar, "15 min before prayer default", "الافتراضي ١٥ دقيقة قبل الصلاة"), 14f, pal.subText).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 8))
        })

        val leadOptions = listOf(10, 15, 20, 30)
        val minUnit = AppLocale.tr(ar, "min", "د")
        for (chunk in leadOptions.chunked(2)) {
            val gRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEachIndexed { idx, m ->
                val active = (curLead == m)
                gRow.addView(makeLabel(this, "⁦−" + m + "⁩ " + minUnit, 16f, if (active) Color.WHITE else pal.text, bold = true, mono = true).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(this@MainActivity, if (active) pal.teal else pal.cardAlt, 12, if (active) pal.teal else pal.border, 1)
                    setOnClickListener {
                        prefs.edit().putInt("lead_minutes", m).apply()
                        scheduleCacheDirty = true
                        AlarmScheduler.scheduleNext(this@MainActivity)
                        rebuildSectionBody()
                    }
                }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 44), 1f).apply {
                    if (idx == 0) marginEnd = dp(this@MainActivity, 8)
                })
            }
            mainCard.addView(gRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 8)
            })
        }

        mainCard.addView(dividerLine(this, pal.borderLight, 8, 12))

        // 2. Ring Limit + Test Alarm
        mainCard.addView(makeLabel(this, AppLocale.tr(ar, "Ring Limit", "مدة الرنين"), 16.5f, pal.text, bold = true))
        mainCard.addView(makeLabel(this, AppLocale.tr(ar, "Auto-stop duration", "الإيقاف التلقائي بعد"), 14f, pal.subText).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 8))
        })
        val durRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(2, 4, 6).forEachIndexed { idx, d ->
            val active = (curDur == d)
            durRow.addView(makeLabel(this, d.toString() + " " + minUnit, 16f, if (active) Color.WHITE else pal.text, bold = true, mono = true).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, if (active) pal.teal else pal.cardAlt, 12, if (active) pal.teal else pal.border, 1)
                setOnClickListener {
                    prefs.edit().putInt("duration_minutes", d).apply()
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    rebuildSectionBody()
                }
            }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 44), 1f).apply {
                if (idx < 2) marginEnd = dp(this@MainActivity, 8)
            })
        }
        mainCard.addView(durRow)

        val testBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, if (darkMode) pal.teal else Color.parseColor("#1E2421"), 12)
            setOnClickListener {
                val svcIntent = Intent(this@MainActivity, AlarmForegroundService::class.java).apply {
                    action = AlarmForegroundService.ACTION_START
                    putExtra("prayer_name", "Fajr (Test)")
                    putExtra("alarm_mode", "pre")
                    putExtra("duration_minutes", curDur)
                }
                val svcOk = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(svcIntent)
                    } else {
                        startService(svcIntent)
                    }
                }.isSuccess
                if (!svcOk || !Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(this@MainActivity, AlarmActivity::class.java).apply {
                        putExtra("prayer_name", "Fajr (Test)")
                        putExtra("alarm_mode", "pre")
                        putExtra("duration_minutes", curDur)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
            addView(VectorIconView(this@MainActivity, "bell", Color.WHITE, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)).apply { marginEnd = dp(this@MainActivity, 8) })
            addView(makeLabel(this@MainActivity, AppLocale.tr(ar, "Test Alarm", "اختبار المنبه"), 16f, Color.WHITE, bold = true))
        }
        mainCard.addView(testBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 46)).apply {
            topMargin = dp(this@MainActivity, 10)
        })

        mainCard.addView(dividerLine(this, pal.borderLight, 14, 12))

        // 3. Stop Code
        val codeTitleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        codeTitleRow.addView(VectorIconView(this, "lock", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 6) })
        codeTitleRow.addView(makeLabel(this, AppLocale.tr(ar, "Stop Code", "رمز الإيقاف"), 16.5f, pal.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        codeTitleRow.addView(
            makeHelpBtn(pal, AppLocale.tr(ar, "Stop Code", "رمز الإيقاف"), AppLocale.tr(ar, "Digits show a one-hand keypad to silence the alarm early.", "الأرقام تعرض لوحة مفاتيح سريعة لإيقاف المنبه مبكراً.")),
            LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
        )
        mainCard.addView(codeTitleRow)
        val savedCode = prefs.getString("stop_code", "1234") ?: "1234"
        val codeModeLbl = makeLabel(this, "", 14.5f, pal.subText, bold = true).apply {
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 8))
        }
        mainCard.addView(codeModeLbl)

        val codeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val codeInput = EditText(this).apply {
            setText(savedCode)
            inputType = InputType.TYPE_CLASS_TEXT
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            textDirection = View.TEXT_DIRECTION_LTR
            textSize = 18f
            setTextColor(pal.text)
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 8), dp(this@MainActivity, 12), dp(this@MainActivity, 8))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        val saveCodeBtn = makeLabel(this, AppLocale.tr(ar, "Save Code", "حفظ الرمز"), 16f, pal.mutedText, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 14), 0)
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        fun refreshCodeHelper() {
            val typed = codeInput.text.toString().trim()
            val digitsOnly = (typed.ifEmpty { savedCode }).all { it in '0'..'9' }
            val dirty = typed != savedCode
            val modeTxt = if (digitsOnly) {
                AppLocale.tr(ar, "Keypad unlock", "إيقاف بلوحة أرقام")
            } else {
                AppLocale.tr(ar, "Keyboard unlock", "إيقاف بلوحة المفاتيح")
            }
            codeModeLbl.text = if (dirty) {
                modeTxt + " · " + AppLocale.tr(ar, "Unsaved", "غير محفوظ")
            } else {
                modeTxt
            }
            codeModeLbl.setTextColor(if (dirty) pal.goldText else pal.subText)
            saveCodeBtn.isEnabled = dirty
            saveCodeBtn.alpha = if (dirty) 1f else 0.72f
            saveCodeBtn.setTextColor(if (dirty) Color.WHITE else pal.mutedText)
            saveCodeBtn.background = if (dirty) {
                roundBox(this@MainActivity, pal.teal, 12)
            } else {
                roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            }
        }
        saveCodeBtn.setOnClickListener {
            val clean = codeInput.text.toString().trim()
            if (clean.length !in 3..10) {
                val errMsg = AppLocale.tr(ar, "Use 3 to 10 characters", "استخدم ٣ إلى ١٠ أحرف")
                codeModeLbl.text = errMsg
                codeModeLbl.setTextColor(pal.dangerText)
                Toast.makeText(this@MainActivity, errMsg, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putString("stop_code", clean).apply()
            rebuildSectionBody()
            Toast.makeText(
                this@MainActivity,
                AppLocale.tr(ar, "Stop code saved: ", "تم حفظ رمز الإيقاف: ") + clean,
                Toast.LENGTH_SHORT
            ).show()
        }
        codeInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { refreshCodeHelper() }
            override fun afterTextChanged(s: Editable?) {}
        })
        refreshCodeHelper()
        codeRow.addView(codeInput, LinearLayout.LayoutParams(0, dp(this@MainActivity, 46), 1f).apply { marginEnd = dp(this@MainActivity, 8) })
        codeRow.addView(saveCodeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 46)))
        mainCard.addView(codeRow)

        mainCard.addView(dividerLine(this, pal.borderLight, 14, 12))

        // Concise Built-in Tone Metadata
        val builtinTones = listOf(
            Triple("medina", AppLocale.trToneName("medina", ar), AppLocale.trToneDesc("medina", ar)),
            Triple("bell", AppLocale.trToneName("bell", ar), AppLocale.trToneDesc("bell", ar)),
            Triple("ascending", AppLocale.trToneName("ascending", ar), AppLocale.trToneDesc("ascending", ar))
        )

        fun buildRadioRingtoneList(
            customName: String?,
            selectedKey: String,
            previewPrefix: String,
            slotKey: String,
            customSubtitle: String,
            onSelectTone: (String) -> Unit,
            onDeleteCustom: () -> Unit
        ): LinearLayout {
            val listBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
                setPadding(dp(this@MainActivity, 1), dp(this@MainActivity, 1), dp(this@MainActivity, 1), dp(this@MainActivity, 1))
            }

            fun addToneRow(
                tKey: String,
                tTitle: String,
                tDesc: String,
                isCustomRow: Boolean,
                addBottomDiv: Boolean
            ) {
                val isSel = (selectedKey == tKey)
                val pKey = previewPrefix + tKey
                val isPlaying = (playingPreviewKey == pKey)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
                    if (isSel) setBackgroundColor(pal.tealSoft)
                    setOnClickListener { onSelectTone(tKey) }
                }

                val radioRing = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    background = circleBox(this@MainActivity, if (isSel) pal.teal else Color.TRANSPARENT, if (isSel) pal.teal else pal.mutedText, 2)
                    if (isSel) {
                        addView(View(this@MainActivity).apply {
                            background = circleBox(this@MainActivity, Color.WHITE, 0, 0)
                        }, LinearLayout.LayoutParams(dp(this@MainActivity, 8), dp(this@MainActivity, 8)))
                    }
                }
                row.addView(radioRing, LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20)).apply {
                    marginEnd = dp(this@MainActivity, 10)
                })

                val txtCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(this@MainActivity, 8)
                    }
                }
                txtCol.addView(makeLabel(this, tTitle, 15.5f, pal.text, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                txtCol.addView(makeLabel(this, tDesc, 14f, pal.mutedText).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                row.addView(txtCol)

                val playBtn = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(this@MainActivity, pal.cardAlt, 10, pal.border, 1)
                    setOnClickListener { toggleTonePreview(pKey, slotKey, tKey, maxVol) }
                    addView(
                        VectorIconView(this@MainActivity, if (isPlaying) "stop" else "play", if (isPlaying) pal.tealText else pal.text, 2f),
                        LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16))
                    )
                }
                row.addView(playBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)))

                if (isCustomRow) {
                    val delBtn = LinearLayout(this).apply {
                        gravity = Gravity.CENTER
                        background = roundBox(this@MainActivity, pal.card, 10, pal.dangerBorder, 1)
                        setOnClickListener { onDeleteCustom() }
                        addView(
                            VectorIconView(this@MainActivity, "trash", pal.dangerText, 1.9f),
                            LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
                        )
                    }
                    row.addView(delBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
                        marginStart = dp(this@MainActivity, 6)
                    })
                }

                listBox.addView(row)
                if (addBottomDiv) listBox.addView(dividerLine(this, pal.border))
            }

            if (!customName.isNullOrEmpty()) {
                addToneRow("custom", customName, customSubtitle, true, true)
            }
            builtinTones.forEachIndexed { idx, (id, title, desc) ->
                addToneRow(id, title, desc, false, idx < builtinTones.lastIndex)
            }
            return listBox
        }

        fun makeUploadButton(onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 12), 0, dp(this@MainActivity, 12), 0)
            background = roundBox(this@MainActivity, pal.cardAlt, 10, pal.border, 1)
            setOnClickListener { onClick() }
            addView(VectorIconView(this@MainActivity, "upload", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply { marginEnd = dp(this@MainActivity, 6) })
            addView(makeLabel(this@MainActivity, AppLocale.tr(ar, "Choose File", "اختيار ملف"), 15f, pal.text, bold = true))
        }

        // 4. Pre-Prayer Tone
        val preHdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val preCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(this@MainActivity, 8) }
        }
        preCol.addView(makeLabel(this, AppLocale.tr(ar, "Pre-Prayer Tone", "نغمة قبل الصلاة"), 16.5f, pal.text, bold = true))
        preCol.addView(makeLabel(this, AppLocale.tr(ar, "Alert chime or audio", "نغمة التنبيه أو ملف صوتي"), 14f, pal.subText).apply {
            setLineSpacing(0f, 1.2f)
        })
        preHdr.addView(preCol)
        preHdr.addView(makeUploadButton { pendingRingtoneSlot = "pre-prayer"; chooseRingtone() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)))
        mainCard.addView(preHdr)

        val customPreName = prefs.getString("ringtone_name", null)
        mainCard.addView(
            buildRadioRingtoneList(
                customPreName,
                selectedPreTone,
                "pre-",
                "pre-prayer",
                AppLocale.tr(ar, "Saved offline", "محفوظ بالهاتف"),
                onSelectTone = { k -> prefs.edit().putString("selected_tone", k).apply(); rebuildSectionBody() },
                onDeleteCustom = {
                    prefs.edit().remove("ringtone_uri").remove("ringtone_name").apply()
                    if (prefs.getString("selected_tone", "medina") == "custom") {
                        prefs.edit().putString("selected_tone", "medina").apply()
                    }
                    rebuildSectionBody()
                }
            ),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@MainActivity, 10)
                bottomMargin = dp(this@MainActivity, 10)
            }
        )

        // Gentle fade-in + Volume + Wi-Fi Only
        val fadeCheck = CheckBox(this).apply {
            isChecked = prefs.getBoolean("gentle_fade_in", true)
            text = " " + AppLocale.tr(ar, "12s fade-in", "تدرج الصوت ١٢ ثانية")
            textSize = 15.5f
            setTextColor(pal.text)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("gentle_fade_in", checked).apply() }
        }
        mainCard.addView(fadeCheck)

        val volRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(this@MainActivity, 6), 0, dp(this@MainActivity, 4))
        }
        volRow.addView(VectorIconView(this, "volume", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 6) })
        volRow.addView(makeLabel(this, AppLocale.tr(ar, "Volume", "مستوى الصوت"), 15f, pal.subText, medium = true).apply { setPadding(0, 0, dp(this@MainActivity, 6), 0) })
        val volPctTv = makeLabel(this, maxVol.toString() + "%", 16f, pal.text, bold = true, mono = true).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            gravity = Gravity.END
        }
        val volSeek = SeekBar(this).apply {
            max = 80
            progress = (maxVol - 20).coerceIn(0, 80)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 20
                    volPctTv.text = v.toString() + "%"
                    if (fromUser) prefs.edit().putInt("max_volume", v).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        volRow.addView(volSeek)
        volRow.addView(volPctTv, LinearLayout.LayoutParams(dp(this@MainActivity, 52), LinearLayout.LayoutParams.WRAP_CONTENT))
        mainCard.addView(volRow)

        mainCard.addView(dividerLine(this, pal.borderLight, 8, 8))
        val wifiRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        wifiRow.addView(VectorIconView(this, "wifi", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 4) })
        val wifiCheck = CheckBox(this).apply {
            isChecked = prefs.getBoolean("wifi_only", true)
            text = " " + AppLocale.tr(ar, "Wi-Fi sync only", "المزامنة بالواي فاي فقط")
            textSize = 15.5f
            setTextColor(pal.text)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("wifi_only", checked).apply() }
        }
        wifiRow.addView(wifiCheck)
        wifiRow.addView(
            makeHelpBtn(pal, AppLocale.tr(ar, "Wi-Fi Policy", "سياسة الواي فاي"), AppLocale.tr(ar, "Background clock and 7-day sync wait for Wi-Fi to save cellular data.", "مزامنة الساعة وجدول ٧ أيام تنتظر الواي فاي لتوفير باقة الهاتف.")),
            LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
        )
        mainCard.addView(wifiRow)

        mainCard.addView(dividerLine(this, pal.borderLight, 14, 12))

        // 5. Default Adhan Tone
        val defHdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val defCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(this@MainActivity, 8) }
        }
        val defTitleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        defTitleRow.addView(VectorIconView(this, "music", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 6) })
        defTitleRow.addView(makeLabel(this, AppLocale.tr(ar, "Default Adhan", "الأذان الافتراضي"), 16.5f, pal.text, bold = true))
        defCol.addView(defTitleRow)
        defCol.addView(makeLabel(this, AppLocale.tr(ar, "Plays at prayer time", "يعمل عند وقت الصلاة"), 14f, pal.subText).apply {
            setLineSpacing(0f, 1.2f)
        })
        defHdr.addView(defCol)
        defHdr.addView(makeUploadButton { pendingRingtoneSlot = "default-adhan"; chooseRingtone() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)))
        mainCard.addView(defHdr)

        val defAdhanName = prefs.getString("default_adhan_name", null)
        mainCard.addView(
            buildRadioRingtoneList(
                defAdhanName,
                defAdhanTone,
                "adhan-def-",
                "default-adhan",
                AppLocale.tr(ar, "Plays in full", "يعمل كاملاً"),
                onSelectTone = { k -> prefs.edit().putString("default_adhan_tone", k).apply(); rebuildSectionBody() },
                onDeleteCustom = {
                    prefs.edit().remove("default_adhan_uri").remove("default_adhan_name").apply()
                    if (prefs.getString("default_adhan_tone", "medina") == "custom") {
                        prefs.edit().putString("default_adhan_tone", "medina").apply()
                    }
                    rebuildSectionBody()
                }
            ),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@MainActivity, 10)
                bottomMargin = dp(this@MainActivity, 12)
            }
        )

        val defToneDisplay = if (defAdhanTone == "custom" && !defAdhanName.isNullOrEmpty()) defAdhanName
        else AppLocale.trToneName(defAdhanTone, ar)

        mainCard.addView(dividerLine(this, pal.borderLight, 6, 12))

        // 6. Per-Prayer Adhan
        val perHdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        perHdr.addView(makeLabel(this, AppLocale.tr(ar, "Adhan Tone", "نغمة الأذان"), 16.5f, pal.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        perHdr.addView(
            makeHelpBtn(pal, AppLocale.tr(ar, "Per-Prayer Adhan", "أذان كل صلاة"), AppLocale.tr(ar, "Set a custom Adhan or chime for each daily prayer.", "اختر أذاناً أو نغمة مخصصة لكل صلاة يومية.")),
            LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
        )
        mainCard.addView(perHdr)
        mainCard.addView(makeLabel(this, AppLocale.tr(ar, "Override per prayer", "تخصيص صوت لكل صلاة"), 14f, pal.subText).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 10))
        })

        val prayersMeta = listOf(
            Triple("Fajr", "فج", "Fa"),
            Triple("Dhuhr", "ظه", "Dh"),
            Triple("Asr", "عص", "As"),
            Triple("Maghrib", "مغ", "Ma"),
            Triple("Isha", "عش", "Is")
        )
        val defWord = AppLocale.tr(ar, "Default", "افتراضي")
        for ((pid, pAbbrAr, pAbbrEn) in prayersMeta) {
            val sel = prefs.getString("adhan_sel_" + pid, "default") ?: "default"
            val pFile = prefs.getString("prayer_name_" + pid, null)
            val activeLabel = when {
                sel == "prayer-custom" && !pFile.isNullOrEmpty() -> pFile
                sel == "medina" -> AppLocale.trToneName("medina", ar)
                sel == "bell" -> AppLocale.trToneName("bell", ar)
                sel == "ascending" -> AppLocale.trToneName("ascending", ar)
                else -> defWord + " (" + defToneDisplay + ")"
            }
            val pTitle = AppLocale.trPrayerName(pid, false, ar)
            val pAlt = AppLocale.trPrayerAlt(pid, false, ar)
            val pSlotKey = "prayer-" + pid
            val pCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
                background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            }
            val pTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val avatar = makeLabel(this, if (isArScript()) pAbbrAr else pAbbrEn, 15f, pal.tealText, bold = true).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.tealSoft, 10, pal.tealBorder, 1)
            }
            pTop.addView(avatar, LinearLayout.LayoutParams(dp(this@MainActivity, 36), dp(this@MainActivity, 36)).apply {
                marginEnd = dp(this@MainActivity, 10)
            })
            val pInfo = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            pInfo.addView(makeLabel(this, if (pAlt.isNotEmpty() && pAlt != pTitle) pTitle + "  " + pAlt else pTitle, 15.5f, pal.text, bold = true))
            pInfo.addView(makeLabel(this, activeLabel, 14f, pal.mutedText).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            pTop.addView(pInfo)
            pCard.addView(pTop)

            val pCtrls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(this@MainActivity, 8), 0, 0)
            }
            val tonePickerPill = makeLabel(
                this,
                if (sel == "default") defWord else activeLabel,
                15f,
                pal.text,
                bold = true
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6))
                background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
                setOnClickListener {
                    val optKeys = mutableListOf("default", "medina", "bell", "ascending")
                    val optLabels = mutableListOf(
                        defWord + " (" + defToneDisplay + ")",
                        AppLocale.trToneName("medina", ar),
                        AppLocale.trToneName("bell", ar),
                        AppLocale.trToneName("ascending", ar)
                    )
                    if (!pFile.isNullOrEmpty()) {
                        optKeys.add(1, "prayer-custom")
                        optLabels.add(1, AppLocale.tr(ar, "File: ", "ملف: ") + pFile)
                    }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(pTitle + " · " + AppLocale.tr(ar, "Adhan", "الأذان"))
                        .setItems(optLabels.toTypedArray()) { _, which ->
                            prefs.edit().putString("adhan_sel_" + pid, optKeys[which]).apply()
                            rebuildSectionBody()
                        }
                        .show()
                }
            }
            pCtrls.addView(tonePickerPill, LinearLayout.LayoutParams(0, dp(this@MainActivity, 38), 1f).apply {
                marginEnd = dp(this@MainActivity, 6)
            })

            val chooseBtn = makeUploadButton { pendingRingtoneSlot = pSlotKey; chooseRingtone() }
            pCtrls.addView(chooseBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)).apply {
                marginEnd = dp(this@MainActivity, 6)
            })

            if (!pFile.isNullOrEmpty()) {
                val delBtn = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(this@MainActivity, pal.card, 10, pal.dangerBorder, 1)
                    setOnClickListener {
                        prefs.edit().remove("prayer_uri_" + pid).remove("prayer_name_" + pid).apply()
                        if (prefs.getString("adhan_sel_" + pid, "default") == "prayer-custom") {
                            prefs.edit().putString("adhan_sel_" + pid, "default").apply()
                        }
                        rebuildSectionBody()
                    }
                    addView(VectorIconView(this@MainActivity, "trash", pal.dangerText, 1.9f), LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)))
                }
                pCtrls.addView(delBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
                    marginEnd = dp(this@MainActivity, 6)
                })
            }

            val pPlayBtn = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
                setOnClickListener { toggleTonePreview(pSlotKey, pSlotKey, defAdhanTone, maxVol) }
                addView(
                    VectorIconView(this@MainActivity, if (playingPreviewKey == pSlotKey) "stop" else "play", if (playingPreviewKey == pSlotKey) pal.tealText else pal.text, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
                )
            }
            pCtrls.addView(pPlayBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)))
            pCard.addView(pCtrls)

            mainCard.addView(pCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 8)
            })
        }

        mainCard.addView(dividerLine(this, pal.borderLight, 6, 12))

        // 7. Reminder Alarm Settings (Calendar & Holiday Reminders via Pre-Prayer Alarm Engine)
        val remSettingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        val remHdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        remHdr.addView(
            VectorIconView(this, "bell", pal.tealText, 2f),
            LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 6) }
        )
        remHdr.addView(makeLabel(this, AppLocale.tr(ar, "Reminder Alarm Settings", "إعدادات منبه التذكير"), 16.5f, pal.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        remHdr.addView(
            makeHelpBtn(
                pal,
                AppLocale.tr(ar, "Reminder Alarm Settings", "إعدادات منبه التذكير"),
                AppLocale.tr(ar, "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine.", "يجدول منبهات العطلات والتذكيرات المثبتة باستخدام محرك منبه ما قبل الصلاة.")
            ),
            LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
        )
        remSettingsCard.addView(remHdr)

        // 7a. Reminder Alarm Tone ([ Default | Choose File | Play ])
        remSettingsCard.addView(makeLabel(this, AppLocale.tr(ar, "Reminder Alarm Tone", "نغمة منبه التذكير"), 15f, pal.text, bold = true).apply {
            setPadding(0, dp(this@MainActivity, 10), 0, dp(this@MainActivity, 6))
        })
        val remSel = prefs.getString("rem_tone_sel", "default") ?: "default"
        val remFile = prefs.getString("rem_tone_name", null)
        val preToneName = if (selectedPreTone == "custom" && !customPreName.isNullOrEmpty()) customPreName else AppLocale.trToneName(selectedPreTone, ar)
        val remToneActiveLabel = when {
            remSel == "reminder-custom" && !remFile.isNullOrEmpty() -> remFile
            remSel == "medina" -> AppLocale.trToneName("medina", ar)
            remSel == "bell" -> AppLocale.trToneName("bell", ar)
            remSel == "ascending" -> AppLocale.trToneName("ascending", ar)
            else -> defWord + " (" + preToneName + ")"
        }
        val remCtrls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val remTonePicker = makeLabel(
            this,
            if (remSel == "default") defWord else remToneActiveLabel,
            15f,
            pal.text,
            bold = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6))
            background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
            setOnClickListener {
                val optKeys = mutableListOf("default", "medina", "bell", "ascending")
                val optLabels = mutableListOf(
                    AppLocale.tr(ar, "Default (Pre-Prayer Tone)", "افتراضي (نغمة قبل الصلاة)") + " · " + preToneName,
                    AppLocale.trToneName("medina", ar),
                    AppLocale.trToneName("bell", ar),
                    AppLocale.trToneName("ascending", ar)
                )
                if (!remFile.isNullOrEmpty()) {
                    optKeys.add(1, "reminder-custom")
                    optLabels.add(1, AppLocale.tr(ar, "File: ", "ملف: ") + remFile)
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(AppLocale.tr(ar, "Reminder Alarm Tone", "نغمة منبه التذكير"))
                    .setItems(optLabels.toTypedArray()) { _, which ->
                        prefs.edit().putString("rem_tone_sel", optKeys[which]).apply()
                        AlarmScheduler.scheduleNextReminder(this@MainActivity)
                        rebuildSectionBody()
                    }
                    .show()
            }
        }
        remCtrls.addView(remTonePicker, LinearLayout.LayoutParams(0, dp(this@MainActivity, 38), 1f).apply {
            marginEnd = dp(this@MainActivity, 6)
        })
        remCtrls.addView(
            makeUploadButton { pendingRingtoneSlot = "reminder"; chooseRingtone() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)).apply {
                marginEnd = dp(this@MainActivity, 6)
            }
        )
        if (!remFile.isNullOrEmpty()) {
            val delRemToneBtn = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.card, 10, pal.dangerBorder, 1)
                setOnClickListener {
                    prefs.edit().remove("rem_tone_uri").remove("rem_tone_name").apply()
                    if (prefs.getString("rem_tone_sel", "default") == "reminder-custom") {
                        prefs.edit().putString("rem_tone_sel", "default").apply()
                    }
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
                addView(VectorIconView(this@MainActivity, "trash", pal.dangerText, 1.9f), LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)))
            }
            remCtrls.addView(delRemToneBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
                marginEnd = dp(this@MainActivity, 6)
            })
        }
        val remPlayBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
            setOnClickListener { toggleTonePreview("reminder", "reminder", selectedPreTone, maxVol) }
            addView(
                VectorIconView(this@MainActivity, if (playingPreviewKey == "reminder") "stop" else "play", if (playingPreviewKey == "reminder") pal.tealText else pal.text, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
            )
        }
        remCtrls.addView(remPlayBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)))
        remSettingsCard.addView(remCtrls)

        // 7b. Reminder Day (Day Before / Same Day)
        remSettingsCard.addView(makeLabel(this, AppLocale.tr(ar, "Reminder Day", "يوم التذكير"), 15f, pal.text, bold = true).apply {
            setPadding(0, dp(this@MainActivity, 12), 0, dp(this@MainActivity, 6))
        })
        val curRemDay = prefs.getString("rem_day_offset", "day_before") ?: "day_before"
        val daySeg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3))
            background = roundBox(this@MainActivity, pal.insetAlt, 10, pal.border, 1)
        }
        listOf(
            "day_before" to AppLocale.tr(ar, "Day Before", "قبل الموعد بيوم"),
            "same_day" to AppLocale.tr(ar, "Same Day", "في نفس اليوم")
        ).forEachIndexed { idx, (key, label) ->
            val active = (curRemDay == key)
            daySeg.addView(makeLabel(this, label, 14.5f, if (active) pal.tealText else pal.mutedText, bold = active, medium = !active).apply {
                gravity = Gravity.CENTER
                background = if (active) roundBox(this@MainActivity, pal.card, 8, pal.border, 1) else null
                setOnClickListener {
                    prefs.edit().putString("rem_day_offset", key).apply()
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
            }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 34), 1f).apply {
                if (idx == 0) marginEnd = dp(this@MainActivity, 3)
            })
        }
        remSettingsCard.addView(daySeg)

        // 7c. Ring Duration (2m / 4m / 6m)
        remSettingsCard.addView(makeLabel(this, AppLocale.tr(ar, "Ring Duration", "مدة الرنين"), 15f, pal.text, bold = true).apply {
            setPadding(0, dp(this@MainActivity, 12), 0, dp(this@MainActivity, 6))
        })
        val curRemDur = prefs.getInt("rem_duration_minutes", 4).let { if (it == 2 || it == 4 || it == 6) it else 4 }
        val durSeg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3))
            background = roundBox(this@MainActivity, pal.insetAlt, 10, pal.border, 1)
        }
        listOf(
            2 to AppLocale.tr(ar, "2m", "٢ د"),
            4 to AppLocale.tr(ar, "4m", "٤ د"),
            6 to AppLocale.tr(ar, "6m", "٦ د")
        ).forEachIndexed { idx, (mins, label) ->
            val active = (curRemDur == mins)
            durSeg.addView(makeLabel(this, label, 14.5f, if (active) pal.tealText else pal.mutedText, bold = active, medium = !active).apply {
                gravity = Gravity.CENTER
                background = if (active) roundBox(this@MainActivity, pal.card, 8, pal.border, 1) else null
                setOnClickListener {
                    prefs.edit().putInt("rem_duration_minutes", mins).apply()
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
            }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 34), 1f).apply {
                if (idx < 2) marginEnd = dp(this@MainActivity, 3)
            })
        }
        remSettingsCard.addView(durSeg)

        // 7d. Daily Alarm Times (up to 3 slots with editable 5-word notes; defaults 10:00 & 22:00)
        val curRemSlots = AlexandriaSchedule.savedReminderSlots(this)
        fun openReminderSlotEditor(editIdx: Int, initTime24: String, initNote: String) {
            var chosenTime = initTime24
            val dlgBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 18), dp(this@MainActivity, 12), dp(this@MainActivity, 18), dp(this@MainActivity, 6))
            }
            dlgBox.addView(makeLabel(this, AppLocale.tr(ar, "Time", "الوقت"), 14.5f, pal.mutedText, bold = true).apply {
                setPadding(0, 0, 0, dp(this@MainActivity, 6))
            })
            val timePill = makeLabel(this, "⁦" + format24To12(chosenTime) + "⁩", 16f, pal.tealText, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 10), dp(this@MainActivity, 12), dp(this@MainActivity, 10))
                background = roundBox(this@MainActivity, pal.tealSoft, 10, pal.tealBorder, 1)
                setOnClickListener {
                    val p = chosenTime.split(":")
                    val initH = p.getOrNull(0)?.toIntOrNull() ?: 10
                    val initM = p.getOrNull(1)?.toIntOrNull() ?: 0
                    TimePickerDialog(this@MainActivity, { _, h, m ->
                        chosenTime = String.format(Locale.US, "%02d:%02d", h, m)
                        text = "⁦" + format24To12(chosenTime) + "⁩"
                    }, initH, initM, false).show()
                }
            }
            dlgBox.addView(timePill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 12)
            })
            dlgBox.addView(makeLabel(this, AppLocale.tr(ar, "Note (max 5 words)", "ملاحظة (بحد أقصى ٥ كلمات)"), 14.5f, pal.mutedText, bold = true).apply {
                setPadding(0, 0, 0, dp(this@MainActivity, 6))
            })
            val noteEt = EditText(this).apply {
                setText(initNote)
                hint = AppLocale.tr(ar, "Optional note (max 5 words)", "ملاحظة اختيارية (بحد أقصى ٥ كلمات)")
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(pal.text)
                setHintTextColor(pal.mutedText)
                setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 10), dp(this@MainActivity, 12), dp(this@MainActivity, 10))
                background = roundBox(this@MainActivity, pal.cardAlt, 10, pal.border, 1)
                isSingleLine = true
                filters = arrayOf(InputFilter.LengthFilter(60))
            }
            dlgBox.addView(noteEt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            AlertDialog.Builder(this@MainActivity)
                .setTitle(
                    if (editIdx >= 0) AppLocale.tr(ar, "Edit Time & Note", "تعديل الوقت والملاحظة")
                    else AppLocale.tr(ar, "Add Time & Note", "إضافة وقت وملاحظة")
                )
                .setView(dlgBox)
                .setPositiveButton(AppLocale.tr(ar, "Save", "حفظ")) { _, _ ->
                    val cleanNote = enforceMaxWords(noteEt.text.toString(), 5)
                    val updated = curRemSlots.toMutableList()
                    if (editIdx >= 0 && editIdx < updated.size) {
                        updated[editIdx] = ReminderSlot(chosenTime, cleanNote)
                    } else {
                        val existingIdx = updated.indexOfFirst { it.time == chosenTime }
                        if (existingIdx >= 0) {
                            updated[existingIdx] = ReminderSlot(chosenTime, cleanNote)
                        } else if (updated.size < 3) {
                            updated.add(ReminderSlot(chosenTime, cleanNote))
                        }
                    }
                    AlexandriaSchedule.saveReminderSlots(this@MainActivity, updated)
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
                .setNegativeButton(AppLocale.tr(ar, "Cancel", "إلغاء"), null)
                .show()
        }

        val timesHdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(this@MainActivity, 12), 0, dp(this@MainActivity, 4))
        }
        timesHdr.addView(makeLabel(this, AppLocale.tr(ar, "Daily Alarm Times", "أوقات التنبيه اليومية"), 15f, pal.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (curRemSlots.size < 3) {
            timesHdr.addView(makeLabel(this, AppLocale.tr(ar, "+ Add Time", "+ إضافة وقت"), 14f, pal.tealText, bold = true).apply {
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 5), dp(this@MainActivity, 10), dp(this@MainActivity, 5))
                background = roundBox(this@MainActivity, pal.tealSoft, 8, pal.tealBorder, 1)
                setOnClickListener {
                    val defTime = if (curRemSlots.none { it.time == "14:00" }) "14:00" else "09:00"
                    openReminderSlotEditor(-1, defTime, "")
                }
            })
        }
        remSettingsCard.addView(timesHdr)
        remSettingsCard.addView(makeLabel(this, AppLocale.tr(ar, "Tap chip to edit time or 5-word note", "اضغط لتعديل الوقت أو الملاحظة (٥ كلمات)"), 12.5f, pal.mutedText).apply {
            setPadding(0, 0, 0, dp(this@MainActivity, 8))
        })

        val chipsCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        curRemSlots.forEachIndexed { idx, slot ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 8), dp(this@MainActivity, 8), dp(this@MainActivity, 8))
                background = roundBox(this@MainActivity, pal.card, 10, pal.tealBorder, 1)
                setOnClickListener { openReminderSlotEditor(idx, slot.time, slot.note) }
            }
            chip.addView(
                makeLabel(this, "⁦" + format24To12(slot.time) + "⁩", 14.5f, pal.tealText, bold = true).apply {
                    setPadding(0, 0, dp(this@MainActivity, 8), 0)
                }
            )
            val noteText = if (slot.note.isNotEmpty()) slot.note else AppLocale.tr(ar, "Add note", "إضافة ملاحظة")
            chip.addView(
                makeLabel(this, noteText, 13.5f, if (slot.note.isNotEmpty()) pal.text else pal.mutedText, medium = slot.note.isNotEmpty()).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            if (curRemSlots.size > 1) {
                chip.addView(makeLabel(this, "  ✕", 14f, pal.dangerText, bold = true).apply {
                    setPadding(dp(this@MainActivity, 6), dp(this@MainActivity, 2), dp(this@MainActivity, 4), dp(this@MainActivity, 2))
                    setOnClickListener {
                        val updated = curRemSlots.toMutableList()
                        updated.removeAt(idx)
                        AlexandriaSchedule.saveReminderSlots(this@MainActivity, updated)
                        AlarmScheduler.scheduleNextReminder(this@MainActivity)
                        rebuildSectionBody()
                    }
                })
            }
            chipsCol.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 6)
            })
        }
        remSettingsCard.addView(chipsCol)

        mainCard.addView(remSettingsCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(this@MainActivity, 8)
        })

        mainCard.addView(dividerLine(this, pal.borderLight, 4, 10))

        // 8. Fasting Alarm Settings (Suhoor, Night Prayer, Day-Before Fasting Reminder)
        val fastSettingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        val fastHdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fastHdr.addView(
            VectorIconView(this, "moon", pal.tealText, 2f),
            LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { marginEnd = dp(this@MainActivity, 6) }
        )
        fastHdr.addView(makeLabel(this, AppLocale.tr(ar, "Fasting Alarm Settings", "إعدادات منبه الصيام"), 16.5f, pal.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        fastHdr.addView(
            makeHelpBtn(
                pal,
                AppLocale.tr(ar, "Fasting Alarm Settings", "إعدادات منبه الصيام"),
                AppLocale.tr(ar, "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine.", "يجدول منبهات السحور وقيام الليل وتذكير الصيام قبل الموعد بيوم.")
            ),
            LinearLayout.LayoutParams(dp(this@MainActivity, 28), dp(this@MainActivity, 28))
        )
        fastSettingsCard.addView(fastHdr)

        // 8a. Fasting Alarm Tone ([ Default | Choose File | (Trash) | Play ])
        fastSettingsCard.addView(makeLabel(this, AppLocale.tr(ar, "Fasting Alarm Tone", "نغمة منبه الصيام"), 15f, pal.text, bold = true).apply {
            setPadding(0, dp(this@MainActivity, 10), 0, dp(this@MainActivity, 6))
        })
        val fastSel = prefs.getString("fasting_tone_sel", "default") ?: "default"
        val fastFile = prefs.getString("fasting_tone_name", null)
        val fastToneActiveLabel = when {
            fastSel == "fasting-custom" && !fastFile.isNullOrEmpty() -> fastFile
            fastSel == "medina" -> AppLocale.trToneName("medina", ar)
            fastSel == "bell" -> AppLocale.trToneName("bell", ar)
            fastSel == "ascending" -> AppLocale.trToneName("ascending", ar)
            else -> defWord + " (" + preToneName + ")"
        }
        val fastCtrls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val fastTonePicker = makeLabel(
            this,
            if (fastSel == "default") defWord else fastToneActiveLabel,
            15f,
            pal.text,
            bold = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6))
            background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
            setOnClickListener {
                val optKeys = mutableListOf("default", "medina", "bell", "ascending")
                val optLabels = mutableListOf(
                    AppLocale.tr(ar, "Default (Pre-Prayer Tone)", "افتراضي (نغمة قبل الصلاة)") + " · " + preToneName,
                    AppLocale.trToneName("medina", ar),
                    AppLocale.trToneName("bell", ar),
                    AppLocale.trToneName("ascending", ar)
                )
                if (!fastFile.isNullOrEmpty()) {
                    optKeys.add(1, "fasting-custom")
                    optLabels.add(1, AppLocale.tr(ar, "File: ", "ملف: ") + fastFile)
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(AppLocale.tr(ar, "Fasting Alarm Tone", "نغمة منبه الصيام"))
                    .setItems(optLabels.toTypedArray()) { _, which ->
                        prefs.edit().putString("fasting_tone_sel", optKeys[which]).apply()
                        AlarmScheduler.scheduleNextReminder(this@MainActivity)
                        rebuildSectionBody()
                    }
                    .show()
            }
        }
        fastCtrls.addView(fastTonePicker, LinearLayout.LayoutParams(0, dp(this@MainActivity, 38), 1f).apply {
            marginEnd = dp(this@MainActivity, 6)
        })
        fastCtrls.addView(
            makeUploadButton { pendingRingtoneSlot = "fasting"; chooseRingtone() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)).apply {
                marginEnd = dp(this@MainActivity, 6)
            }
        )
        if (!fastFile.isNullOrEmpty()) {
            val delFastToneBtn = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.card, 10, pal.dangerBorder, 1)
                setOnClickListener {
                    prefs.edit().remove("fasting_tone_uri").remove("fasting_tone_name").apply()
                    if (prefs.getString("fasting_tone_sel", "default") == "fasting-custom") {
                        prefs.edit().putString("fasting_tone_sel", "default").apply()
                    }
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
                addView(VectorIconView(this@MainActivity, "trash", pal.dangerText, 1.9f), LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)))
            }
            fastCtrls.addView(delFastToneBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
                marginEnd = dp(this@MainActivity, 6)
            })
        }
        val fastPlayBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, pal.card, 10, pal.border, 1)
            setOnClickListener { toggleTonePreview("fasting", "fasting", selectedPreTone, maxVol) }
            addView(
                VectorIconView(this@MainActivity, if (playingPreviewKey == "fasting") "stop" else "play", if (playingPreviewKey == "fasting") pal.tealText else pal.text, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
            )
        }
        fastCtrls.addView(fastPlayBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)))
        fastSettingsCard.addView(fastCtrls)

        // 8b. Fasting Ring Duration (2m / 4m / 6m)
        fastSettingsCard.addView(makeLabel(this, AppLocale.tr(ar, "Ring Duration", "مدة الرنين"), 15f, pal.text, bold = true).apply {
            setPadding(0, dp(this@MainActivity, 12), 0, dp(this@MainActivity, 6))
        })
        val curFastDur = prefs.getInt("fasting_duration_minutes", 4).let { if (it == 2 || it == 4 || it == 6) it else 4 }
        val fastDurSeg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3))
            background = roundBox(this@MainActivity, pal.insetAlt, 10, pal.border, 1)
        }
        listOf(
            2 to AppLocale.tr(ar, "2m", "٢ د"),
            4 to AppLocale.tr(ar, "4m", "٤ د"),
            6 to AppLocale.tr(ar, "6m", "٦ د")
        ).forEachIndexed { idx, (mins, label) ->
            val active = (curFastDur == mins)
            fastDurSeg.addView(makeLabel(this, label, 14.5f, if (active) pal.tealText else pal.mutedText, bold = active, medium = !active).apply {
                gravity = Gravity.CENTER
                background = if (active) roundBox(this@MainActivity, pal.card, 8, pal.border, 1) else null
                setOnClickListener {
                    prefs.edit().putInt("fasting_duration_minutes", mins).apply()
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
            }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 34), 1f).apply {
                if (idx < 2) marginEnd = dp(this@MainActivity, 3)
            })
        }
        fastSettingsCard.addView(fastDurSeg)

        // 8c. Suhoor (ON/OFF + -1 hr / -1.5 hr / -2 hr before Fajr)
        val suhoorOn = prefs.getBoolean("fasting_suhoor_enabled", true)
        val suhoorOffMin = prefs.getInt("fasting_suhoor_offset_min", 60).let { if (it == 60 || it == 90 || it == 120) it else 60 }
        val suhoorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
            background = roundBox(this@MainActivity, pal.card, 10, pal.borderLight, 1)
        }
        val suhoorHdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val suhoorTxtCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        }
        suhoorTxtCol.addView(makeLabel(this, AppLocale.tr(ar, "Suhoor", "السحور"), 15f, pal.text, bold = true))
        suhoorTxtCol.addView(makeLabel(this, AppLocale.tr(ar, "Before Fajr", "قبل الفجر"), 13f, pal.mutedText))
        suhoorHdr.addView(suhoorTxtCol)
        suhoorHdr.addView(PillSwitchView(this).apply {
            configure(
                isChecked = suhoorOn,
                dark = darkMode,
                onColor = pal.teal,
                onToggle = { checked ->
                    prefs.edit().putBoolean("fasting_suhoor_enabled", checked).apply()
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
            )
        }, LinearLayout.LayoutParams(dp(this@MainActivity, 50), dp(this@MainActivity, 30)))
        suhoorBox.addView(suhoorHdr)

        if (suhoorOn) {
            val suhoorLeadSeg = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3), dp(this@MainActivity, 3))
                background = roundBox(this@MainActivity, pal.insetAlt, 10, pal.border, 1)
            }
            listOf(
                60 to AppLocale.tr(ar, "-1 hr", "قبل ١ س"),
                90 to AppLocale.tr(ar, "-1.5 hr", "قبل ١.٥ س"),
                120 to AppLocale.tr(ar, "-2 hr", "قبل ٢ س")
            ).forEachIndexed { idx, (mins, label) ->
                val active = (suhoorOffMin == mins)
                suhoorLeadSeg.addView(makeLabel(this, label, 13.5f, if (active) pal.tealText else pal.mutedText, bold = active, medium = !active).apply {
                    gravity = Gravity.CENTER
                    background = if (active) roundBox(this@MainActivity, pal.card, 8, pal.border, 1) else null
                    setOnClickListener {
                        prefs.edit().putInt("fasting_suhoor_offset_min", mins).apply()
                        AlarmScheduler.scheduleNextReminder(this@MainActivity)
                        rebuildSectionBody()
                    }
                }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 32), 1f).apply {
                    if (idx < 2) marginEnd = dp(this@MainActivity, 3)
                })
            }
            suhoorBox.addView(suhoorLeadSeg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@MainActivity, 8)
            })
        }
        fastSettingsCard.addView(suhoorBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@MainActivity, 10)
        })

        // 8d. Night Prayer (ON/OFF + time picker, default 12:00 PM)
        val nightOn = prefs.getBoolean("fasting_night_prayer_enabled", true)
        val nightTime = prefs.getString("fasting_night_prayer_time", "12:00") ?: "12:00"
        val nightBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
            background = roundBox(this@MainActivity, pal.card, 10, pal.borderLight, 1)
        }
        val nightRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nightTxtCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        }
        nightTxtCol.addView(makeLabel(this, AppLocale.tr(ar, "Night Prayer", "قيام الليل"), 15f, pal.text, bold = true))
        nightTxtCol.addView(makeLabel(this, AppLocale.tr(ar, "On fasting day", "في يوم الصيام"), 13f, pal.mutedText))
        nightRow.addView(nightTxtCol)
        if (nightOn) {
            nightRow.addView(makeLabel(this, "⁦" + format24To12(nightTime) + "⁩", 14f, pal.tealText, bold = true).apply {
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6))
                background = roundBox(this@MainActivity, pal.tealSoft, 8, pal.tealBorder, 1)
                setOnClickListener {
                    val p = nightTime.split(":")
                    TimePickerDialog(this@MainActivity, { _, h, m ->
                        val picked = String.format(Locale.US, "%02d:%02d", h, m)
                        prefs.edit().putString("fasting_night_prayer_time", picked).apply()
                        AlarmScheduler.scheduleNextReminder(this@MainActivity)
                        rebuildSectionBody()
                    }, p.getOrNull(0)?.toIntOrNull() ?: 12, p.getOrNull(1)?.toIntOrNull() ?: 0, false).show()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(this@MainActivity, 8)
            })
        }
        nightRow.addView(PillSwitchView(this).apply {
            configure(
                isChecked = nightOn,
                dark = darkMode,
                onColor = pal.teal,
                onToggle = { checked ->
                    prefs.edit().putBoolean("fasting_night_prayer_enabled", checked).apply()
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
            )
        }, LinearLayout.LayoutParams(dp(this@MainActivity, 50), dp(this@MainActivity, 30)))
        nightBox.addView(nightRow)
        fastSettingsCard.addView(nightBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@MainActivity, 8)
        })

        // 8e. Fasting Reminder (ON/OFF + time picker, Day Before, default 9:00 PM)
        val fastRemOn = prefs.getBoolean("fasting_reminder_enabled", true)
        val fastRemTime = prefs.getString("fasting_reminder_time", "21:00") ?: "21:00"
        val fastRemBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
            background = roundBox(this@MainActivity, pal.card, 10, pal.borderLight, 1)
        }
        val fastRemRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val fastRemTxtCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        }
        fastRemTxtCol.addView(makeLabel(this, AppLocale.tr(ar, "Fasting Reminder", "تذكير الصيام"), 15f, pal.text, bold = true))
        fastRemTxtCol.addView(makeLabel(this, AppLocale.tr(ar, "Day before (skipped in Ramadan)", "في اليوم السابق (يتخطى في رمضان)"), 13f, pal.mutedText))
        fastRemRow.addView(fastRemTxtCol)
        if (fastRemOn) {
            fastRemRow.addView(makeLabel(this, "⁦" + format24To12(fastRemTime) + "⁩", 14f, pal.tealText, bold = true).apply {
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6))
                background = roundBox(this@MainActivity, pal.tealSoft, 8, pal.tealBorder, 1)
                setOnClickListener {
                    val p = fastRemTime.split(":")
                    TimePickerDialog(this@MainActivity, { _, h, m ->
                        val picked = String.format(Locale.US, "%02d:%02d", h, m)
                        prefs.edit().putString("fasting_reminder_time", picked).apply()
                        AlarmScheduler.scheduleNextReminder(this@MainActivity)
                        rebuildSectionBody()
                    }, p.getOrNull(0)?.toIntOrNull() ?: 21, p.getOrNull(1)?.toIntOrNull() ?: 0, false).show()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(this@MainActivity, 8)
            })
        }
        fastRemRow.addView(PillSwitchView(this).apply {
            configure(
                isChecked = fastRemOn,
                dark = darkMode,
                onColor = pal.teal,
                onToggle = { checked ->
                    prefs.edit().putBoolean("fasting_reminder_enabled", checked).apply()
                    AlarmScheduler.scheduleNextReminder(this@MainActivity)
                    rebuildSectionBody()
                }
            )
        }, LinearLayout.LayoutParams(dp(this@MainActivity, 50), dp(this@MainActivity, 30)))
        fastRemBox.addView(fastRemRow)
        fastSettingsCard.addView(fastRemBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@MainActivity, 8)
        })

        mainCard.addView(fastSettingsCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(this@MainActivity, 4)
        })

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            pm != null &&
            !pm.isIgnoringBatteryOptimizations(packageName)
        ) {
            mainCard.addView(dividerLine(this, pal.borderLight, 6, 10))
            val battRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
                background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            }
            battRow.addView(
                VectorIconView(this, "bell", pal.tealText, 1.9f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)).apply {
                    marginEnd = dp(this@MainActivity, 8)
                }
            )
            battRow.addView(
                makeLabel(this, AppLocale.tr(ar, "Unrestricted Battery", "البطارية بلا قيود"), 15f, pal.text, medium = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(this@MainActivity, 8)
                    }
                }
            )
            battRow.addView(
                makeLabel(this, AppLocale.tr(ar, "Allow Now", "السماح الآن"), 14.5f, pal.tealText, bold = true).apply {
                    setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6))
                    background = roundBox(this@MainActivity, pal.tealSoft, 10, pal.tealBorder, 1)
                    setOnClickListener {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:" + packageName)
                            })
                        }
                    }
                }
            )
            mainCard.addView(battRow)
        }

        wrap.addView(mainCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        contentContainer.addView(wrap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun cardinalDirection(deg: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg % 360f + 360f) % 360f) / 45f).roundToInt() % 8
        return AppLocale.trCardinal(dirs[idx], isAr())
    }

    private fun buildQiblaUi(pal: AppPalette) {
        val ar = isAr()
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val activeCity = AlexandriaSchedule.savedPlaceName(this)
        val qCity = prefs.getString("qibla_city", null)
        val qDegRaw = if (prefs.contains("qibla_deg")) prefs.getFloat("qibla_deg", -1f) else -1f
        val distKm = prefs.getInt("qibla_dist_km", 0)
        val cityChanged = qCity != null && !qCity.equals(activeCity.trim(), ignoreCase = true)
        val isLocked = (qDegRaw >= 0f && !cityChanged)
        val lockedDeg = if (isLocked) qDegRaw else null

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 8), dp(this@MainActivity, 6), dp(this@MainActivity, 8), dp(this@MainActivity, 12))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 14))
            background = roundBox(this@MainActivity, pal.card, 14, pal.border, 1)
        }

        // Top Bar: Qibla Title + ? + Use GPS
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(this@MainActivity, 6)
            }
        }
        titleCol.addView(makeLabel(this, AppLocale.tr(ar, "Qibla Compass", "بوصلة القبلة"), 18f, pal.text, bold = true))
        titleCol.addView(makeLabel(this, AppLocale.trCityName(activeCity, ar).substringBefore(",").substringBefore("،").trim(), 14f, pal.mutedText).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        topRow.addView(titleCol)

        topRow.addView(
            makeHelpBtn(
                pal,
                AppLocale.tr(ar, "Offline Qibla GPS", "تحديد القبلة بدون إنترنت"),
                AppLocale.tr(ar, "GPS locks your Qibla angle once and turns off immediately with zero mobile data.", "يقوم GPS بقفل زاوية القبلة مرة واحدة ويغلق فوراً دون استهلاك بيانات.")
            ),
            LinearLayout.LayoutParams(dp(this@MainActivity, 32), dp(this@MainActivity, 32)).apply {
                marginEnd = dp(this@MainActivity, 6)
            }
        )

        if (isLocked) {
            val gpsHeaderBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 10), 0, dp(this@MainActivity, 10), 0)
                background = roundBox(this@MainActivity, pal.teal, 10)
                setOnClickListener {
                    qiblaErrorTv?.visibility = View.GONE
                    requestQiblaGpsOnce(activeCity)
                }
                addView(
                    VectorIconView(this@MainActivity, "rotate_ccw", Color.WHITE, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply { marginEnd = dp(this@MainActivity, 5) }
                )
                addView(makeLabel(
                    this@MainActivity,
                    if (gpsLocating) AppLocale.tr(ar, "Locating...", "جاري التحديد...") else AppLocale.tr(ar, "Update GPS", "تحديث GPS"),
                    15f,
                    Color.WHITE,
                    bold = true
                ))
            }
            topRow.addView(gpsHeaderBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)))
        }
        card.addView(topRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(dividerLine(this, pal.borderLight, 10, 10))

        if (!isLocked) {
            val promptBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 10), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
                background = roundBox(this@MainActivity, pal.goldBg, 12, pal.goldBorder, 1)
            }
            val promptHeading = if (cityChanged) AppLocale.tr(ar, "City changed", "تغيّرت المدينة") else AppLocale.tr(ar, "GPS lock needed", "مطلوب تحديد الموقع")
            promptBox.addView(makeLabel(this, promptHeading, 15.5f, pal.text, bold = true))
            promptBox.addView(makeLabel(
                this,
                AppLocale.tr(ar, "Tap once for offline Qibla", "اضغط مرة لقفل اتجاه القبلة"),
                14f,
                pal.subText
            ).apply {
                setLineSpacing(0f, 1.2f)
                setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 8))
            })

            val useGpsBtn = makeLabel(
                this,
                if (gpsLocating) AppLocale.tr(ar, "Locating...", "جاري التحديد...") else AppLocale.tr(ar, "Use GPS", "تحديد GPS"),
                16f,
                if (darkMode) Color.parseColor("#12161A") else Color.WHITE,
                bold = true
            ).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, if (darkMode) Color.parseColor("#FBBF24") else Color.parseColor("#1E2421"), 10)
                setOnClickListener {
                    qiblaErrorTv?.visibility = View.GONE
                    requestQiblaGpsOnce(activeCity)
                }
            }
            promptBox.addView(useGpsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 44)))
            card.addView(promptBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 10)
            })
        }

        val qErr = makeLabel(this, "", 16f, pal.dangerText, bold = true).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(this@MainActivity, 8))
        }.also { qiblaErrorTv = it }
        card.addView(qErr)

        // Sized cleanly for 360dp x 800dp portrait screen
        val qCompass = QiblaCompassView(this).apply {
            updateCompass(lockedDeg, smoothedHeading, darkMode, isArScript())
        }.also { qiblaCompassView = it }
        card.addView(qCompass, LinearLayout.LayoutParams(dp(this@MainActivity, 248), dp(this@MainActivity, 248)).apply {
            topMargin = dp(this@MainActivity, 2)
            bottomMargin = dp(this@MainActivity, 10)
        })

        val qGuide = makeLabel(this, AppLocale.tr(ar, "Lock GPS first", "حدّد الموقع عبر GPS أولاً"), 19f, pal.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(this@MainActivity, 10))
        }.also { qiblaGuidanceTv = it }
        card.addView(qGuide)

        card.addView(dividerLine(this, pal.border, 0, 10))

        // Clean 3-Column Telemetry Strip
        val telemRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addTelemCol(label: String, value: String): TextView {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(makeLabel(this, label, 14f, pal.mutedText, medium = true).apply { gravity = Gravity.CENTER })
            val valTv = makeLabel(this, value, 15f, pal.text, bold = true, mono = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                letterSpacing = -0.02f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setAutoSizeTextTypeUniformWithConfiguration(12, 15, 1, TypedValue.COMPLEX_UNIT_SP)
                }
                setPadding(dp(this@MainActivity, 2), dp(this@MainActivity, 2), dp(this@MainActivity, 2), 0)
            }
            col.addView(valTv)
            telemRow.addView(col)
            return valTv
        }

        val angleText = if (lockedDeg != null) {
            String.format(Locale.US, "%.1f° %s", lockedDeg, cardinalDirection(lockedDeg))
        } else "--"
        addTelemCol(AppLocale.tr(ar, "Qibla Angle", "زاوية القبلة"), angleText)
        val qHead = addTelemCol(
            AppLocale.tr(ar, "Facing", "اتجاهك الآن"),
            String.format(Locale.US, "%.0f° %s", smoothedHeading, cardinalDirection(smoothedHeading))
        ).also { qiblaHeadingTv = it }
        val distText = if (lockedDeg != null) {
            NumberFormat.getIntegerInstance(Locale.US).format(distKm) + " " + AppLocale.tr(ar, "km", "كم")
        } else "--"
        addTelemCol(AppLocale.tr(ar, "Distance", "المسافة للكعبة"), distText)
        qHead.isClickable = false
        card.addView(telemRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val qNote = makeLabel(
            this,
            when {
                !compassAvailable -> AppLocale.tr(ar, "No compass sensor", "لا يوجد مستشعر بوصلة")
                compassLowAcc -> AppLocale.tr(ar, "Move phone in figure-8", "حرّك الهاتف بشكل رقم 8")
                else -> ""
            },
            14f,
            pal.mutedText
        ).apply {
            gravity = Gravity.CENTER
            visibility = if (!compassAvailable || compassLowAcc) View.VISIBLE else View.GONE
            setPadding(0, dp(this@MainActivity, 8), 0, 0)
        }.also { qiblaSensorNoteTv = it }
        card.addView(qNote)

        wrap.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        contentContainer.addView(wrap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        lastCompassUiHeading = -999f
        cachedQiblaMetaKey = ""
        refreshCompassVisuals()
    }

    private fun updateLiveScheduleViews() {
        val ar = isAr()
        val nowMs = SntpSync.exactInternetNowMs(this)
        val tzId = AlexandriaSchedule.savedTimezone(this)
        val fmtKey = tzId + "|" + appLang
        if (fmtKey != cachedFmtKey || cachedClockFmt == null || cachedAmPmFmt == null || cachedDateShortFmt == null) {
            val tz = TimeZone.getTimeZone(tzId)
            cachedClockFmt = SimpleDateFormat("hh:mm:ss", Locale.US).apply { timeZone = tz }
            cachedAmPmFmt = SimpleDateFormat("a", Locale.US).apply { timeZone = tz }
            cachedDateShortFmt = SimpleDateFormat("EEE, MMM d", AppLocale.localeFor(appLang)).apply { timeZone = tz }
            cachedFmtKey = fmtKey
            scheduleCacheDirty = true
        }
        val clockFmt = cachedClockFmt!!
        val amPmFmt = cachedAmPmFmt!!
        val dateShortFmt = cachedDateShortFmt!!

        val nowDate = Date(nowMs)
        clockDigitsTv?.text = clockFmt.format(nowDate)
        val rawPeriod = amPmFmt.format(nowDate)
        val periodStr = AppLocale.compactAmPm(rawPeriod == "PM", ar)
        if (clockPeriodTv?.text != periodStr) {
            clockPeriodTv?.text = periodStr
        }

        val minuteKey = nowMs / 60_000L
        val curTarget = cachedNextTarget
        val targetExpired = curTarget != null && nowMs >= curTarget.alarmUtcMs
        if (scheduleCacheDirty || minuteKey != cachedMinuteKey || targetExpired) {
            cachedMinuteKey = minuteKey
            scheduleCacheDirty = false
            cachedDateMetaStr = dateShortFmt.format(nowDate)
            cachedIsFri = AlexandriaSchedule.isFridayInSavedZone(this, nowMs)
            cachedSrArmed = AlexandriaSchedule.isSunriseBackupArmedToday(this, nowMs)
            cachedSyncLineStr = buildCompactSyncLine()
            val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            cachedLeadMin = settings.getInt("lead_minutes", 15).coerceIn(5, 60)
            cachedNextTarget = AlexandriaSchedule.nextAlarmTarget(this, nowMs, cachedLeadMin)

            heroDateMetaTv?.text = cachedDateMetaStr
            clockMetaTv?.text = cachedSyncLineStr

            val dhuhrTitle = AppLocale.trPrayerName("Dhuhr", cachedIsFri, ar)
            val dhuhrAlt = AppLocale.trPrayerAlt("Dhuhr", cachedIsFri, ar)
            dhuhrTitleTv?.text = dhuhrTitle
            dhuhrArTv?.apply {
                text = if (dhuhrAlt.isNotEmpty()) "  " + dhuhrAlt else ""
                visibility = if (dhuhrAlt.isNotEmpty() && dhuhrAlt != dhuhrTitle) View.VISIBLE else View.GONE
            }
            sunriseBadgeTv?.text = if (cachedSrArmed) (" · " + AppLocale.tr(ar, "Armed", "مفعّل")) else ""
        }

        val target = cachedNextTarget
        if (target == null) {
            countdownSubTv?.text = AppLocale.tr(ar, "All alarms off", "جميع المنبهات متوقفة")
            countdownDigitsTv?.text = "--:--:--"
            countdownAdhanTv?.text = AppLocale.tr(ar, "Enable prayer below ↓", "فعّل منبه صلاة أدناه ↓")
            countdownAdhanTv?.setOnClickListener {
                scheduleListCard?.let { card -> contentScroll.smoothScrollTo(0, card.top) }
            }
            countdownRingView?.updateState(0.04f, darkMode)
            return
        }
        countdownAdhanTv?.setOnClickListener(null)

        val displayName = AppLocale.trPrayerName(target.id, cachedIsFri, ar)
        val alarmDiffSec = ((target.alarmUtcMs - nowMs) / 1000L).coerceAtLeast(0L)
        val prayerDiffSec = ((target.prayerUtcMs - nowMs) / 1000L).coerceAtLeast(0L)

        countdownSubTv?.text = when (target.mode) {
            "sunrise-backup" -> AppLocale.tr(ar, "Backup Sunrise", "تنبيه الشروق")
            "adhan" -> displayName + " · " + AppLocale.tr(ar, "Adhan", "الأذان")
            else -> AppLocale.formatNextBefore(displayName, cachedLeadMin, ar)
        }
        countdownDigitsTv?.text = formatDurationSec(alarmDiffSec)
        val durStr = formatDurationSec(prayerDiffSec)
        countdownAdhanTv?.text = if (target.id == "Sunrise") {
            AppLocale.formatPrayerIn(AppLocale.trPrayerName("Sunrise", false, ar), durStr, ar)
        } else {
            AppLocale.formatPrayerIn(displayName, durStr, ar)
        }

        val alarmMinutesLeft = alarmDiffSec / 60f
        val ratio = (1f - (alarmMinutesLeft / 360f)).coerceIn(0.04f, 1f)
        countdownRingView?.updateState(ratio, darkMode)
    }

    private fun buildCompactSyncLine(): String {
        val ar = isAr()
        val info = lastSyncedInfo ?: SntpSync.currentSyncInfo(this)
        if (!info.syncedOk) return AppLocale.tr(ar, "Offline local clock", "ساعة محلية بدون إنترنت")
        val absDrift = abs(info.driftMs)
        return if (absDrift >= 2000L) {
            AppLocale.tr(ar, "Synced · " + (absDrift / 1000L) + "s drift fixed", "متزامن · فرق " + (absDrift / 1000L) + "ث")
        } else {
            AppLocale.tr(ar, "Atomic NTP · " + info.rttMs + "ms", "توقيت ذري · " + info.rttMs + "ms")
        }
    }

    private fun buildSyncMetaLabel(): String {
        val ar = isAr()
        val info = lastSyncedInfo ?: SntpSync.currentSyncInfo(this)
        if (!info.syncedOk) return AppLocale.tr(ar, "Local offline clock (weekly sync) · Device clock", "ساعة محلية (تُحدّث أسبوعياً)")
        val absDrift = abs(info.driftMs)
        val driftStr = if (absDrift >= 2000L) {
            val totalSec = (absDrift / 1000.0).roundToInt()
            val m = totalSec / 60
            val s = totalSec % 60
            AppLocale.formatPhoneDrift(info.driftMs > 0L, m, s, ar)
        } else {
            AppLocale.tr(ar, "Device clock matches internet", "ساعة الهاتف مطابقة للإنترنت")
        }
        return info.source + " · " + info.rttMs + "ms · " + driftStr
    }

    private fun toggleTonePreview(key: String, slotKey: String, presetTone: String, maxVol: Int) {
        if (playingPreviewKey == key) {
            TonePreviewPlayer.stop()
            playingPreviewKey = null
            rebuildSectionBody()
            return
        }
        playingPreviewKey = key
        rebuildSectionBody()
        TonePreviewPlayer.playSlotOrPreset(this, slotKey, presetTone, maxVol) {
            runOnUiThread {
                if (playingPreviewKey == key) {
                    playingPreviewKey = null
                    rebuildSectionBody()
                }
            }
        }
    }

    private fun formatDurationSec(sec: Long): String {
        val h = sec / 3600L
        val m = (sec % 3600L) / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    private fun format24To12(t24: String): String = AppLocale.format24To12(t24, isAr())

    private fun subtractMinsFormatted(t24: String, mins: Int): String {
        val p = t24.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return t24
        val m = p.getOrNull(1)?.toIntOrNull() ?: return t24
        val total = (((h * 60 + m - mins) % 1440) + 1440) % 1440
        return format24To12(String.format(Locale.US, "%02d:%02d", total / 60, total % 60))
    }

    private fun syncTimeManually() {
        val ar = isAr()
        checkWifiOrAskMobileData(
            onProceed = {
                thread(start = true) {
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    lastSyncedInfo = info
                    scheduleCacheDirty = true
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        updateLiveScheduleViews()
                        showInfoSheet(AppLocale.tr(ar, "Clock Synced ✓", "تم ضبط الساعة ✓"), buildSyncMetaLabel())
                    }
                }
            }
        )
    }

    private fun syncFromPlaceInput(typedPlace: String) {
        val ar = isAr()
        checkWifiOrAskMobileData(
            onProceed = {
                thread(start = true) {
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    lastSyncedInfo = info
                    val ok = AlexandriaSchedule.syncWeek(this@MainActivity, info.utcMs, typedPlace, force = true)
                    scheduleCacheDirty = true
                    cachedQiblaMetaKey = ""
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        rebuildSectionBody()
                        if (ok) {
                            promptQiblaGpsIfCityChanged(AlexandriaSchedule.savedPlaceName(this@MainActivity))
                        } else {
                            showInfoSheet(
                                AppLocale.tr(ar, "City Not Found", "لم يُعثر على المدينة"),
                                AppLocale.tr(ar, "Could not find ", "تعذر العثور على ") + typedPlace
                            )
                        }
                    }
                }
            },
            onCancel = {
                thread(start = true) {
                    val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
                    val ok = AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, typedPlace, force = true)
                    scheduleCacheDirty = true
                    cachedQiblaMetaKey = ""
                    if (ok) AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        rebuildSectionBody()
                        if (ok) {
                            promptQiblaGpsIfCityChanged(AlexandriaSchedule.savedPlaceName(this@MainActivity))
                        }
                    }
                }
            }
        )
    }

    private fun startCompassSensors() {
        if (sensorsRegistered) return
        val sm = sensorManager ?: return
        val rotVec = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotVec != null) {
            sm.registerListener(this, rotVec, SensorManager.SENSOR_DELAY_UI)
            sensorsRegistered = true
            compassAvailable = true
            return
        }
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (acc != null && mag != null) {
            sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI)
            sm.registerListener(this, mag, SensorManager.SENSOR_DELAY_UI)
            sensorsRegistered = true
            compassAvailable = true
        } else {
            compassAvailable = false
            qiblaSensorNoteTv?.text = AppLocale.tr(isAr(), "No compass sensor", "لا يوجد مستشعر بوصلة")
            qiblaSensorNoteTv?.visibility = View.VISIBLE
        }
    }

    private fun stopCompassSensors() {
        if (!sensorsRegistered) return
        sensorManager?.unregisterListener(this)
        sensorsRegistered = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            compassLowAcc = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
        }
    }

    private fun ensureQiblaMetaCached() {
        val activeCity = AlexandriaSchedule.savedPlaceName(this).trim()
        val cacheKey = activeCity + "|" + appLang
        if (cacheKey == cachedQiblaMetaKey) return
        cachedQiblaMetaKey = cacheKey
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val qCity = prefs.getString("qibla_city", null)
        val cityChanged = qCity != null && !qCity.equals(activeCity, ignoreCase = true)
        cachedQiblaDegVal = if (prefs.contains("qibla_deg") && !cityChanged) {
            prefs.getFloat("qibla_deg", -1f).takeIf { it >= 0f }
        } else null
        hasCachedQiblaCoords = prefs.contains("qibla_lat") && prefs.contains("qibla_lng")
        if (hasCachedQiblaCoords) {
            cachedQiblaLat = prefs.getFloat("qibla_lat", 0f)
            cachedQiblaLng = prefs.getFloat("qibla_lng", 0f)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val sensorType = event.sensor.type
        if (sensorType == Sensor.TYPE_ACCELEROMETER) {
            System.arraycopy(event.values, 0, accelReading, 0, minOf(3, event.values.size))
            hasAccel = true
        } else if (sensorType == Sensor.TYPE_MAGNETIC_FIELD) {
            System.arraycopy(event.values, 0, magReading, 0, minOf(3, event.values.size))
            hasMag = true
        } else if (sensorType != Sensor.TYPE_ROTATION_VECTOR) {
            return
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastCompassEmitMs < 60L) return

        val ready = when (sensorType) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(compassRotMatrix, event.values)
                true
            }
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_MAGNETIC_FIELD -> {
                if (hasAccel && hasMag) {
                    SensorManager.getRotationMatrix(compassRotMatrix, null, accelReading, magReading)
                } else false
            }
            else -> false
        }
        if (!ready) return

        lastCompassEmitMs = nowElapsed
        SensorManager.getOrientation(compassRotMatrix, compassOrientation)
        var azimuth = ((Math.toDegrees(compassOrientation[0].toDouble()) % 360.0 + 360.0) % 360.0).toFloat()

        ensureQiblaMetaCached()
        if (hasCachedQiblaCoords) {
            val dayBucket = System.currentTimeMillis() / 86_400_000L
            val decKey = cachedQiblaLat.roundToInt().toString() + "|" + cachedQiblaLng.roundToInt() + "|" + dayBucket
            if (decKey != cachedDeclinationKey) {
                cachedDeclinationDeg = GeomagneticField(cachedQiblaLat, cachedQiblaLng, 0f, System.currentTimeMillis()).declination
                cachedDeclinationKey = decKey
            }
            azimuth = ((azimuth + cachedDeclinationDeg) % 360f + 360f) % 360f
        }

        val delta = ((azimuth - smoothedHeading + 540f) % 360f) - 180f
        smoothedHeading = ((smoothedHeading + delta * 0.25f) % 360f + 360f) % 360f

        val uiDelta = abs(((smoothedHeading - lastCompassUiHeading + 540f) % 360f) - 180f)
        if (uiDelta < 0.4f) return

        refreshCompassVisuals()
    }

    private fun refreshCompassVisuals() {
        lastCompassUiHeading = smoothedHeading
        val ar = isAr()
        val pal = appPalette(darkMode)
        ensureQiblaMetaCached()
        val qDeg = cachedQiblaDegVal

        qiblaCompassView?.updateCompass(qDeg, smoothedHeading, darkMode, isArScript())
        qiblaHeadingTv?.text = String.format(Locale.US, "%.0f° %s", smoothedHeading, cardinalDirection(smoothedHeading))

        if (qDeg != null) {
            val diff = ((qDeg - smoothedHeading + 540f) % 360f) - 180f
            val aligned = abs(diff) <= 5f
            qiblaGuidanceTv?.setTextColor(when {
                aligned && darkMode -> Color.parseColor("#6EE7B7")
                aligned -> pal.tealText
                else -> pal.text
            })
            qiblaGuidanceTv?.text = when {
                aligned -> AppLocale.tr(ar, "Facing Qibla", "أنت باتجاه القبلة")
                diff > 0f -> AppLocale.formatTurnGuidance(true, diff, ar)
                else -> AppLocale.formatTurnGuidance(false, abs(diff), ar)
            }
        } else {
            qiblaGuidanceTv?.setTextColor(pal.text)
            qiblaGuidanceTv?.text = AppLocale.tr(ar, "Lock GPS first", "حدّد الموقع عبر GPS أولاً")
        }
    }

    fun requestQiblaGpsOnce(city: String) {
        val ar = isAr()
        val targetCity = city.trim().ifEmpty { AlexandriaSchedule.savedPlaceName(this) }
        val hasFine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            pendingGpsPermCity = targetCity
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                302
            )
            return
        }

        val lm = locationManager
        val hasAnyProvider = lm != null && (
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            )
        if (!hasAnyProvider) {
            pendingGpsSettingsCity = targetCity
            AlertDialog.Builder(this)
                .setTitle(AppLocale.tr(ar, "Turn On GPS", "تفعيل GPS"))
                .setMessage(AppLocale.tr(ar, "Enable GPS once to lock Qibla for " + targetCity + ".", "فعّل GPS مرة لقفل اتجاه القبلة لـ " + AppLocale.trCityName(targetCity, true) + "."))
                .setPositiveButton(AppLocale.tr(ar, "Open GPS", "فتح الموقع")) { _, _ ->
                    runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }
                .setNegativeButton(AppLocale.tr(ar, "Cancel", "إلغاء")) { _, _ ->
                    pendingGpsSettingsCity = null
                    showQiblaError(AppLocale.tr(ar, "GPS off. Turn GPS on to set Qibla.", "GPS مغلق. فعّل الموقع لتحديد القبلة."))
                }
                .show()
            return
        }

        startSingleGpsFix(targetCity)
    }

    @SuppressLint("MissingPermission")
    private fun startSingleGpsFix(targetCity: String) {
        val ar = isAr()
        val lm = locationManager ?: run {
            showQiblaError(AppLocale.tr(ar, "Location unavailable", "الموقع غير متاح"))
            return
        }
        cancelActiveGps()

        val nowWall = System.currentTimeMillis()
        val recentCached = listOfNotNull(
            runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull(),
            runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
        ).filter {
            it.time in 1L..nowWall &&
                (nowWall - it.time) < 30L * 60_000L &&
                it.accuracy <= 1500f
        }.maxByOrNull { it.time }

        if (recentCached != null) {
            saveAndShowQiblaFromLocation(targetCity, recentCached)
            return
        }

        gpsLocating = true
        if (activeSection == "qibla") rebuildSectionBody()

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                cancelActiveGps()
                saveAndShowQiblaFromLocation(targetCity, location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        activeGpsListener = listener

        var requestedAny = false
        if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            if (runCatching { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 50f, listener, Looper.getMainLooper()) }.isSuccess) {
                requestedAny = true
            }
        }
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            if (runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 50f, listener, Looper.getMainLooper()) }.isSuccess) {
                requestedAny = true
            }
        }

        if (!requestedAny) {
            gpsLocating = false
            val cached = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
                ?: runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            if (cached != null) {
                saveAndShowQiblaFromLocation(targetCity, cached)
            } else {
                showQiblaError(AppLocale.tr(ar, "GPS unavailable", "إشارة GPS غير متاحة"))
            }
            return
        }

        val timeoutTask = Runnable {
            cancelActiveGps()
            val cached = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
                ?: runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            if (cached != null) {
                saveAndShowQiblaFromLocation(targetCity, cached)
            } else {
                if (activeSection == "qibla") rebuildSectionBody()
                showQiblaError(AppLocale.tr(ar, "GPS timeout. Try outdoors.", "انتهت مهلة GPS. جرّب بالخارج."))
            }
        }
        gpsTimeoutRunnable = timeoutTask
        mainHandler.postDelayed(timeoutTask, 12_000L)
    }

    private fun cancelActiveGps() {
        gpsLocating = false
        gpsTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        gpsTimeoutRunnable = null
        activeGpsListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        activeGpsListener = null
    }

    private fun saveAndShowQiblaFromLocation(city: String, location: Location) {
        val lat = location.latitude
        val lng = location.longitude
        val kaabaLat = Math.toRadians(21.422487)
        val kaabaLng = Math.toRadians(39.826206)
        val userLat = Math.toRadians(lat)
        val userLng = Math.toRadians(lng)
        val dLon = kaabaLng - userLng

        val y = sin(dLon)
        val x = cos(userLat) * tan(kaabaLat) - sin(userLat) * cos(dLon)
        val qiblaDeg = ((Math.toDegrees(atan2(y, x)) % 360.0) + 360.0) % 360.0

        val dLat = kaabaLat - userLat
        val havA = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(userLat) * cos(kaabaLat) * sin(dLon / 2.0) * sin(dLon / 2.0)
        val distKm = (6371.0 * 2.0 * atan2(sqrt(havA), sqrt(1.0 - havA))).roundToInt()

        getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
            .putString("qibla_city", city)
            .putFloat("qibla_deg", qiblaDeg.toFloat())
            .putInt("qibla_dist_km", distKm)
            .putFloat("qibla_lat", lat.toFloat())
            .putFloat("qibla_lng", lng.toFloat())
            .apply()

        cachedQiblaMetaKey = ""
        cachedDeclinationKey = ""
        lastCompassUiHeading = -999f
        if (activeSection == "qibla") rebuildSectionBody()
    }

    private fun showQiblaError(msg: String) {
        qiblaErrorTv?.text = msg
        qiblaErrorTv?.visibility = View.VISIBLE
    }

    private fun promptQiblaGpsIfCityChanged(newPlace: String) {
        val ar = isAr()
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val qCity = prefs.getString("qibla_city", "") ?: ""
        if (qCity.isNotEmpty() && !qCity.equals(newPlace, ignoreCase = true)) {
            AlertDialog.Builder(this)
                .setTitle(AppLocale.tr(ar, "City Changed", "تغيّرت المدينة"))
                .setMessage(AppLocale.tr(ar, "Update Qibla GPS for " + newPlace + "?", "تحديث اتجاه القبلة لـ " + AppLocale.trCityName(newPlace, true) + "؟"))
                .setPositiveButton(AppLocale.tr(ar, "Use GPS", "تحديد GPS")) { _, _ ->
                    switchSection("qibla")
                    requestQiblaGpsOnce(newPlace)
                }
                .setNegativeButton(AppLocale.tr(ar, "Later", "لاحقاً"), null)
                .show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 301) {
            lastPermSig = permissionSignature()
            AlarmScheduler.scheduleNextReminder(this)
            rebuildSectionBody()
            if (pendingPermWizardAfterNotif) {
                pendingPermWizardAfterNotif = false
                val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("perm_wizard_shown_v3", false)) {
                    prefs.edit().putBoolean("perm_wizard_shown_v3", true).apply()
                    val missing = missingAlarmPermissions(isAr())
                    if (missing.isNotEmpty()) {
                        openNextPermissionSetting(missing)
                    }
                }
            }
        } else if (requestCode == 302) {
            val city = pendingGpsPermCity
            pendingGpsPermCity = null
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED } && city != null) {
                requestQiblaGpsOnce(city)
            } else {
                showQiblaError(AppLocale.tr(isAr(), "Allow location to lock Qibla", "اسمح بالموقع لقفل اتجاه القبلة"))
            }
        }
    }

    private fun chooseRingtone() {
        val ar = isAr()
        val options = arrayOf(
            AppLocale.tr(ar, "Audio File", "ملف صوتي"),
            AppLocale.tr(ar, "System Alarm", "نغمة النظام")
        )
        AlertDialog.Builder(this)
            .setTitle(AppLocale.tr(ar, "Select Audio", "اختيار الصوت"))
            .setItems(options) { _, which ->
                if (which == 0) {
                    val filePicker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(filePicker, 402)
                } else {
                    val sysPicker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(sysPicker, 401)
                }
            }
            .show()
    }

    private fun onCustomRingtoneSelected(fileName: String, slot: String) {
        if (activeSection == "alarm") {
            rebuildSectionBody()
        }
        val ar = isAr()
        Toast.makeText(
            this,
            AppLocale.tr(ar, "Saved offline ✓ · ", "تم الحفظ بالهاتف ✓ · ") + fileName,
            Toast.LENGTH_SHORT
        ).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == 401 || requestCode == 402) {
            val uri: Uri? = if (requestCode == 402) {
                data.data
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                if (requestCode == 402) {
                    runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                }
                val fileName = resolveDisplayName(uri)
                val slot = pendingRingtoneSlot
                if (slot == "callback") {
                    val cb = customRingtoneCallback
                    customRingtoneCallback = null
                    cb?.invoke(uri.toString(), fileName)
                    Toast.makeText(
                        this,
                        AppLocale.tr(isAr(), "Saved offline ✓ · ", "تم الحفظ بالهاتف ✓ · ") + fileName,
                        Toast.LENGTH_SHORT
                    ).show()
                    return
                }
                val editor = getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
                when {
                    slot == "reminder" -> {
                        editor.putString("rem_tone_uri", uri.toString())
                        editor.putString("rem_tone_name", fileName)
                        editor.putString("rem_tone_sel", "reminder-custom")
                    }
                    slot == "fasting" -> {
                        editor.putString("fasting_tone_uri", uri.toString())
                        editor.putString("fasting_tone_name", fileName)
                        editor.putString("fasting_tone_sel", "fasting-custom")
                    }
                    slot == "default-adhan" -> {
                        editor.putString("default_adhan_uri", uri.toString())
                        editor.putString("default_adhan_name", fileName)
                        editor.putString("default_adhan_tone", "custom")
                    }
                    slot.startsWith("prayer-") -> {
                        val pid = slot.removePrefix("prayer-")
                        editor.putString("prayer_uri_" + pid, uri.toString())
                        editor.putString("prayer_name_" + pid, fileName)
                        editor.putString("adhan_sel_" + pid, "prayer-custom")
                    }
                    else -> {
                        editor.putString("ringtone_uri", uri.toString())
                        editor.putString("ringtone_name", fileName)
                        editor.putString("selected_tone", "custom")
                    }
                }
                editor.apply()
                if (slot == "reminder" || slot == "fasting") AlarmScheduler.scheduleNextReminder(this)
                onCustomRingtoneSelected(fileName, slot)
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val queried = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        val title = runCatching { RingtoneManager.getRingtone(this, uri)?.getTitle(this) }.getOrNull()
        return title?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: AppLocale.tr(isAr(), "Custom Ringtone", "نغمة مخصصة")
    }

    private fun isOnWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun isOnlineAny(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun checkWifiOrAskMobileData(onProceed: () -> Unit, onCancel: (() -> Unit)? = null) {
        val ar = isAr()
        val wifiOnly = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .getBoolean("wifi_only", true)
        if (isOnWifi() || (!wifiOnly && isOnlineAny())) {
            onProceed()
        } else {
            AlertDialog.Builder(this)
                .setTitle(AppLocale.tr(ar, "Wi-Fi Off", "الواي فاي غير متاح"))
                .setMessage(AppLocale.tr(ar, "Use mobile data for one sync?", "استخدام بيانات الهاتف لمزامنة واحدة؟"))
                .setPositiveButton(AppLocale.tr(ar, "Use Data", "سماح مرة")) { _, _ -> onProceed() }
                .setNegativeButton(AppLocale.tr(ar, "Cancel", "إلغاء")) { _, _ -> onCancel?.invoke() }
                .setOnCancelListener { onCancel?.invoke() }
                .show()
        }
    }

    private fun missingAlarmPermissions(ar: Boolean): List<Pair<String, Intent>> {
        val missing = ArrayList<Pair<String, Intent>>()
        val pkgUri = Uri.parse("package:" + packageName)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val postNotifMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (postNotifMissing || !nm.areNotificationsEnabled()) {
            val notifIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { data = pkgUri }
            }
            missing.add(
                Pair(
                    AppLocale.tr(ar, "Notifications", "الإشعارات"),
                    notifIntent
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) {
                missing.add(
                    Pair(
                        AppLocale.tr(ar, "Exact Alarms", "المنبهات الدقيقة"),
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply { data = pkgUri }
                    )
                )
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            missing.add(
                Pair(
                    AppLocale.tr(ar, "Display Over Apps", "الظهور فوق التطبيقات"),
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply { data = pkgUri }
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (!nm.canUseFullScreenIntent()) {
                missing.add(
                    Pair(
                        AppLocale.tr(ar, "Full-Screen Alarms", "تنبيهات ملء الشاشة"),
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply { data = pkgUri }
                    )
                )
            }
        }
        return missing
    }

    private fun permissionSignature(): String {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val postGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val notifOk = postGranted && nm.areNotificationsEnabled()
        val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else true
        val overlay = Settings.canDrawOverlays(this)
        val fsi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nm.canUseFullScreenIntent()
        } else true
        return "$notifOk|$exact|$overlay|$fsi"
    }

    private fun openNextPermissionSetting(missing: List<Pair<String, Intent>>) {
        val nextIntent = missing.firstOrNull()?.second ?: return
        val ok = runCatching { startActivity(nextIntent) }.isSuccess
        if (!ok) {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:" + packageName)
                })
            }
        }
    }

    private fun addPermissionBannerIfNeeded(parent: LinearLayout, pal: AppPalette) {
        val ar = isAr()
        val missing = missingAlarmPermissions(ar)
        if (missing.isEmpty()) return

        val bg = if (darkMode) Color.parseColor("#3B2810") else Color.parseColor("#FEF3C7")
        val bd = Color.parseColor("#F59E0B")
        val titleCol = if (darkMode) Color.parseColor("#FDE68A") else Color.parseColor("#92400E")
        val bodyCol = if (darkMode) Color.parseColor("#FCD34D") else Color.parseColor("#78350F")

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
            background = roundBox(this@MainActivity, bg, 14, bd, 1)
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(
            VectorIconView(this, "bell", bd, 2f),
            LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        )
        hdr.addView(makeLabel(this, AppLocale.tr(ar, "Enable Alarm Popup Over Apps", "فعّل ظهور المنبه فوق التطبيقات"), 16.5f, titleCol, bold = true).apply {
            setLineSpacing(0f, 1.2f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(hdr)
        card.addView(makeLabel(
            this,
            AppLocale.tr(ar, "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen.", "اسمح بالظهور فوق التطبيقات والمنبهات الدقيقة والبطارية ليعمل الأذان والمنبه دائماً فوراً."),
            14.5f,
            bodyCol
        ).apply {
            setLineSpacing(0f, 1.25f)
            setPadding(0, dp(this@MainActivity, 4), 0, dp(this@MainActivity, 6))
        })
        card.addView(makeLabel(
            this,
            missing.joinToString(" · ") { it.first },
            14.5f,
            titleCol,
            bold = true
        ).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, 0, 0, dp(this@MainActivity, 10))
        })

        val allowBtn = makeLabel(this, AppLocale.tr(ar, "Allow Now", "السماح الآن") + " (" + missing.first().first + ")", 15.5f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 10), dp(this@MainActivity, 12), dp(this@MainActivity, 10))
            background = roundBox(this@MainActivity, Color.parseColor("#D97706"), 10)
            setOnClickListener { openNextPermissionSetting(missing) }
        }
        card.addView(allowBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        parent.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(this@MainActivity, 10)
        })
    }

    private fun ensureAndroidPermissions() {
        lastPermSig = permissionSignature()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingPermWizardAfterNotif = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 301)
            return
        }

        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("perm_wizard_shown_v3", false)) {
            prefs.edit().putBoolean("perm_wizard_shown_v3", true).apply()
            val missing = missingAlarmPermissions(isAr())
            if (missing.isNotEmpty()) {
                openNextPermissionSetting(missing)
            }
        }
    }

    override fun onDestroy() {
        activeBottomSheet?.dismiss()
        cancelActiveGps()
        stopCompassSensors()
        TonePreviewPlayer.stop()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (activeBottomSheet?.isShowing == true) {
            activeBottomSheet?.dismiss()
            return
        }
        if (activeSection != "schedule") {
            switchSection("schedule")
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}
