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
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
                if (isOnWifi()) {
                    AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, null, false)
                }
                AlarmScheduler.scheduleNext(this@MainActivity)
                runOnUiThread { pushCachedScheduleToWeb() }
            }
        }
    }

    private fun pushCachedScheduleToWeb() {
        val prefs = getSharedPreferences("alex_schedule_prefs", Context.MODE_PRIVATE)
        val json = prefs.getString("week_json", null) ?: return
        val place = prefs.getString("place_name", "Alexandria, Egypt") ?: "Alexandria, Egypt"
        val escaped = json.replace("\\", "\\\\").replace("'", "\\'")
        webView.evaluateJavascript("if (window.onNativeScheduleLoaded) { window.onNativeScheduleLoaded('$place', '$escaped'); }", null)
    }

    fun syncFromWeb(typedPlace: String) {
        checkWifiOrAskMobileData {
            thread {
                val nowMs = SntpSync.syncNow(this@MainActivity)
                AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, typedPlace, force = true)
                AlarmScheduler.scheduleNext(this@MainActivity)
                runOnUiThread {
                    pushCachedScheduleToWeb()
                    webView.evaluateJavascript("if (window.onSyncComplete) { window.onSyncComplete(true); }", null)
                }
            }
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun checkWifiOrAskMobileData(onProceed: () -> Unit) {
        if (isOnWifi()) {
            onProceed()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Wi-Fi Unavailable")
                .setMessage("Wi-Fi is not connected. Would you like to use mobile data for this one-time weekly prayer times sync?")
                .setPositiveButton("Allow One-Time Mobile Data") { _, _ -> onProceed() }
                .setNegativeButton("Cancel", null)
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
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                            data = Uri.parse("package:$packageName")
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
                            data = Uri.parse("package:$packageName")
                        }
                    )
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 401 && resultCode == RESULT_OK) {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
                    .putString("ringtone_uri", uri.toString())
                    .apply()
            }
        }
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
        fun syncPrayerTimes(place: String) {
            activity.runOnUiThread {
                activity.syncFromWeb(place)
            }
        }

        @JavascriptInterface
        fun setStopCode(code: String) {
            activity.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .edit().putString("stop_code", code.trim()).apply()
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
                val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                }
                @Suppress("DEPRECATION")
                activity.startActivityForResult(picker, 401)
            }
        }
    }
}
