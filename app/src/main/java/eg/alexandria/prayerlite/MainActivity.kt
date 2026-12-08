package eg.alexandria.prayerlite

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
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
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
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
    private var activeSection = "schedule" // schedule | alarm | quran | qibla | calendar
    private var scheduleSubView = "today" // today | week
    private var gearMenuOpen = false
    private var splashShowing = true

    private var pendingRingtoneSlot = "pre-prayer"
    private var playingPreviewKey: String? = null

    private var sensorManager: SensorManager? = null
    private var qiblaCompassWanted = false
    private var sensorsRegistered = false
    private var accelReading = FloatArray(3)
    private var magReading = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false
    private var smoothedHeading = 0f
    private var lastCompassEmitMs = 0L
    private var compassLowAcc = false
    private var compassAvailable = true

    private var locationManager: LocationManager? = null
    private var activeGpsListener: LocationListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var gpsTimeoutRunnable: Runnable? = null
    private var pendingGpsPermCity: String? = null
    private var pendingGpsSettingsCity: String? = null
    private var gpsLocating = false

    private var quranController: QuranReaderController? = null
    private var calendarController: HolidayCalendarController? = null

    private lateinit var rootFrame: FrameLayout
    private lateinit var rootScaffold: LinearLayout
    private lateinit var gearMenuOverlay: FrameLayout
    private var splashOverlay: LinearLayout? = null
    private lateinit var contentScroll: ScrollView
    private lateinit var contentContainer: LinearLayout
    private lateinit var quranHost: FrameLayout
    private lateinit var bottomNavBar: LinearLayout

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
            mainHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        darkMode = settings.getBoolean("dark_mode", false)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        quranController = QuranReaderController(this) {
            switchSection("schedule")
        }
        calendarController = HolidayCalendarController(this) {
            switchSection("schedule")
        }

        ensureAndroidPermissions()
        lastSyncedInfo = SntpSync.currentSyncInfo(this)

        rootFrame = FrameLayout(this).apply {
            fitsSystemWindows = true
        }
        rootScaffold = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        gearMenuOverlay = FrameLayout(this).apply {
            visibility = View.GONE
        }

        rootFrame.addView(rootScaffold, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        rootFrame.addView(gearMenuOverlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val splash = buildStartupSplashView()
        splashOverlay = splash
        rootFrame.addView(splash, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        setContentView(rootFrame)
        rebuildAllUi()

        mainHandler.postDelayed({
            val sView = splashOverlay
            if (sView != null && splashShowing) {
                sView.animate()
                    .alpha(0f)
                    .setDuration(450L)
                    .withEndAction {
                        splashShowing = false
                        sView.visibility = View.GONE
                        updateStatusBarStyle()
                    }
                    .start()
            }
        }, 2300L)

        thread(start = true) {
            runCatching {
                val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
                AlexandriaSchedule.ensureDefaultSchedule(this@MainActivity, nowMs)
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
                }
                AlarmScheduler.scheduleNext(this@MainActivity)
                runOnUiThread { rebuildSectionBody() }
            }
        }
    }

    private fun buildStartupSplashView(): LinearLayout {
        val splash = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0D5F56"))
            setPadding(dp(this@MainActivity, 24), dp(this@MainActivity, 24), dp(this@MainActivity, 24), dp(this@MainActivity, 24))
            isClickable = true
        }
        val badge = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundBox(this@MainActivity, Color.argb(28, 255, 255, 255), 24, Color.argb(78, 255, 255, 255), 1)
            elevation = dpf(this@MainActivity, 10f)
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dpf(this@MainActivity, 16f))
                }
            }
        }
        badge.addView(icon, LinearLayout.LayoutParams(dp(this@MainActivity, 64), dp(this@MainActivity, 64)))
        splash.addView(badge, LinearLayout.LayoutParams(dp(this@MainActivity, 96), dp(this@MainActivity, 96)).apply {
            bottomMargin = dp(this@MainActivity, 18)
        })

        ObjectAnimator.ofFloat(badge, "translationY", 0f, -dpf(this@MainActivity, 9f), 0f).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }

        splash.addView(makeLabel(this, "Prayer Times", 36f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
        })
        splash.addView(makeLabel(this, "GET READY TO PRAY", 13.5f, Color.parseColor("#FDE68A"), bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.22f
            setPadding(0, dp(this@MainActivity, 8), 0, 0)
        })
        return splash
    }

    @Suppress("DEPRECATION")
    private fun updateStatusBarStyle() {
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
                window.statusBarColor = Color.parseColor("#0F172A")
                decor.systemUiVisibility = decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
            else -> {
                window.statusBarColor = Color.WHITE
                decor.systemUiVisibility = decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }
    }

    override fun onResume() {
        super.onResume()
        mainHandler.removeCallbacks(tickRunnable)
        mainHandler.post(tickRunnable)
        if (qiblaCompassWanted) startCompassSensors()

        val waitingCity = pendingGpsSettingsCity
        if (waitingCity != null) {
            pendingGpsSettingsCity = null
            if (locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                startSingleGpsFix(waitingCity)
            } else {
                showQiblaError("GPS remained disabled. Enable GPS to lock the Qibla angle.")
            }
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(tickRunnable)
        stopCompassSensors()
        TonePreviewPlayer.stop()
        playingPreviewKey = null
        super.onPause()
    }

    private fun switchSection(target: String) {
        if (activeSection != target) {
            TonePreviewPlayer.stop()
            playingPreviewKey = null
        }
        gearMenuOpen = false
        gearMenuOverlay.visibility = View.GONE
        activeSection = target
        qiblaCompassWanted = (target == "qibla")
        if (qiblaCompassWanted) startCompassSensors() else stopCompassSensors()
        rebuildAllUi()
    }

    private fun toggleGearMenu() {
        gearMenuOpen = !gearMenuOpen
        if (!gearMenuOpen) {
            gearMenuOverlay.visibility = View.GONE
            return
        }
        val pal = appPalette(darkMode)
        gearMenuOverlay.removeAllViews()
        gearMenuOverlay.setOnClickListener {
            gearMenuOpen = false
            gearMenuOverlay.visibility = View.GONE
        }

        val menuCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(this@MainActivity, 6), 0, dp(this@MainActivity, 6))
            background = roundBox(this@MainActivity, pal.card, 16, pal.border, 1)
            elevation = dpf(this@MainActivity, 12f)
            isClickable = true
        }
        val menuItem = makeLabel(this, "Alarm & Tone", 14f, pal.text, medium = true).apply {
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 12), dp(this@MainActivity, 16), dp(this@MainActivity, 12))
            setOnClickListener {
                gearMenuOpen = false
                gearMenuOverlay.visibility = View.GONE
                switchSection("alarm")
            }
        }
        menuCard.addView(menuItem)

        gearMenuOverlay.addView(menuCard, FrameLayout.LayoutParams(
            dp(this@MainActivity, 192),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(this@MainActivity, 64)
            rightMargin = dp(this@MainActivity, 14)
        })
        gearMenuOverlay.visibility = View.VISIBLE
    }

    private fun rebuildAllUi() {
        val pal = appPalette(darkMode)
        updateStatusBarStyle()
        rootScaffold.removeAllViews()
        rootScaffold.setBackgroundColor(pal.bg)

        val isQuran = (activeSection == "quran")

        // Sticky White / Dark Top Header Bar matching App.tsx lines 977-1045
        if (!isQuran) {
            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 10), dp(this@MainActivity, 14), dp(this@MainActivity, 10))
                setBackgroundColor(pal.card)
            }

            // Left: 44dp rounded-2xl bordered box with Moon icon only (no text)
            val moonBox = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.card, 16, pal.border, 1)
                setOnClickListener {
                    darkMode = !darkMode
                    getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                        .edit().putBoolean("dark_mode", darkMode).apply()
                    rebuildAllUi()
                }
                addView(VectorIconView(
                    this@MainActivity,
                    "moon",
                    if (darkMode) Color.parseColor("#FCD34D") else pal.tealText,
                    1.9f,
                    if (darkMode) Color.argb(65, 252, 211, 77) else 0
                ), LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20)))
            }
            topBar.addView(moonBox, LinearLayout.LayoutParams(dp(this@MainActivity, 44), dp(this@MainActivity, 44)))

            // Center: Larger Mosque Logo + "Prayer Times" side-by-side & "GET READY TO PRAY" underneath
            val brandCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { switchSection("schedule") }
            }
            val logoRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val logoWrap = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, Color.parseColor("#0D5F56"), 14, pal.tealBorder, 1)
                elevation = dpf(this@MainActivity, 1f)
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_launcher)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, dpf(this@MainActivity, 13f))
                        }
                    }
                }, LinearLayout.LayoutParams(dp(this@MainActivity, 44), dp(this@MainActivity, 44)))
            }
            logoRow.addView(logoWrap, LinearLayout.LayoutParams(dp(this@MainActivity, 46), dp(this@MainActivity, 46)).apply {
                rightMargin = dp(this@MainActivity, 10)
            })
            logoRow.addView(makeLabel(this, "Prayer Times", 22f, pal.text, bold = true))
            brandCol.addView(logoRow)
            brandCol.addView(makeLabel(this, "GET READY TO PRAY", 10.5f, pal.tealText, bold = true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.17f
                setPadding(0, dp(this@MainActivity, 4), 0, 0)
            })
            topBar.addView(brandCol)

            // Right: 44dp rounded-2xl bordered box with Settings Gear Icon -> Dropdown ("Alarm & Tone")
            val gearBox = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(
                    this@MainActivity,
                    if (activeSection == "alarm") pal.tealSoft else pal.card,
                    16,
                    if (activeSection == "alarm") pal.tealBorder else pal.border,
                    1
                )
                setOnClickListener { toggleGearMenu() }
                addView(
                    VectorIconView(this@MainActivity, "settings", pal.tealText, 1.9f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20))
                )
            }
            topBar.addView(gearBox, LinearLayout.LayoutParams(dp(this@MainActivity, 44), dp(this@MainActivity, 44)))

            rootScaffold.addView(topBar)
            rootScaffold.addView(dividerLine(this, pal.border))
        }

        // Body Containers
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        contentScroll = ScrollView(this).apply {
            isFillViewport = true
            visibility = if (isQuran) View.GONE else View.VISIBLE
            addView(contentContainer)
        }
        quranHost = FrameLayout(this).apply {
            visibility = if (isQuran) View.VISIBLE else View.GONE
        }

        rootScaffold.addView(contentScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            if (isQuran) 0 else 0,
            if (isQuran) 0f else 1f
        ))
        rootScaffold.addView(quranHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            if (isQuran) 0 else 0,
            if (isQuran) 1f else 0f
        ))

        // Clean Flat 3-Tab Bottom Bar matching App.tsx lines 1294-1340
        if (!isQuran) {
            rootScaffold.addView(dividerLine(this, pal.border))
            bottomNavBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(pal.navBg)
                elevation = dpf(this@MainActivity, 8f)
            }
            val tabs = listOf(
                Triple("schedule", "Schedule", "calendar"),
                Triple("quran", "Quran", "book"),
                Triple("qibla", "Qibla", "compass")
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
                    addView(makeLabel(this@MainActivity, label, 11.5f, tint, medium = !active, bold = active).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(this@MainActivity, 3), 0, 0)
                    })
                }
                bottomNavBar.addView(item, LinearLayout.LayoutParams(0, dp(this@MainActivity, 60), 1f))
            }
            rootScaffold.addView(bottomNavBar)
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
                    )
                )
            }
            else -> buildScheduleUi(pal)
        }
    }

    private fun buildScheduleUi(pal: AppPalette) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 22))
        }

        val nowMs = SntpSync.exactInternetNowMs(this)
        val place = AlexandriaSchedule.savedPlaceName(this)
        val tzId = AlexandriaSchedule.savedTimezone(this)
        val tz = TimeZone.getTimeZone(tzId)
        val isDefaultPlace = place.lowercase(Locale.US).contains("alexandria")

        // ============================================================
        // CARD 1: CountdownHero (matching CountdownHero.tsx 1:1)
        // ============================================================
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 18))
            background = roundBox(this@MainActivity, pal.card, 24, pal.border, 1)
        }

        // Top Row: City · Date · Calendar Chip  |  Sync Internet Time
        val heroTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dateShortFmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).apply { timeZone = tz }
        val metaLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(this@MainActivity, 8)
            }
        }
        val dmTv = makeLabel(
            this,
            place + " · " + dateShortFmt.format(Date(nowMs)),
            13f,
            pal.text,
            medium = true
        ).also { heroDateMetaTv = it }
        metaLeft.addView(dmTv)

        val calRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(this@MainActivity, 6), 0, 0)
        }
        val calChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 9), dp(this@MainActivity, 5), dp(this@MainActivity, 10), dp(this@MainActivity, 5))
            background = roundBox(this@MainActivity, pal.tealSoft, 8, pal.tealBorder, 1)
            setOnClickListener { switchSection("calendar") }
            addView(
                VectorIconView(this@MainActivity, "calendar", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 14), dp(this@MainActivity, 14)).apply {
                    rightMargin = dp(this@MainActivity, 5)
                }
            )
            addView(makeLabel(this@MainActivity, "Calendar", 12f, pal.tealHeading, bold = true))
        }
        calRow.addView(calChip)
        metaLeft.addView(calRow)
        heroTopRow.addView(metaLeft)

        val syncBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 9), dp(this@MainActivity, 12), dp(this@MainActivity, 9))
            background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
            setOnClickListener { syncTimeManually() }
            addView(
                VectorIconView(this@MainActivity, "refresh", pal.text, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply {
                    rightMargin = dp(this@MainActivity, 6)
                }
            )
            addView(makeLabel(this@MainActivity, "Sync Internet Time", 12.5f, pal.text, bold = true))
        }
        heroTopRow.addView(syncBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 40)))
        heroCard.addView(heroTopRow)

        // Inset Search Container (#F7F8F6 light / #091124 dark, rounded-2xl 16dp)
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
            background = roundBox(this@MainActivity, pal.cardAlt, 16, pal.border, 1)
        }
        val inputShell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 12), dp(this@MainActivity, 4), dp(this@MainActivity, 10), dp(this@MainActivity, 4))
            background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
            addView(
                VectorIconView(this@MainActivity, "mappin", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply {
                    rightMargin = dp(this@MainActivity, 8)
                }
            )
        }
        val placeInput = EditText(this).apply {
            hint = "Enter city or place (e.g. Cairo, Mecca, London)"
            setText(place)
            textSize = 14.5f
            setTextColor(pal.text)
            setHintTextColor(pal.mutedText)
            setBackgroundColor(Color.TRANSPARENT)
            setSingleLine(true)
            layoutParams = LinearLayout.LayoutParams(0, dp(this@MainActivity, 38), 1f)
        }
        inputShell.addView(placeInput)
        searchBox.addView(inputShell)

        val actionSearchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(this@MainActivity, 8), 0, 0)
        }
        val getTimesBtn = Button(this).apply {
            text = "Get Times"
            isAllCaps = false
            textSize = 13.5f
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
            setTextColor(Color.WHITE)
            setPadding(dp(this@MainActivity, 16), 0, dp(this@MainActivity, 16), 0)
            background = roundBox(this@MainActivity, pal.teal, 12)
            setOnClickListener {
                val query = placeInput.text.toString().trim().ifEmpty { "Alexandria, Egypt" }
                isEnabled = false
                text = "Fetching..."
                syncFromPlaceInput(query)
            }
        }
        actionSearchRow.addView(getTimesBtn, LinearLayout.LayoutParams(
            if (isDefaultPlace) LinearLayout.LayoutParams.MATCH_PARENT else 0,
            dp(this@MainActivity, 44),
            if (isDefaultPlace) 0f else 1f
        ))

        if (!isDefaultPlace) {
            val resetBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 14), 0)
                background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
                setOnClickListener {
                    placeInput.setText("Alexandria, Egypt")
                    syncFromPlaceInput("Alexandria, Egypt")
                }
                addView(
                    VectorIconView(this@MainActivity, "rotate_ccw", pal.text, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 14), dp(this@MainActivity, 14)).apply {
                        rightMargin = dp(this@MainActivity, 6)
                    }
                )
                addView(makeLabel(this@MainActivity, "Alexandria", 13f, pal.text, bold = true))
            }
            actionSearchRow.addView(resetBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(this@MainActivity, 44)
            ).apply { leftMargin = dp(this@MainActivity, 8) })
        }
        searchBox.addView(actionSearchRow)
        heroCard.addView(searchBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@MainActivity, 14)
        })

        // Exact Internet Clock Display
        heroCard.addView(makeLabel(
            this,
            "Exact Internet Clock (" + place + " · " + tzId + ")",
            13f,
            pal.tealText,
            bold = true
        ).apply {
            setPadding(0, dp(this@MainActivity, 16), 0, dp(this@MainActivity, 4))
        })

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val cdv = makeLabel(this, "--:--:--", 38f, pal.text, bold = true, mono = true).apply {
            letterSpacing = -0.02f
        }.also { clockDigitsTv = it }
        val cpv = makeLabel(this, "AM", 16f, pal.mutedText, bold = true, mono = true).apply {
            setPadding(dp(this@MainActivity, 8), 0, 0, dp(this@MainActivity, 4))
        }.also { clockPeriodTv = it }
        timeRow.addView(cdv)
        timeRow.addView(cpv)
        heroCard.addView(timeRow)

        val cmv = makeLabel(this, buildSyncMetaLabel(), 12.5f, pal.subText).apply {
            setPadding(0, dp(this@MainActivity, 6), 0, dp(this@MainActivity, 14))
        }.also { clockMetaTv = it }
        heroCard.addView(cmv)

        // Next Alarm Inset Card inside Hero Card (#F7F8F6 light / #091124 dark, 16dp radius)
        val alarmInset = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14))
            background = roundBox(this@MainActivity, pal.cardAlt, 16, pal.border, 1)
        }
        val ringView = CountdownRingView(this).also { countdownRingView = it }
        alarmInset.addView(ringView, LinearLayout.LayoutParams(dp(this@MainActivity, 92), dp(this@MainActivity, 92)).apply {
            rightMargin = dp(this@MainActivity, 14)
        })
        val insetRight = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val cSub = makeLabel(this, "Next alarm", 12.5f, pal.subText, medium = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }.also { countdownSubTv = it }
        val cDig = makeLabel(this, "00:00:00", 28f, pal.text, bold = true, mono = true).apply {
            setPadding(0, dp(this@MainActivity, 2), 0, dp(this@MainActivity, 2))
        }.also { countdownDigitsTv = it }
        val cAdh = makeLabel(this, "", 12.5f, pal.tealText, medium = true).also { countdownAdhanTv = it }
        insetRight.addView(cSub)
        insetRight.addView(cDig)
        insetRight.addView(cAdh)
        alarmInset.addView(insetRight)
        heroCard.addView(alarmInset)

        // Hero Footer Divider + Method Name
        heroCard.addView(dividerLine(this, pal.borderLight, 16, 12))
        heroCard.addView(makeLabel(this, AlexandriaSchedule.savedMethodName(this), 12.5f, pal.mutedText))

        wrap.addView(heroCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(this@MainActivity, 16)
        })

        // ============================================================
        // CARD 2: PrayerListPanel (matching PrayerListPanel.tsx 1:1)
        // ============================================================
        val listCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 14))
            background = roundBox(this@MainActivity, pal.card, 24, pal.border, 1)
        }

        val shortCity = place.substringBefore(",").trim().ifEmpty { place }
        val hijri = AlexandriaSchedule.savedHijri(this).ifEmpty {
            NativeHolidays.formatHijriForEpochMs(nowMs, tzId)
        }
        val fullDateStr = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).apply { timeZone = tz }.format(Date(nowMs))

        listCard.addView(makeLabel(this, shortCity + " Prayer Schedule", 19f, pal.text, bold = true))
        listCard.addView(makeLabel(
            this,
            if (hijri.isNotEmpty()) hijri + " · " + fullDateStr else fullDateStr,
            14f,
            pal.tealHeading,
            bold = true
        ).apply {
            setPadding(0, dp(this@MainActivity, 4), 0, dp(this@MainActivity, 12))
        })

        // Segmented Pill Toggle: Today | 7-Day Cache
        val segTrack = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(this@MainActivity, 4), dp(this@MainActivity, 4), dp(this@MainActivity, 4), dp(this@MainActivity, 4))
            background = roundBox(this@MainActivity, pal.insetAlt, 12)
        }
        fun addModeTab(key: String, label: String) {
            val active = (scheduleSubView == key)
            val tabBtn = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(if (active) pal.text else pal.subText)
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 8), dp(this@MainActivity, 10), dp(this@MainActivity, 8))
                background = if (active) roundBox(this@MainActivity, pal.card, 9) else null
                setOnClickListener {
                    scheduleSubView = key
                    rebuildSectionBody()
                }
            }
            segTrack.addView(tabBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addModeTab("today", "Today")
        addModeTab("week", "7-Day Cache")
        listCard.addView(segTrack)
        listCard.addView(dividerLine(this, pal.borderLight, 14, 4))

        val weekRows = AlexandriaSchedule.loadWeekRows(this)
        val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val leadMin = settings.getInt("lead_minutes", 15).coerceIn(5, 60)
        val isFri = AlexandriaSchedule.isFridayInSavedZone(this, nowMs)
        val nextTarget = AlexandriaSchedule.nextAlarmTarget(this, nowMs, leadMin)
        val nextPid = nextTarget?.id

        if (scheduleSubView == "week") {
            // 7-Day Cache Summary Inset Box
            val sumBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14))
                background = roundBox(this@MainActivity, pal.cardAlt, 16, pal.border, 1)
            }
            val sumHdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }
            sumHdr.addView(
                VectorIconView(this, "hard_drive", pal.tealText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 20), dp(this@MainActivity, 20)).apply {
                    rightMargin = dp(this@MainActivity, 10)
                    topMargin = dp(this@MainActivity, 2)
                }
            )
            val sumCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            sumCol.addView(makeLabel(this, weekRows.size.toString() + " days stored offline locally", 15f, pal.text, bold = true))
            val lastSyncMs = getSharedPreferences("alex_schedule_prefs", Context.MODE_PRIVATE).getLong("last_sync_ms", 0L)
            val stampStr = if (lastSyncMs > 0L) {
                SimpleDateFormat("MMM d, hh:mm a", Locale.US).apply { timeZone = tz }.format(Date(lastSyncMs))
            } else {
                "Offline Ready"
            }
            sumCol.addView(makeLabel(this, "Downloaded: " + stampStr + " · Offline cache active", 12.5f, pal.subText).apply {
                setPadding(0, dp(this@MainActivity, 2), 0, 0)
            })
            sumHdr.addView(sumCol)
            sumBox.addView(sumHdr)

            val refreshCacheBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 14), 0)
                background = roundBox(this@MainActivity, pal.teal, 12)
                setOnClickListener { syncFromPlaceInput(place) }
                addView(
                    VectorIconView(this@MainActivity, "refresh", Color.WHITE, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { rightMargin = dp(this@MainActivity, 7) }
                )
                addView(makeLabel(this@MainActivity, "Refresh 7-Day Cache", 13.5f, Color.WHITE, bold = true))
            }
            sumBox.addView(refreshCacheBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 44)).apply {
                topMargin = dp(this@MainActivity, 12)
            })
            listCard.addView(sumBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@MainActivity, 10)
                bottomMargin = dp(this@MainActivity, 12)
            })

            // Scrollable 7-Day Table matching PrayerListPanel.tsx
            val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = true }
            val tbl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

            fun addTableRow(cells: List<String>, colWidths: List<Int>, isHeader: Boolean, highlight: Boolean) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(this@MainActivity, 6), dp(this@MainActivity, 10), dp(this@MainActivity, 6), dp(this@MainActivity, 10))
                    if (highlight) {
                        background = roundBox(this@MainActivity, pal.tealSoft, 8)
                    }
                }
                cells.forEachIndexed { idx, txt ->
                    r.addView(makeLabel(
                        this,
                        txt,
                        if (isHeader) 12.5f else 12.5f,
                        if (isHeader) pal.mutedText else pal.text,
                        bold = isHeader || highlight,
                        mono = !isHeader && idx > 0
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, colWidths[idx]), LinearLayout.LayoutParams.WRAP_CONTENT)
                    })
                }
                tbl.addView(r)
                tbl.addView(dividerLine(this, if (isHeader) pal.border else pal.borderLight))
            }

            val widths = listOf(102, 66, 68, 122, 64, 72, 64)
            addTableRow(
                listOf("Date", "Fajr", "Sunrise", "Dhuhr / Jumu'ah", "Asr", "Maghrib", "Isha"),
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
                val dhuhrVal = dayObj.optString("Dhuhr") + if (rowFri) " (Jum.)" else ""
                addTableRow(
                    listOf(
                        (if (rowFri) "Fri · " else "") + dk.takeLast(5),
                        dayObj.optString("Fajr"),
                        dayObj.optString("Sunrise", AlexandriaSchedule.savedSunrise(this)),
                        dhuhrVal,
                        dayObj.optString("Asr"),
                        dayObj.optString("Maghrib"),
                        dayObj.optString("Isha")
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

            fun addPrayerRow(pid: String, titleEn: String, titleAr: String, raw24: String, isSunriseBackup: Boolean = false, showDividerAfter: Boolean = true) {
                val srArmed = if (isSunriseBackup) AlexandriaSchedule.isSunriseBackupArmedToday(this, nowMs) else false
                val armed = if (isSunriseBackup) srArmed else settings.getBoolean("enabled_" + pid, true)
                val isUpcoming = (nextPid == pid) && ((isSunriseBackup && srArmed) || (!isSunriseBackup && armed))

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 14), dp(this@MainActivity, 10), dp(this@MainActivity, 14))
                    when {
                        isUpcoming && isSunriseBackup -> background = roundBox(this@MainActivity, pal.goldBg, 16, pal.goldBorder, 1)
                        isUpcoming -> background = roundBox(this@MainActivity, pal.tealSoft, 16, pal.tealBorder, 1)
                    }
                }

                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        rightMargin = dp(this@MainActivity, 8)
                    }
                }
                val titleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val enTv = makeLabel(this, titleEn, 17f, pal.text, bold = true)
                val arTv = makeLabel(this, "  " + titleAr, 15.5f, pal.mutedText)
                if (pid == "Dhuhr") {
                    dhuhrTitleTv = enTv
                    dhuhrArTv = arTv
                }
                titleRow.addView(enTv)
                titleRow.addView(arTv)

                if (isSunriseBackup) {
                    val sbTag = makeLabel(
                        this,
                        if (srArmed) "  · Backup Armed" else "  · Inactive",
                        12f,
                        if (srArmed) pal.goldText else pal.mutedText,
                        bold = true
                    ).also { sunriseBadgeTv = it }
                    titleRow.addView(sbTag)
                } else if (isUpcoming) {
                    titleRow.addView(makeLabel(this, "  · Next", 13f, pal.tealText, bold = true))
                }
                leftCol.addView(titleRow)

                val subStr = if (isSunriseBackup) {
                    if (srArmed) {
                        "Alarm " + subtractMinsFormatted(raw24, leadMin) + " (−" + leadMin + "m) · Fajr missed"
                    } else {
                        "Standby · Activates only if Fajr unstopped"
                    }
                } else {
                    if (armed) "Alarm " + subtractMinsFormatted(raw24, leadMin) + " (−" + leadMin + "m)" else "Alarm muted"
                }
                val subTv = makeLabel(this, subStr, 12.5f, pal.mutedText, mono = true).apply {
                    setPadding(0, dp(this@MainActivity, 3), 0, 0)
                }
                if (isSunriseBackup) sunriseSubTv = subTv
                leftCol.addView(subTv)
                row.addView(leftCol)

                row.addView(makeLabel(
                    this,
                    format24To12(raw24),
                    16.5f,
                    pal.text,
                    bold = true,
                    mono = true
                ).apply { setPadding(0, 0, dp(this@MainActivity, 12), 0) })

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
                            AlarmScheduler.scheduleNext(this@MainActivity)
                            rebuildSectionBody()
                        }
                    )
                }
                row.addView(pill, LinearLayout.LayoutParams(dp(this@MainActivity, 54), dp(this@MainActivity, 32)))

                listCard.addView(row)
                if (showDividerAfter) {
                    listCard.addView(dividerLine(this, pal.borderLight))
                }
            }

            addPrayerRow("Fajr", "Fajr", "الفجر", todayRow.optString("Fajr", "05:05"))
            addPrayerRow("Sunrise", "Sunrise", "الشروق", srStr, isSunriseBackup = true)
            addPrayerRow(
                "Dhuhr",
                if (isFri) "Al-Jumu'ah" else "Dhuhr",
                if (isFri) "الجمعة" else "الظهر",
                todayRow.optString("Dhuhr", "11:51")
            )
            addPrayerRow("Asr", "Asr", "العصر", todayRow.optString("Asr", "14:38"))
            addPrayerRow("Maghrib", "Maghrib", "المغرب", todayRow.optString("Maghrib", "16:59"))
            addPrayerRow("Isha", "Isha", "العشاء", todayRow.optString("Isha", "18:21"), showDividerAfter = false)
        }

        wrap.addView(listCard)
        contentContainer.addView(wrap)
        updateLiveScheduleViews()
    }

    private fun buildAlarmSettingsUi(pal: AppPalette) {
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 24))
        }

        val curDur = prefs.getInt("duration_minutes", 2).let { if (it == 4 || it == 6) it else 2 }
        val curLead = prefs.getInt("lead_minutes", 15).coerceIn(5, 60)
        val selectedPreTone = prefs.getString("selected_tone", "medina") ?: "medina"
        val defAdhanTone = prefs.getString("default_adhan_tone", "medina") ?: "medina"
        val maxVol = prefs.getInt("max_volume", 85).coerceIn(20, 100)

        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 20))
            background = roundBox(this@MainActivity, pal.card, 24, pal.border, 1)
        }

        // Card Header
        val hdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val hdrTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(this@MainActivity, 8)
            }
        }
        hdrLeft.addView(makeLabel(this, "Alarm Rules & Ringtone", 19f, pal.text, bold = true))
        hdrLeft.addView(makeLabel(
            this,
            "Rings " + curDur + " minutes max · Stops early only with your special code",
            12.5f,
            pal.subText
        ).apply { setPadding(0, dp(this@MainActivity, 3), 0, 0) })
        hdrTop.addView(hdrLeft)

        val backBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 11), dp(this@MainActivity, 8), dp(this@MainActivity, 12), dp(this@MainActivity, 8))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
            setOnClickListener { switchSection("schedule") }
            addView(
                VectorIconView(this@MainActivity, "arrow_left", pal.subText, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply { rightMargin = dp(this@MainActivity, 5) }
            )
            addView(makeLabel(this@MainActivity, "Schedule", 13f, pal.text, bold = true))
        }
        hdrTop.addView(backBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 40)))
        hdrRow.addView(hdrTop)
        mainCard.addView(hdrRow)
        mainCard.addView(dividerLine(this, pal.borderLight, 16, 16))

        // 1. Alarm timing before each prayer (4 options in 2x2 grid on mobile matching AlarmSettingsPanel.tsx)
        mainCard.addView(makeLabel(this, "Alarm timing before each prayer", 15.5f, pal.text, bold = true))
        mainCard.addView(makeLabel(
            this,
            "Default is 15 minutes before prayer time. Auto-stops after " + curDur + " minutes.",
            12.5f,
            pal.subText
        ).apply { setPadding(0, dp(this@MainActivity, 3), 0, dp(this@MainActivity, 12)) })

        val leadOptions = listOf(10, 15, 20, 30)
        for (chunk in leadOptions.chunked(2)) {
            val gRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEachIndexed { idx, m ->
                val active = (curLead == m)
                gRow.addView(makeLabel(this, "−" + m + " min", 13.5f, if (active) Color.WHITE else pal.text, bold = true, mono = true).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(this@MainActivity, if (active) pal.teal else pal.card, 12, if (active) pal.teal else pal.border, 1)
                    setOnClickListener {
                        prefs.edit().putInt("lead_minutes", m).apply()
                        AlarmScheduler.scheduleNext(this@MainActivity)
                        rebuildSectionBody()
                    }
                }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 46), 1f).apply {
                    if (idx == 0) rightMargin = dp(this@MainActivity, 8)
                })
            }
            mainCard.addView(gRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 8)
            })
        }

        mainCard.addView(dividerLine(this, pal.borderLight, 10, 16))

        // 2. Alarm rule options (2 min, 4 min, 6 min) + Centered Test Alarm button
        mainCard.addView(makeLabel(this, "Alarm rule options", 15.5f, pal.text, bold = true))
        mainCard.addView(makeLabel(this, "Choose maximum ring duration (2 min, 4 min, or 6 min).", 12.5f, pal.subText).apply {
            setPadding(0, dp(this@MainActivity, 3), 0, dp(this@MainActivity, 12))
        })
        val durRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(2, 4, 6).forEachIndexed { idx, d ->
            val active = (curDur == d)
            durRow.addView(makeLabel(this, d.toString() + " min", 14f, if (active) Color.WHITE else pal.text, bold = true, mono = true).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, if (active) pal.teal else pal.card, 16, if (active) pal.teal else pal.border, 1)
                setOnClickListener {
                    prefs.edit().putInt("duration_minutes", d).apply()
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    rebuildSectionBody()
                }
            }, LinearLayout.LayoutParams(0, dp(this@MainActivity, 48), 1f).apply {
                if (idx < 2) rightMargin = dp(this@MainActivity, 8)
            })
        }
        mainCard.addView(durRow)

        val testBtnWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(this@MainActivity, 16), 0, 0)
        }
        val testBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(this@MainActivity, 24), 0, dp(this@MainActivity, 24), 0)
            background = roundBox(this@MainActivity, if (darkMode) pal.teal else Color.parseColor("#0F172A"), 16)
            elevation = dpf(this@MainActivity, 3f)
            setOnClickListener {
                startActivity(Intent(this@MainActivity, AlarmActivity::class.java).apply {
                    putExtra("prayer_name", "Fajr (Test)")
                    putExtra("alarm_mode", "pre")
                    putExtra("duration_minutes", curDur)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            addView(VectorIconView(this@MainActivity, "bell", Color.WHITE, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18)).apply { rightMargin = dp(this@MainActivity, 8) })
            addView(makeLabel(this@MainActivity, "Test Alarm", 14.5f, Color.WHITE, bold = true))
        }
        testBtnWrap.addView(testBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 48)))
        mainCard.addView(testBtnWrap)

        mainCard.addView(dividerLine(this, pal.borderLight, 18, 16))

        // 3. Special Stop Code
        val codeTitleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        codeTitleRow.addView(VectorIconView(this, "lock", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { rightMargin = dp(this@MainActivity, 7) })
        codeTitleRow.addView(makeLabel(this, "Special Stop Code", 15.5f, pal.text, bold = true))
        mainCard.addView(codeTitleRow)
        mainCard.addView(makeLabel(this, "Use digits (e.g. 1234) for an instant one-hand keypad when the alarm rings", 12.5f, pal.subText).apply {
            setPadding(0, dp(this@MainActivity, 3), 0, dp(this@MainActivity, 12))
        })

        val codeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val codeInput = EditText(this).apply {
            setText(prefs.getString("stop_code", "1234") ?: "1234")
            inputType = InputType.TYPE_CLASS_TEXT
            typeface = Typeface.MONOSPACE
            textSize = 15f
            setTextColor(pal.text)
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 8), dp(this@MainActivity, 14), dp(this@MainActivity, 8))
            background = roundBox(this@MainActivity, pal.cardAlt, 12, pal.border, 1)
        }
        val saveCodeBtn = makeLabel(this, "Save Code", 13.5f, pal.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(this@MainActivity, 16), 0, dp(this@MainActivity, 16), 0)
            background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
            setOnClickListener {
                val clean = codeInput.text.toString().trim().ifEmpty { "1234" }
                prefs.edit().putString("stop_code", clean).apply()
                codeInput.setText(clean)
                AlertDialog.Builder(this@MainActivity)
                    .setMessage("Stop code saved: " + clean)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
        codeRow.addView(codeInput, LinearLayout.LayoutParams(0, dp(this@MainActivity, 46), 1f).apply { rightMargin = dp(this@MainActivity, 8) })
        codeRow.addView(saveCodeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 46)))
        mainCard.addView(codeRow)

        mainCard.addView(dividerLine(this, pal.borderLight, 18, 16))

        // Helper for grouped Radio Ringtone List matching AlarmSettingsPanel.tsx lines 329-439
        val builtinTones = listOf(
            Triple("medina", "Soft Medina Chime", "Warm gentle synthesized chime ideal before dawn"),
            Triple("bell", "Classic Morning Bell", "Clear triple-note wake-up bell"),
            Triple("ascending", "Gentle Ascending Call", "Gradual rising three-note melody")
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
                background = roundBox(this@MainActivity, pal.card, 16, pal.border, 1)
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
                    setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 12), dp(this@MainActivity, 12), dp(this@MainActivity, 12))
                    if (isSel) setBackgroundColor(pal.tealSoft)
                    setOnClickListener { onSelectTone(tKey) }
                }

                // Custom radio circle (20dp ring + 8dp white center dot)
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
                    rightMargin = dp(this@MainActivity, 12)
                })

                val txtCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        rightMargin = dp(this@MainActivity, 8)
                    }
                }
                txtCol.addView(makeLabel(this, tTitle, 14f, pal.text, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                txtCol.addView(makeLabel(this, tDesc, 11.5f, pal.mutedText).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                row.addView(txtCol)

                val playBtn = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
                    setOnClickListener { toggleTonePreview(pKey, slotKey, tKey, maxVol) }
                    addView(
                        VectorIconView(this@MainActivity, if (isPlaying) "stop" else "play", if (isPlaying) pal.tealText else pal.text, 2f),
                        LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
                    )
                }
                row.addView(playBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 36), dp(this@MainActivity, 36)))

                if (isCustomRow) {
                    val delBtn = LinearLayout(this).apply {
                        gravity = Gravity.CENTER
                        background = roundBox(this@MainActivity, pal.card, 12, pal.dangerBorder, 1)
                        setOnClickListener { onDeleteCustom() }
                        addView(
                            VectorIconView(this@MainActivity, "trash", pal.dangerText, 1.9f),
                            LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
                        )
                    }
                    row.addView(delBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 36), dp(this@MainActivity, 36)).apply {
                        leftMargin = dp(this@MainActivity, 6)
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
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 9), dp(this@MainActivity, 14), dp(this@MainActivity, 9))
            background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
            setOnClickListener { onClick() }
            addView(VectorIconView(this@MainActivity, "upload", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply { rightMargin = dp(this@MainActivity, 7) })
            addView(makeLabel(this@MainActivity, "Choose File", 13f, pal.text, bold = true))
        }

        // 4. Choose Alarm Ringtone (Pre-prayer)
        val preHdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val preCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(this@MainActivity, 8) }
        }
        preCol.addView(makeLabel(this, "Choose Alarm Ringtone", 15.5f, pal.text, bold = true))
        preCol.addView(makeLabel(this, "Pre-prayer alert · Select a built-in chime or upload your own audio file.", 12.5f, pal.subText).apply {
            setPadding(0, dp(this@MainActivity, 2), 0, 0)
        })
        preHdr.addView(preCol)
        preHdr.addView(makeUploadButton { pendingRingtoneSlot = "pre-prayer"; chooseRingtone() })
        mainCard.addView(preHdr)

        val customPreName = prefs.getString("ringtone_name", null)
        mainCard.addView(
            buildRadioRingtoneList(
                customPreName,
                selectedPreTone,
                "pre-",
                "pre-prayer",
                "Selected audio file · Saved offline",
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
                topMargin = dp(this@MainActivity, 12)
                bottomMargin = dp(this@MainActivity, 10)
            }
        )

        val preToneDisplay = if (selectedPreTone == "custom" && !customPreName.isNullOrEmpty()) customPreName
        else builtinTones.firstOrNull { it.first == selectedPreTone }?.second ?: "Soft Medina Chime"
        mainCard.addView(makeLabel(this, "Selected ringtone: " + preToneDisplay, 13.5f, pal.tealText, bold = true).apply {
            setPadding(0, 0, 0, dp(this@MainActivity, 10))
        })

        // Gentle fade-in + Volume Slider + Wi-Fi Only
        val fadeCheck = CheckBox(this).apply {
            isChecked = prefs.getBoolean("gentle_fade_in", true)
            text = "  Gentle 12s volume fade-in (great for Fajr)"
            textSize = 13.5f
            setTextColor(pal.text)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("gentle_fade_in", checked).apply() }
        }
        mainCard.addView(fadeCheck)

        val volRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(this@MainActivity, 8), 0, dp(this@MainActivity, 6))
        }
        volRow.addView(VectorIconView(this, "volume", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { rightMargin = dp(this@MainActivity, 8) })
        volRow.addView(makeLabel(this, "Volume", 13.5f, pal.subText, medium = true).apply { setPadding(0, 0, dp(this@MainActivity, 8), 0) })
        val volPctTv = makeLabel(this, maxVol.toString() + "%", 13.5f, pal.text, bold = true, mono = true)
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
        volRow.addView(volPctTv, LinearLayout.LayoutParams(dp(this@MainActivity, 46), LinearLayout.LayoutParams.WRAP_CONTENT))
        mainCard.addView(volRow)

        mainCard.addView(dividerLine(this, pal.borderLight, 10, 10))
        val wifiRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val wifiCheck = CheckBox(this).apply {
            isChecked = prefs.getBoolean("wifi_only", true)
            text = "  Sync clock & 7-day schedule on Wi-Fi only"
            textSize = 13.5f
            setTextColor(pal.text)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("wifi_only", checked).apply() }
        }
        wifiRow.addView(VectorIconView(this, "wifi", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { rightMargin = dp(this@MainActivity, 4) })
        wifiRow.addView(wifiCheck)
        mainCard.addView(wifiRow)

        mainCard.addView(dividerLine(this, pal.borderLight, 16, 16))

        // 7. Choose Default Adhan Ringtone
        val defHdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val defCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(this@MainActivity, 8) }
        }
        val defTitleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        defTitleRow.addView(VectorIconView(this, "music", pal.tealText, 2f), LinearLayout.LayoutParams(dp(this@MainActivity, 16), dp(this@MainActivity, 16)).apply { rightMargin = dp(this@MainActivity, 6) })
        defTitleRow.addView(makeLabel(this, "Choose default Adhan ringtone", 15.5f, pal.text, bold = true))
        defCol.addView(defTitleRow)
        defCol.addView(makeLabel(this, "Select a built-in chime or audio file as the default Adhan at every prayer time.", 12.5f, pal.subText).apply {
            setPadding(0, dp(this@MainActivity, 2), 0, 0)
        })
        defHdr.addView(defCol)
        defHdr.addView(makeUploadButton { pendingRingtoneSlot = "default-adhan"; chooseRingtone() })
        mainCard.addView(defHdr)

        val defAdhanName = prefs.getString("default_adhan_name", null)
        mainCard.addView(
            buildRadioRingtoneList(
                defAdhanName,
                defAdhanTone,
                "adhan-def-",
                "default-adhan",
                "Default Adhan audio file · Plays in full",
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
                topMargin = dp(this@MainActivity, 12)
                bottomMargin = dp(this@MainActivity, 10)
            }
        )

        val defToneDisplay = if (defAdhanTone == "custom" && !defAdhanName.isNullOrEmpty()) defAdhanName
        else builtinTones.firstOrNull { it.first == defAdhanTone }?.second ?: "Soft Medina Chime"
        mainCard.addView(makeLabel(this, "Selected default Adhan: " + defToneDisplay, 13.5f, pal.tealText, bold = true))

        mainCard.addView(dividerLine(this, pal.borderLight, 18, 16))

        // 8. Per-Prayer Ringtone Customization
        mainCard.addView(makeLabel(this, "Per-Prayer Ringtone Customization", 15.5f, pal.text, bold = true))
        mainCard.addView(makeLabel(
            this,
            "Assign the default Adhan or any other audio file you select to each prayer.",
            12.5f,
            pal.subText
        ).apply { setPadding(0, dp(this@MainActivity, 3), 0, dp(this@MainActivity, 12)) })

        val prayersMeta = listOf(
            Triple("Fajr", "الفجر", "Fa"),
            Triple("Dhuhr", "الظهر", "Dh"),
            Triple("Asr", "العصر", "As"),
            Triple("Maghrib", "المغرب", "Ma"),
            Triple("Isha", "العشاء", "Is")
        )
        for ((pid, pAr, pAbbr) in prayersMeta) {
            val sel = prefs.getString("adhan_sel_" + pid, "default") ?: "default"
            val pFile = prefs.getString("prayer_name_" + pid, null)
            val activeLabel = when {
                sel == "prayer-custom" && !pFile.isNullOrEmpty() -> pFile
                sel == "medina" -> "Soft Medina Chime"
                sel == "bell" -> "Classic Morning Bell"
                sel == "ascending" -> "Gentle Ascending Call"
                else -> "Default Adhan (" + defToneDisplay + ")"
            }
            val pSlotKey = "prayer-" + pid
            val pCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 12), dp(this@MainActivity, 14), dp(this@MainActivity, 12))
                background = roundBox(this@MainActivity, pal.cardAlt, 16, pal.border, 1)
            }
            val pTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val avatar = makeLabel(this, pAbbr, 13.5f, pal.tealText, bold = true).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.tealSoft, 12, pal.tealBorder, 1)
            }
            pTop.addView(avatar, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)).apply {
                rightMargin = dp(this@MainActivity, 10)
            })
            val pInfo = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            pInfo.addView(makeLabel(this, pid + "  (" + pAr + ")", 14f, pal.text, bold = true))
            pInfo.addView(makeLabel(this, "Active: " + activeLabel, 11.5f, pal.mutedText).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            pTop.addView(pInfo)
            pCard.addView(pTop)

            val pCtrls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(this@MainActivity, 10), 0, 0)
            }
            val tonePickerPill = makeLabel(
                this,
                if (sel == "default") "Default Adhan" else activeLabel,
                12f,
                pal.text,
                bold = true
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 8), dp(this@MainActivity, 10), dp(this@MainActivity, 8))
                background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
                setOnClickListener {
                    val optKeys = mutableListOf("default", "medina", "bell", "ascending")
                    val optLabels = mutableListOf(
                        "Default Adhan (" + defToneDisplay + ")",
                        "Soft Medina Chime",
                        "Classic Morning Bell",
                        "Gentle Ascending Call"
                    )
                    if (!pFile.isNullOrEmpty()) {
                        optKeys.add(1, "prayer-custom")
                        optLabels.add(1, "File: " + pFile)
                    }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(pid + " Adhan Tone")
                        .setItems(optLabels.toTypedArray()) { _, which ->
                            prefs.edit().putString("adhan_sel_" + pid, optKeys[which]).apply()
                            rebuildSectionBody()
                        }
                        .show()
                }
            }
            pCtrls.addView(tonePickerPill, LinearLayout.LayoutParams(0, dp(this@MainActivity, 38), 1f).apply {
                rightMargin = dp(this@MainActivity, 6)
            })

            val chooseBtn = makeUploadButton { pendingRingtoneSlot = pSlotKey; chooseRingtone() }
            pCtrls.addView(chooseBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38)).apply {
                rightMargin = dp(this@MainActivity, 6)
            })

            if (!pFile.isNullOrEmpty()) {
                val delBtn = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(this@MainActivity, pal.card, 12, pal.dangerBorder, 1)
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
                    rightMargin = dp(this@MainActivity, 6)
                })
            }

            val pPlayBtn = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                background = roundBox(this@MainActivity, pal.card, 12, pal.border, 1)
                setOnClickListener { toggleTonePreview(pSlotKey, pSlotKey, defAdhanTone, maxVol) }
                addView(
                    VectorIconView(this@MainActivity, if (playingPreviewKey == pSlotKey) "stop" else "play", if (playingPreviewKey == pSlotKey) pal.tealText else pal.text, 2f),
                    LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15))
                )
            }
            pCtrls.addView(pPlayBtn, LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38)))
            pCard.addView(pCtrls)

            mainCard.addView(pCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 10)
            })
        }

        wrap.addView(mainCard)
        contentContainer.addView(wrap)
    }

    private fun cardinalDirection(deg: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg % 360f + 360f) % 360f) / 45f).roundToInt() % 8
        return dirs[idx]
    }

    private fun buildQiblaUi(pal: AppPalette) {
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
            setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 24))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 18), dp(this@MainActivity, 20))
            background = roundBox(this@MainActivity, pal.card, 24, pal.border, 1)
        }

        // Top Bar: Qibla Compass + Offline GPS lock | Open GPS Once button
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(this@MainActivity, 8)
            }
        }
        titleCol.addView(makeLabel(this, "Qibla Compass", 19f, pal.text, bold = true))
        titleCol.addView(makeLabel(this, "Offline GPS lock · " + activeCity, 12.5f, pal.mutedText).apply {
            setPadding(0, dp(this@MainActivity, 2), 0, 0)
        })
        topRow.addView(titleCol)

        val gpsHeaderBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@MainActivity, 12), 0, dp(this@MainActivity, 12), 0)
            background = roundBox(this@MainActivity, pal.teal, 12)
            setOnClickListener {
                qiblaErrorTv?.visibility = View.GONE
                requestQiblaGpsOnce(activeCity)
            }
            addView(
                VectorIconView(this@MainActivity, if (isLocked) "rotate_ccw" else "gps", Color.WHITE, 2f),
                LinearLayout.LayoutParams(dp(this@MainActivity, 15), dp(this@MainActivity, 15)).apply { rightMargin = dp(this@MainActivity, 6) }
            )
            addView(makeLabel(
                this@MainActivity,
                when {
                    gpsLocating -> "Reading GPS..."
                    isLocked -> "Update GPS"
                    else -> "Open GPS Once"
                },
                13f,
                Color.WHITE,
                bold = true
            ))
        }
        topRow.addView(gpsHeaderBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 42)))
        card.addView(topRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(dividerLine(this, pal.borderLight, 14, 14))

        // Amber GPS Prompt Box when unlocked or city changed
        if (!isLocked) {
            val promptBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14), dp(this@MainActivity, 14))
                background = roundBox(this@MainActivity, pal.goldBg, 16, pal.goldBorder, 1)
            }
            val promptHeading = if (cityChanged) "Location changed to " + activeCity else "GPS angle needed once for " + activeCity
            promptBox.addView(makeLabel(this, promptHeading, 14f, pal.text, bold = true))
            promptBox.addView(makeLabel(
                this,
                "Open GPS once to lock your city's Qibla angle from North. GPS turns off immediately after and uses zero mobile data.",
                12.5f,
                pal.subText
            ).apply { setPadding(0, dp(this@MainActivity, 4), 0, dp(this@MainActivity, 10)) })

            val useGpsBtn = makeLabel(
                this,
                if (gpsLocating) "Locking GPS..." else "Use GPS Once",
                13.5f,
                if (darkMode) Color.parseColor("#0F172A") else Color.WHITE,
                bold = true
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(this@MainActivity, 16), 0, dp(this@MainActivity, 16), 0)
                background = roundBox(this@MainActivity, if (darkMode) Color.parseColor("#FBBF24") else Color.parseColor("#0F172A"), 12)
                setOnClickListener {
                    qiblaErrorTv?.visibility = View.GONE
                    requestQiblaGpsOnce(activeCity)
                }
            }
            promptBox.addView(useGpsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 42)))
            card.addView(promptBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 14)
            })
        }

        val qErr = makeLabel(this, "", 12.5f, pal.dangerText, bold = true).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(this@MainActivity, 10))
        }.also { qiblaErrorTv = it }
        card.addView(qErr)

        // Astrolabe & Illuminated Mihrab Qibla Dial
        val qCompass = QiblaCompassView(this).apply {
            updateCompass(lockedDeg, smoothedHeading, darkMode)
        }.also { qiblaCompassView = it }
        card.addView(qCompass, LinearLayout.LayoutParams(dp(this@MainActivity, 284), dp(this@MainActivity, 284)).apply {
            topMargin = dp(this@MainActivity, 4)
            bottomMargin = dp(this@MainActivity, 12)
        })

        // Live Alignment Guidance
        val qGuide = makeLabel(this, "Lock GPS once to locate Qibla", 16.5f, pal.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(this@MainActivity, 14))
        }.also { qiblaGuidanceTv = it }
        card.addView(qGuide)

        card.addView(dividerLine(this, pal.border, 0, 14))

        // Clean 3-Column Unboxed Typographic Telemetry Strip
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
            col.addView(makeLabel(this, label, 11.5f, pal.mutedText, medium = true).apply { gravity = Gravity.CENTER })
            val valTv = makeLabel(this, value, 16f, pal.text, bold = true, mono = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(this@MainActivity, 3), 0, 0)
            }
            col.addView(valTv)
            telemRow.addView(col)
            return valTv
        }

        val angleText = if (lockedDeg != null) {
            String.format(Locale.US, "%.1f° %s", lockedDeg, cardinalDirection(lockedDeg))
        } else "--"
        addTelemCol("Angle from North", angleText)
        val qHead = addTelemCol(
            "Compass Heading",
            String.format(Locale.US, "%.0f° %s", smoothedHeading, cardinalDirection(smoothedHeading))
        ).also { qiblaHeadingTv = it }
        val distText = if (lockedDeg != null) {
            NumberFormat.getIntegerInstance(Locale.US).format(distKm) + " km"
        } else "--"
        addTelemCol("Kaaba Distance", distText)
        // keep lint happy on qHead
        qHead.isClickable = false
        card.addView(telemRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val qNote = makeLabel(
            this,
            when {
                !compassAvailable -> "No hardware compass detected on this device."
                compassLowAcc -> "Move phone in a figure-8 to calibrate compass sensor."
                else -> ""
            },
            12f,
            pal.mutedText
        ).apply {
            gravity = Gravity.CENTER
            visibility = if (!compassAvailable || compassLowAcc) View.VISIBLE else View.GONE
            setPadding(0, dp(this@MainActivity, 10), 0, 0)
        }.also { qiblaSensorNoteTv = it }
        card.addView(qNote)

        wrap.addView(card)
        contentContainer.addView(wrap)
        refreshCompassVisuals()
    }

    private fun updateLiveScheduleViews() {
        val nowMs = SntpSync.exactInternetNowMs(this)
        val place = AlexandriaSchedule.savedPlaceName(this)
        val tzId = AlexandriaSchedule.savedTimezone(this)
        val tz = TimeZone.getTimeZone(tzId)
        val clockFmt = SimpleDateFormat("hh:mm:ss", Locale.US).apply { timeZone = tz }
        val amPmFmt = SimpleDateFormat("a", Locale.US).apply { timeZone = tz }
        val dateShortFmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).apply { timeZone = tz }

        heroDateMetaTv?.text = place + " · " + dateShortFmt.format(Date(nowMs))
        clockDigitsTv?.text = clockFmt.format(Date(nowMs))
        clockPeriodTv?.text = amPmFmt.format(Date(nowMs))
        clockMetaTv?.text = buildSyncMetaLabel()

        val isFri = AlexandriaSchedule.isFridayInSavedZone(this, nowMs)
        dhuhrTitleTv?.text = if (isFri) "Al-Jumu'ah" else "Dhuhr"
        dhuhrArTv?.text = if (isFri) "  الجمعة" else "  الظهر"

        val srArmed = AlexandriaSchedule.isSunriseBackupArmedToday(this, nowMs)
        sunriseBadgeTv?.text = if (srArmed) "  · Backup Armed" else "  · Inactive"

        val settings = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val leadMin = settings.getInt("lead_minutes", 15).coerceIn(5, 60)
        val target = AlexandriaSchedule.nextAlarmTarget(this, nowMs, leadMin)
        if (target == null) {
            countdownSubTv?.text = "No armed prayers"
            countdownDigitsTv?.text = "--:--:--"
            countdownAdhanTv?.text = "Enable at least one prayer below"
            countdownRingView?.updateState(0.04f, darkMode)
            return
        }

        val displayName = if (isFri && target.id == "Dhuhr") "Al-Jumu'ah" else target.id
        val alarmDiffSec = ((target.alarmUtcMs - nowMs) / 1000L).coerceAtLeast(0L)
        val prayerDiffSec = ((target.prayerUtcMs - nowMs) / 1000L).coerceAtLeast(0L)

        countdownSubTv?.text = when (target.mode) {
            "sunrise-backup" -> "Next alarm · Backup Sunrise"
            "adhan" -> "Adhan · " + displayName + " (" + target.prayerTimeStr + ")"
            else -> "Next alarm · " + leadMin + "m before " + displayName
        }
        countdownDigitsTv?.text = formatDurationSec(alarmDiffSec)
        countdownAdhanTv?.text = if (target.id == "Sunrise") {
            "Sunrise in " + formatDurationSec(prayerDiffSec)
        } else {
            displayName + " adhan in " + formatDurationSec(prayerDiffSec)
        }

        val alarmMinutesLeft = alarmDiffSec / 60f
        val ratio = (1f - (alarmMinutesLeft / 360f)).coerceIn(0.04f, 1f)
        countdownRingView?.updateState(ratio, darkMode)
    }

    private fun buildSyncMetaLabel(): String {
        val info = lastSyncedInfo ?: SntpSync.currentSyncInfo(this)
        if (!info.syncedOk) return "Local offline clock (weekly sync) · Device clock"
        val absDrift = abs(info.driftMs)
        val driftStr = if (absDrift >= 2000L) {
            val totalSec = (absDrift / 1000.0).roundToInt()
            val m = totalSec / 60
            val s = totalSec % 60
            val lbl = if (m > 0) m.toString() + "m " + s + "s" else s.toString() + "s"
            "Phone clock is " + lbl + " " + (if (info.driftMs > 0L) "fast" else "slow") + " (ignored)"
        } else {
            "Device clock matches internet"
        }
        return info.source + " · " + info.rttMs + "ms sync · " + driftStr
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

    private fun format24To12(t24: String): String {
        val p = t24.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return t24
        val m = p.getOrNull(1)?.toIntOrNull() ?: return t24
        val period = if (h >= 12) "PM" else "AM"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.US, "%d:%02d %s", h12, m, period)
    }

    private fun subtractMinsFormatted(t24: String, mins: Int): String {
        val p = t24.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return t24
        val m = p.getOrNull(1)?.toIntOrNull() ?: return t24
        val total = (((h * 60 + m - mins) % 1440) + 1440) % 1440
        return format24To12(String.format(Locale.US, "%02d:%02d", total / 60, total % 60))
    }

    private fun syncTimeManually() {
        checkWifiOrAskMobileData(
            onProceed = {
                thread(start = true) {
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    lastSyncedInfo = info
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        updateLiveScheduleViews()
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Clock Synchronized")
                            .setMessage(buildSyncMetaLabel())
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        )
    }

    private fun syncFromPlaceInput(typedPlace: String) {
        checkWifiOrAskMobileData(
            onProceed = {
                thread(start = true) {
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    lastSyncedInfo = info
                    val ok = AlexandriaSchedule.syncWeek(this@MainActivity, info.utcMs, typedPlace, force = true)
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        rebuildSectionBody()
                        if (ok) {
                            promptQiblaGpsIfCityChanged(AlexandriaSchedule.savedPlaceName(this@MainActivity))
                        } else {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("City Not Found")
                                .setMessage("Could not find prayer times for " + typedPlace)
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
            },
            onCancel = {
                thread(start = true) {
                    val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
                    val ok = AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, typedPlace, force = true)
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
            qiblaSensorNoteTv?.text = "No hardware compass detected on this device."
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

    override fun onSensorChanged(event: SensorEvent) {
        val rotMatrix = FloatArray(9)
        var ready = false
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                ready = true
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelReading, 0, minOf(3, event.values.size))
                hasAccel = true
                if (hasMag) ready = SensorManager.getRotationMatrix(rotMatrix, null, accelReading, magReading)
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magReading, 0, minOf(3, event.values.size))
                hasMag = true
                if (hasAccel) ready = SensorManager.getRotationMatrix(rotMatrix, null, accelReading, magReading)
            }
        }
        if (!ready) return
        val orientation = FloatArray(3)
        SensorManager.getOrientation(rotMatrix, orientation)
        var azimuth = ((Math.toDegrees(orientation[0].toDouble()) % 360.0 + 360.0) % 360.0).toFloat()

        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        if (prefs.contains("qibla_lat") && prefs.contains("qibla_lng")) {
            val field = GeomagneticField(prefs.getFloat("qibla_lat", 0f), prefs.getFloat("qibla_lng", 0f), 0f, System.currentTimeMillis())
            azimuth = ((azimuth + field.declination) % 360f + 360f) % 360f
        }

        val delta = ((azimuth - smoothedHeading + 540f) % 360f) - 180f
        smoothedHeading = ((smoothedHeading + delta * 0.25f) % 360f + 360f) % 360f

        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastCompassEmitMs < 40L) return
        lastCompassEmitMs = nowMs

        refreshCompassVisuals()
    }

    private fun refreshCompassVisuals() {
        val pal = appPalette(darkMode)
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val activeCity = AlexandriaSchedule.savedPlaceName(this)
        val qCity = prefs.getString("qibla_city", null)
        val cityChanged = qCity != null && !qCity.equals(activeCity.trim(), ignoreCase = true)
        val qDeg = if (prefs.contains("qibla_deg") && !cityChanged) {
            prefs.getFloat("qibla_deg", -1f).takeIf { it >= 0f }
        } else null

        qiblaCompassView?.updateCompass(qDeg, smoothedHeading, darkMode)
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
                aligned -> "Facing Qibla · Ready to Pray"
                diff > 0f -> String.format(Locale.US, "Turn %.0f° right", diff)
                else -> String.format(Locale.US, "Turn %.0f° left", abs(diff))
            }
        } else {
            qiblaGuidanceTv?.setTextColor(pal.text)
            qiblaGuidanceTv?.text = "Lock GPS once to locate Qibla"
        }
    }

    fun requestQiblaGpsOnce(city: String) {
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
        if (lm == null || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            pendingGpsSettingsCity = targetCity
            AlertDialog.Builder(this)
                .setTitle("Turn On GPS Once")
                .setMessage("Enable device GPS to measure the exact Qibla angle from North for " + targetCity + ". GPS turns off right after locking.")
                .setPositiveButton("Open GPS Settings") { _, _ ->
                    runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }
                .setNegativeButton("Cancel") { _, _ ->
                    pendingGpsSettingsCity = null
                    showQiblaError("GPS is turned off. Enable GPS once to measure your Qibla angle.")
                }
                .show()
            return
        }

        startSingleGpsFix(targetCity)
    }

    @SuppressLint("MissingPermission")
    private fun startSingleGpsFix(targetCity: String) {
        val lm = locationManager ?: run {
            showQiblaError("Location service unavailable.")
            return
        }
        cancelActiveGps()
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

        runCatching {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
        }.onFailure {
            gpsLocating = false
            val cached = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            if (cached != null) {
                saveAndShowQiblaFromLocation(targetCity, cached)
            } else {
                showQiblaError("Unable to start GPS receiver on this device.")
            }
            return
        }

        val timeoutTask = Runnable {
            cancelActiveGps()
            val cached = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            if (cached != null) {
                saveAndShowQiblaFromLocation(targetCity, cached)
            } else {
                if (activeSection == "qibla") rebuildSectionBody()
                showQiblaError("Unable to get GPS signal. Turn on device Location/GPS outdoors and try again.")
            }
        }
        gpsTimeoutRunnable = timeoutTask
        mainHandler.postDelayed(timeoutTask, 20_000L)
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

        if (activeSection == "qibla") rebuildSectionBody()
    }

    private fun showQiblaError(msg: String) {
        qiblaErrorTv?.text = msg
        qiblaErrorTv?.visibility = View.VISIBLE
    }

    private fun promptQiblaGpsIfCityChanged(newPlace: String) {
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val qCity = prefs.getString("qibla_city", "") ?: ""
        if (qCity.isNotEmpty() && !qCity.equals(newPlace, ignoreCase = true)) {
            AlertDialog.Builder(this)
                .setTitle("City Changed to " + newPlace)
                .setMessage("Open GPS once again to measure your new Qibla direction from North for " + newPlace + "?")
                .setPositiveButton("Open Qibla GPS") { _, _ ->
                    switchSection("qibla")
                    requestQiblaGpsOnce(newPlace)
                }
                .setNegativeButton("Later", null)
                .show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 302) {
            val city = pendingGpsPermCity
            pendingGpsPermCity = null
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED } && city != null) {
                requestQiblaGpsOnce(city)
            } else {
                showQiblaError("Location permission denied. Please allow GPS once to measure your Qibla angle.")
            }
        }
    }

    private fun chooseRingtone() {
        val options = arrayOf("Audio File (MP3 / WAV / M4A)", "System Alarm Ringtones")
        AlertDialog.Builder(this)
            .setTitle("Choose Alarm Ringtone")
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
                val editor = getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
                when {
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
        return title?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Custom Ringtone"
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
        val wifiOnly = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .getBoolean("wifi_only", true)
        if (isOnWifi() || (!wifiOnly && isOnlineAny())) {
            onProceed()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Wi-Fi Unavailable")
                .setMessage("Wi-Fi is not connected. Would you like to use mobile data for this one-time sync?")
                .setPositiveButton("Allow One-Time Mobile Data") { _, _ -> onProceed() }
                .setNegativeButton("Cancel") { _, _ -> onCancel?.invoke() }
                .setOnCancelListener { onCancel?.invoke() }
                .show()
        }
    }

    private fun ensureAndroidPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 301)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:" + packageName)
                    })
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.canUseFullScreenIntent()) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:" + packageName)
                    })
                }
            }
        }
    }

    override fun onDestroy() {
        cancelActiveGps()
        stopCompassSensors()
        TonePreviewPlayer.stop()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (gearMenuOpen) {
            gearMenuOpen = false
            gearMenuOverlay.visibility = View.GONE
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
