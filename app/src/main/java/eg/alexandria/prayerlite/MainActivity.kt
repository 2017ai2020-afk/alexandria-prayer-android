package eg.alexandria.prayerlite

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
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
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

class MainActivity : Activity(), SensorEventListener {
    private lateinit var webView: WebView
    private var previewPlayer: MediaPlayer? = null
    private var pendingRingtoneSlot: String = "pre-prayer"
    private var cachedQuranMetaJson: String? = null
    private var cachedQuranPages: JSONArray? = null

    private var sensorManager: SensorManager? = null
    private var qiblaCompassWanted = false
    private var sensorsRegistered = false
    private var accelReading = FloatArray(3)
    private var magReading = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false
    private var smoothedHeading = -1f
    private var lastCompassEmitMs = 0L
    private var lastSensorAccuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH

    private var locationManager: LocationManager? = null
    private var activeGpsListener: LocationListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var gpsTimeoutRunnable: Runnable? = null
    private var pendingGpsPermCity: String? = null
    private var pendingGpsSettingsCity: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0D5F56")

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        ensureAndroidPermissions()

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = false
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    pushCachedScheduleToWeb()
                    pushTimeToWeb(SntpSync.currentSyncInfo(this@MainActivity))
                    pushSavedRingtoneToWeb()
                    pushSavedQiblaToWeb()
                }
            }
            addJavascriptInterface(WebAppInterface(this@MainActivity), "AndroidBridge")
            loadUrl("file:///android_asset/index.html")
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(webView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            ))
        })

        thread {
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
                    runOnUiThread { pushTimeToWeb(info) }
                }
                AlarmScheduler.scheduleNext(this@MainActivity)
                runOnUiThread { pushCachedScheduleToWeb() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (qiblaCompassWanted) startCompassSensors()
        val waitingCity = pendingGpsSettingsCity
        if (waitingCity != null) {
            pendingGpsSettingsCity = null
            if (locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                startSingleGpsFix(waitingCity)
            } else {
                pushQiblaErrorToWeb("GPS remained disabled. Enable GPS to lock the Qibla angle.")
            }
        }
    }

    override fun onPause() {
        stopCompassSensors()
        super.onPause()
    }

    private fun startCompassSensors() {
        if (sensorsRegistered) return
        val sm = sensorManager ?: return
        val rotVec = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotVec != null) {
            sm.registerListener(this, rotVec, SensorManager.SENSOR_DELAY_UI)
            sensorsRegistered = true
            return
        }
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (acc != null && mag != null) {
            sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI)
            sm.registerListener(this, mag, SensorManager.SENSOR_DELAY_UI)
            sensorsRegistered = true
        } else if (::webView.isInitialized) {
            webView.evaluateJavascript("if (window.onNativeCompassUnavailable) { window.onNativeCompassUnavailable(); }", null)
        }
    }

    private fun stopCompassSensors() {
        if (!sensorsRegistered) return
        sensorManager?.unregisterListener(this)
        sensorsRegistered = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            lastSensorAccuracy = accuracy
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
                if (hasMag) {
                    ready = SensorManager.getRotationMatrix(rotMatrix, null, accelReading, magReading)
                }
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magReading, 0, minOf(3, event.values.size))
                hasMag = true
                if (hasAccel) {
                    ready = SensorManager.getRotationMatrix(rotMatrix, null, accelReading, magReading)
                }
            }
        }

        if (!ready) return
        val orientation = FloatArray(3)
        SensorManager.getOrientation(rotMatrix, orientation)
        var magAzimuth = ((Math.toDegrees(orientation[0].toDouble()) % 360.0 + 360.0) % 360.0).toFloat()

        // Convert Magnetic North -> True North using offline Android GeomagneticField
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        if (prefs.contains("qibla_lat") && prefs.contains("qibla_lng")) {
            val lat = prefs.getFloat("qibla_lat", 0f)
            val lng = prefs.getFloat("qibla_lng", 0f)
            val field = GeomagneticField(lat, lng, 0f, System.currentTimeMillis())
            magAzimuth = ((magAzimuth + field.declination) % 360f + 360f) % 360f
        }

        if (smoothedHeading < 0f) {
            smoothedHeading = magAzimuth
        } else {
            val delta = ((magAzimuth - smoothedHeading + 540f) % 360f) - 180f
            smoothedHeading = ((smoothedHeading + delta * 0.25f) % 360f + 360f) % 360f
        }

        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastCompassEmitMs < 40L) return
        lastCompassEmitMs = nowMs

        if (::webView.isInitialized) {
            val lowAcc = lastSensorAccuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
            webView.evaluateJavascript(
                "if (window.onNativeCompassHeading) { window.onNativeCompassHeading(" + smoothedHeading + ", " + lowAcc + "); }",
                null
            )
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
                .setMessage("Enable device GPS to measure the exact Qibla angle from North for " + targetCity + ". No mobile data is used — GPS turns off right after locking.")
                .setPositiveButton("Open GPS Settings") { _, _ ->
                    runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }
                .setNegativeButton("Cancel") { _, _ ->
                    pendingGpsSettingsCity = null
                    pushQiblaErrorToWeb("GPS is turned off. Enable GPS once to measure your Qibla angle.")
                }
                .setOnCancelListener {
                    pendingGpsSettingsCity = null
                    pushQiblaErrorToWeb("GPS setup canceled.")
                }
                .show()
            return
        }

        startSingleGpsFix(targetCity)
    }

    @SuppressLint("MissingPermission")
    private fun startSingleGpsFix(targetCity: String) {
        val lm = locationManager ?: run {
            pushQiblaErrorToWeb("Location service unavailable.")
            return
        }
        cancelActiveGps()

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                cancelActiveGps()
                saveAndPushQiblaFromLocation(targetCity, location)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        activeGpsListener = listener
        runCatching {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                listener,
                Looper.getMainLooper()
            )
        }.onFailure {
            val cached = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            if (cached != null) {
                saveAndPushQiblaFromLocation(targetCity, cached)
            } else {
                pushQiblaErrorToWeb("Unable to start GPS receiver on this device.")
            }
            return
        }

        val timeoutTask = Runnable {
            cancelActiveGps()
            val cached = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            if (cached != null) {
                saveAndPushQiblaFromLocation(targetCity, cached)
            } else {
                pushQiblaErrorToWeb("GPS signal timed out. Step near a window or outdoors and try again.")
            }
        }
        gpsTimeoutRunnable = timeoutTask
        mainHandler.postDelayed(timeoutTask, 20_000L)
    }

    private fun cancelActiveGps() {
        gpsTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        gpsTimeoutRunnable = null
        activeGpsListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        activeGpsListener = null
    }

    private fun saveAndPushQiblaFromLocation(city: String, location: Location) {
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

        if (::webView.isInitialized) {
            webView.evaluateJavascript(
                "if (window.onNativeQiblaLocked) { window.onNativeQiblaLocked(" + JSONObject.quote(city) + ", " + qiblaDeg + ", " + distKm + "); }",
                null
            )
        }
    }

    private fun pushSavedQiblaToWeb() {
        if (!::webView.isInitialized) return
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val qCity = prefs.getString("qibla_city", null) ?: return
        val qDeg = prefs.getFloat("qibla_deg", -1f)
        if (qDeg < 0f) return
        val distKm = prefs.getInt("qibla_dist_km", 0)
        webView.evaluateJavascript(
            "if (window.onNativeQiblaLocked) { window.onNativeQiblaLocked(" + JSONObject.quote(qCity) + ", " + qDeg + ", " + distKm + "); }",
            null
        )
    }

    private fun pushQiblaErrorToWeb(msg: String) {
        if (!::webView.isInitialized) return
        webView.evaluateJavascript(
            "if (window.onNativeQiblaGpsError) { window.onNativeQiblaGpsError(" + JSONObject.quote(msg) + "); }",
            null
        )
    }

    private fun promptQiblaGpsIfCityChanged(newPlace: String) {
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val qCity = prefs.getString("qibla_city", "") ?: ""
        if (qCity.isNotEmpty() && !qCity.equals(newPlace, ignoreCase = true)) {
            AlertDialog.Builder(this)
                .setTitle("City Changed to " + newPlace)
                .setMessage("Open GPS once again to measure your new Qibla direction from North for " + newPlace + "? No mobile data is required.")
                .setPositiveButton("Open GPS Once") { _, _ ->
                    if (::webView.isInitialized) {
                        webView.evaluateJavascript("if (window.onSwitchToTab) { window.onSwitchToTab('qibla'); }", null)
                    }
                    qiblaCompassWanted = true
                    startCompassSensors()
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
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            if (granted && city != null) {
                requestQiblaGpsOnce(city)
            } else {
                pushQiblaErrorToWeb("Location permission denied. Allow GPS once to measure your Qibla angle.")
            }
        }
    }

    private fun pushTimeToWeb(info: SntpSync.SyncInfo) {
        if (!::webView.isInitialized) return
        val qSource = JSONObject.quote(info.source)
        val js = "if (window.onTimeSynced) { window.onTimeSynced(" +
            info.utcMs + ", " + qSource + ", " + info.rttMs + ", " + info.driftMs + ", " + info.syncedOk + "); }"
        webView.evaluateJavascript(js, null)
    }

    private fun pushSavedRingtoneToWeb() {
        if (!::webView.isInitialized) return
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val name = prefs.getString("ringtone_name", null)
        val tone = prefs.getString("selected_tone", "medina") ?: "medina"
        if (!name.isNullOrEmpty()) {
            val qName = JSONObject.quote(name)
            webView.evaluateJavascript(
                "if (window.onCustomRingtoneSelected) { window.onCustomRingtoneSelected(" + qName + ", 'pre-prayer'); }",
                null
            )
        }
        val defAdhanName = prefs.getString("default_adhan_name", null)
        if (!defAdhanName.isNullOrEmpty()) {
            webView.evaluateJavascript(
                "if (window.onCustomRingtoneSelected) { window.onCustomRingtoneSelected(" + JSONObject.quote(defAdhanName) + ", 'default-adhan'); }",
                null
            )
        }
        for (p in listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")) {
            val pName = prefs.getString("prayer_name_" + p, null)
            if (!pName.isNullOrEmpty()) {
                webView.evaluateJavascript(
                    "if (window.onCustomRingtoneSelected) { window.onCustomRingtoneSelected(" + JSONObject.quote(pName) + ", 'prayer-" + p + "'); }",
                    null
                )
            }
        }
        val qTone = JSONObject.quote(tone)
        webView.evaluateJavascript("if (typeof selectTone === 'function') { selectTone(" + qTone + "); }", null)
    }

    private fun pushCachedScheduleToWeb() {
        if (!::webView.isInitialized) return
        val prefs = getSharedPreferences("alex_schedule_prefs", Context.MODE_PRIVATE)
        val json = prefs.getString("week_json", null) ?: return
        val place = prefs.getString("place_name", "Alexandria, Egypt") ?: "Alexandria, Egypt"
        val tzId = prefs.getString("place_tz", "Africa/Cairo") ?: "Africa/Cairo"
        val sunrise = prefs.getString("sunrise", "06:44") ?: "06:44"
        val hijri = prefs.getString("hijri", "") ?: ""
        val method = prefs.getString("method_name", "Egyptian General Authority of Survey")
            ?: "Egyptian General Authority of Survey"
        val js = "if (window.onNativeScheduleLoaded) { window.onNativeScheduleLoaded(" +
            JSONObject.quote(place) + ", " +
            JSONObject.quote(tzId) + ", " +
            JSONObject.quote(json) + ", " +
            JSONObject.quote(sunrise) + ", " +
            JSONObject.quote(hijri) + ", " +
            JSONObject.quote(method) + "); }"
        webView.evaluateJavascript(js, null)
    }

    fun syncTimeOnlyFromWeb() {
        checkWifiOrAskMobileData(
            onProceed = {
                thread {
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread { pushTimeToWeb(info) }
                }
            },
            onCancel = {
                webView.evaluateJavascript("if (window.onTimeSyncCanceled) { window.onTimeSyncCanceled(); }", null)
            }
        )
    }

    fun syncFromWeb(typedPlace: String) {
        checkWifiOrAskMobileData(
            onProceed = {
                thread {
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    val ok = AlexandriaSchedule.syncWeek(this@MainActivity, info.utcMs, typedPlace, force = true)
                    AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        pushTimeToWeb(info)
                        if (ok) {
                            pushCachedScheduleToWeb()
                            promptQiblaGpsIfCityChanged(AlexandriaSchedule.savedPlaceName(this@MainActivity))
                        }
                        val err = if (ok) "" else "Could not find prayer times for " + typedPlace
                        webView.evaluateJavascript(
                            "if (window.onPlaceSyncResult) { window.onPlaceSyncResult(" + ok + ", " + JSONObject.quote(err) + "); }",
                            null
                        )
                    }
                }
            },
            onCancel = {
                // Still try local offline city schedule if user cancels mobile data
                thread {
                    val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
                    val ok = AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, typedPlace, force = true)
                    if (ok) AlarmScheduler.scheduleNext(this@MainActivity)
                    runOnUiThread {
                        if (ok) {
                            pushCachedScheduleToWeb()
                            promptQiblaGpsIfCityChanged(AlexandriaSchedule.savedPlaceName(this@MainActivity))
                        }
                        val err = if (ok) "" else "Sync canceled while Wi-Fi is off"
                        webView.evaluateJavascript(
                            "if (window.onPlaceSyncResult) { window.onPlaceSyncResult(" + ok + ", " + JSONObject.quote(err) + "); }",
                            null
                        )
                    }
                }
            }
        )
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

    private fun resolveDisplayName(uri: Uri): String {
        val queriedName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        if (!queriedName.isNullOrBlank()) return queriedName

        val ringtoneTitle = runCatching {
            RingtoneManager.getRingtone(this, uri)?.getTitle(this)
        }.getOrNull()
        if (!ringtoneTitle.isNullOrBlank()) return ringtoneTitle

        return uri.lastPathSegment?.substringAfterLast('/') ?: "Custom Ringtone"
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
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                            data = Uri.parse("package:" + packageName)
                        }
                    )
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.canUseFullScreenIntent()) {
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                            data = Uri.parse("package:" + packageName)
                        }
                    )
                }
            }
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
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
                val fileName = resolveDisplayName(uri)
                val slot = pendingRingtoneSlot
                val editor = getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
                when {
                    slot == "default-adhan" -> {
                        editor.putString("default_adhan_uri", uri.toString())
                        editor.putString("default_adhan_name", fileName)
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
                if (::webView.isInitialized) {
                    webView.evaluateJavascript(
                        "if (window.onCustomRingtoneSelected) { window.onCustomRingtoneSelected(" + JSONObject.quote(fileName) + ", " + JSONObject.quote(slot) + "); }",
                        null
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        cancelActiveGps()
        stopCompassSensors()
        runCatching { previewPlayer?.release() }
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    inner class WebAppInterface(private val activity: MainActivity) {
        @JavascriptInterface
        fun syncInternetTime() {
            activity.runOnUiThread {
                activity.syncTimeOnlyFromWeb()
            }
        }

        @JavascriptInterface
        fun syncPrayerTimes(place: String) {
            activity.runOnUiThread {
                activity.syncFromWeb(place)
            }
        }

        @JavascriptInterface
        fun requestQiblaGpsOnce(city: String) {
            activity.runOnUiThread {
                activity.requestQiblaGpsOnce(city)
            }
        }

        @JavascriptInterface
        fun setQiblaCompassActive(active: Boolean) {
            activity.runOnUiThread {
                activity.qiblaCompassWanted = active
                if (active) activity.startCompassSensors() else activity.stopCompassSensors()
            }
        }

        @JavascriptInterface
        fun setLeadMinutes(mins: Int) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putInt("lead_minutes", mins.coerceIn(5, 60)).apply()
            AlarmScheduler.scheduleNext(activity)
        }

        @JavascriptInterface
        fun setAlarmDuration(mins: Int) {
            val clean = if (mins == 4 || mins == 6) mins else 2
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putInt("duration_minutes", clean).apply()
            AlarmScheduler.scheduleNext(activity)
        }

        @JavascriptInterface
        fun setPrayerAdhan(id: String, selection: String) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putString("adhan_sel_" + id, selection).apply()
        }

        @JavascriptInterface
        fun setLandscapeOrientation(landscape: Boolean) {
            activity.runOnUiThread {
                activity.requestedOrientation = if (landscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }

        @JavascriptInterface
        fun setPrayerEnabled(id: String, enabled: Boolean) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putBoolean("enabled_" + id, enabled).apply()
            AlarmScheduler.scheduleNext(activity)
        }

        @JavascriptInterface
        fun setStopCode(code: String) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putString("stop_code", code.trim()).apply()
        }

        @JavascriptInterface
        fun setSelectedTone(tone: String) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putString("selected_tone", tone).apply()
        }

        @JavascriptInterface
        fun setAudioPrefs(tone: String, fadeIn: Boolean, maxVolPct: Int) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
                .putString("selected_tone", tone)
                .putBoolean("gentle_fade_in", fadeIn)
                .putInt("max_volume", maxVolPct.coerceIn(20, 100))
                .apply()
        }

        @JavascriptInterface
        fun setWifiOnly(wifiOnly: Boolean) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putBoolean("wifi_only", wifiOnly).apply()
        }

        @JavascriptInterface
        fun testAlarm() {
            activity.runOnUiThread {
                val dur = activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                    .getInt("duration_minutes", 2)
                val alarmIntent = Intent(activity, AlarmActivity::class.java).apply {
                    putExtra("prayer_name", "Fajr (Test)")
                    putExtra("alarm_mode", "pre")
                    putExtra("duration_minutes", dur)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(alarmIntent)
            }
        }

        @JavascriptInterface
        fun chooseRingtoneForSlot(slot: String) {
            activity.pendingRingtoneSlot = slot
            chooseRingtone()
        }

        @JavascriptInterface
        fun chooseRingtone() {
            activity.runOnUiThread {
                val options = arrayOf("Audio File (MP3 / WAV / M4A)", "System Alarm Ringtones")
                AlertDialog.Builder(activity)
                    .setTitle("Choose Alarm Ringtone")
                    .setItems(options) { _, which ->
                        if (which == 0) {
                            val filePicker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "audio/*"
                                addFlags(
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                )
                            }
                            @Suppress("DEPRECATION")
                            activity.startActivityForResult(filePicker, 402)
                        } else {
                            val sysPicker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            }
                            @Suppress("DEPRECATION")
                            activity.startActivityForResult(sysPicker, 401)
                        }
                    }
                    .show()
            }
        }

        @JavascriptInterface
        fun previewCustomRingtone() {
            previewCustomRingtoneForSlot("pre-prayer")
        }

        @JavascriptInterface
        fun previewCustomRingtoneForSlot(slot: String) {
            activity.runOnUiThread {
                runCatching {
                    activity.previewPlayer?.stop()
                    activity.previewPlayer?.release()
                }
                val prefs = activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                val uriStr = when {
                    slot == "default-adhan" -> prefs.getString("default_adhan_uri", null)
                    slot.startsWith("prayer-") -> prefs.getString("prayer_uri_" + slot.removePrefix("prayer-"), null)
                    else -> prefs.getString("ringtone_uri", null)
                } ?: return@runOnUiThread
                val vol = (prefs.getInt("max_volume", 85).coerceIn(20, 100) / 100f)
                runCatching {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    activity.previewPlayer = MediaPlayer().apply {
                        setAudioAttributes(attrs)
                        setDataSource(activity, Uri.parse(uriStr))
                        prepare()
                        setVolume(vol, vol)
                        start()
                    }
                }
            }
        }

        @JavascriptInterface
        fun stopCustomPreview() {
            activity.runOnUiThread {
                runCatching {
                    activity.previewPlayer?.stop()
                    activity.previewPlayer?.release()
                }
                activity.previewPlayer = null
            }
        }

        private fun ensureBuiltInQuranLoaded() {
            if (activity.cachedQuranMetaJson != null && activity.cachedQuranPages != null) return
            runCatching {
                GZIPInputStream(activity.assets.open("quran.gz")).bufferedReader(Charsets.UTF_8).use { reader ->
                    val root = JSONObject(reader.readText())
                    val meta = JSONObject()
                    meta.put("s", root.getJSONArray("s"))
                    meta.put("j", root.getJSONArray("j"))
                    activity.cachedQuranMetaJson = meta.toString()
                    activity.cachedQuranPages = root.getJSONArray("p")
                }
            }
        }

        @JavascriptInterface
        fun getQuranMeta(): String {
            ensureBuiltInQuranLoaded()
            return activity.cachedQuranMetaJson ?: "{}"
        }

        @JavascriptInterface
        fun getQuranPage(page: Int): String {
            ensureBuiltInQuranLoaded()
            val arr = activity.cachedQuranPages ?: return "[1,[]]"
            val idx = page - 1
            return if (idx in 0 until arr.length()) arr.getJSONArray(idx).toString() else "[1,[]]"
        }
    }
}
