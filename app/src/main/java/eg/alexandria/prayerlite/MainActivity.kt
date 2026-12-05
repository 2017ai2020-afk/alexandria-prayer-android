package eg.alexandria.prayerlite

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var previewPlayer: MediaPlayer? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0D5F56")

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
                    val info = SntpSync.syncNowWithInfo(this@MainActivity)
                    AlexandriaSchedule.syncWeek(this@MainActivity, info.utcMs, null, false)
                    runOnUiThread { pushTimeToWeb(info) }
                }
                AlarmScheduler.scheduleNext(this@MainActivity)
                runOnUiThread { pushCachedScheduleToWeb() }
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
                "if (window.onCustomRingtoneSelected) { window.onCustomRingtoneSelected(" + qName + "); }",
                null
            )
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
                        if (ok) pushCachedScheduleToWeb()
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
                getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
                    .putString("ringtone_uri", uri.toString())
                    .putString("ringtone_name", fileName)
                    .putString("selected_tone", "custom")
                    .apply()
                if (::webView.isInitialized) {
                    webView.evaluateJavascript(
                        "if (window.onCustomRingtoneSelected) { window.onCustomRingtoneSelected(" + JSONObject.quote(fileName) + "); }",
                        null
                    )
                }
            }
        }
    }

    override fun onDestroy() {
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
        fun setLeadMinutes(mins: Int) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putInt("lead_minutes", mins.coerceIn(5, 60)).apply()
            AlarmScheduler.scheduleNext(activity)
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
                val alarmIntent = Intent(activity, AlarmActivity::class.java).apply {
                    putExtra("prayer_name", "Fajr (Test)")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(alarmIntent)
            }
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
            activity.runOnUiThread {
                runCatching {
                    activity.previewPlayer?.stop()
                    activity.previewPlayer?.release()
                }
                val prefs = activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                val uriStr = prefs.getString("ringtone_uri", null) ?: return@runOnUiThread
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
    }
}
