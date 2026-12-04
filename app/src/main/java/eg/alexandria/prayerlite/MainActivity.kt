package eg.alexandria.prayerlite

import android.Manifest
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
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private var pendingPlaceQuery: String? = null
    private var promptedMobileOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        statusView = TextView(this).apply { text = "Checking Wi-Fi for atomic NTP & 7-day cache..." }

        val placeBox = EditText(this).apply {
            setText(AlexandriaSchedule.savedPlaceName(this@MainActivity))
            hint = "Place name (e.g. Cairo, Mecca, London)"
        }
        val codeBox = EditText(this).apply {
            setText(prefs.getString("stop_code", "1234"))
            hint = "Special stop code"
        }
        val saveBtn = Button(this).apply {
            text = "Get Times & Sync (Wi-Fi Only)"
            setOnClickListener {
                prefs.edit().putString("stop_code", codeBox.text.toString().trim()).apply()
                promptedMobileOnce = false
                val typedPlace = placeBox.text.toString().trim().ifEmpty { "Alexandria, Egypt" }
                syncAndSchedule(allowOneTimeMobile = false, placeOverride = typedPlace)
            }
        }
        val pickToneBtn = Button(this).apply {
            text = "Choose Custom Ringtone"
            setOnClickListener {
                val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                }
                @Suppress("DEPRECATION")
                startActivityForResult(picker, 401)
            }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true // Android 15+ edge-to-edge safe inset padding
            setPadding(40, 40, 40, 40)
            addView(statusView)
            addView(placeBox)
            addView(codeBox)
            addView(saveBtn)
            addView(pickToneBtn)
        })

        ensureAndroidPermissions()
        syncAndSchedule(allowOneTimeMobile = false, placeOverride = null)
    }

    private fun ensureAndroidPermissions() {
        // Android 13 (API 33)+ requires runtime POST_NOTIFICATIONS for alarm full-screen intents
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 301)
        }

        // Android 12 (API 31)+ exact alarm check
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

        // Android 14 (API 34)+ full-screen lock-screen wake check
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

    private fun isOnWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun syncAndSchedule(allowOneTimeMobile: Boolean, placeOverride: String?) {
        val targetPlace = placeOverride ?: AlexandriaSchedule.savedPlaceName(this)
        if (!allowOneTimeMobile && !isOnWifi()) {
            pendingPlaceQuery = placeOverride
            val cachedNow = SntpSync.exactInternetNowMs(this)
            val cachedNext = AlexandriaSchedule.nextAlarmTarget(this, cachedNow, 15)
            AlarmScheduler.scheduleNext(this)
            statusView.text = if (cachedNext != null) {
                "Wi-Fi off · Armed (${cachedNext.placeName}): ${cachedNext.id} (-15m)"
            } else {
                "Wi-Fi unavailable — waiting for one-time mobile sync"
            }
            if (!promptedMobileOnce || placeOverride != null) askOneTimeMobileData(targetPlace)
            return
        }

        thread {
            val nowMs = SntpSync.syncNow(this)
            val weekOk = AlexandriaSchedule.syncWeek(this, nowMs, targetPlace, force = placeOverride != null)
            AlarmScheduler.scheduleNext(this)
            val next = AlexandriaSchedule.nextAlarmTarget(this, nowMs, 15)
            runOnUiThread {
                if (!weekOk && !allowOneTimeMobile && !promptedMobileOnce) {
                    pendingPlaceQuery = placeOverride
                    askOneTimeMobileData(targetPlace)
                } else {
                    pendingPlaceQuery = null
                }
                statusView.text = if (next != null) {
                    "Armed (${next.placeName}): ${next.id} (-15 min) · Wi-Fi-only active"
                } else {
                    "Could not load $targetPlace — check spelling or connection"
                }
            }
        }
    }

    private fun askOneTimeMobileData(placeLabel: String) {
        promptedMobileOnce = true
        AlertDialog.Builder(this)
            .setTitle("Wi-Fi Sync Unavailable")
            .setMessage("Allow a single one-time mobile data sync (~4 KB) for $placeLabel prayer times & atomic NTP clock? Future syncs stay Wi-Fi only.")
            .setPositiveButton("Allow Once") { _, _ ->
                syncAndSchedule(allowOneTimeMobile = true, placeOverride = pendingPlaceQuery)
            }
            .setNegativeButton("Stay Offline") { _, _ -> pendingPlaceQuery = null }
            .show()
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
}
