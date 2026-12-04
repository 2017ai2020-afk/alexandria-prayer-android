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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)

        statusView = TextView(this).apply {
            text = "Armed · Weekly Wi-Fi Cache Active"
            textSize = 16f
            setPadding(12, 12, 12, 12)
        }

        val placeBox = EditText(this).apply {
            setText(AlexandriaSchedule.savedPlaceName(this@MainActivity))
            hint = "City / Place (e.g. Cairo, Mecca, London)"
        }

        val codeBox = EditText(this).apply {
            setText(prefs.getString("stop_code", "1234"))
            hint = "Alarm stop code"
        }

        val syncBtn = Button(this).apply {
            text = "Sync Prayer Times (Wi-Fi Only)"
            setOnClickListener {
                prefs.edit().putString("stop_code", codeBox.text.toString().trim()).apply()
                val typedPlace = placeBox.text.toString().trim().ifEmpty { "Alexandria, Egypt" }
                checkWifiOrAskMobileData {
                    statusView.text = "Syncing 7-day schedule via Wi-Fi..."
                    thread {
                        val nowMs = SntpSync.syncNow(this)
                        AlexandriaSchedule.syncWeek(this, nowMs, typedPlace, force = true)
                        AlarmScheduler.scheduleNext(this)
                        val next = AlexandriaSchedule.nextAlarmTarget(this, nowMs, 15)
                        runOnUiThread {
                            statusView.text = if (next != null) {
                                "Armed (${next.placeName}): ${next.id} (-15 min)"
                            } else {
                                "Armed for $typedPlace · Weekly cache ready"
                            }
                        }
                    }
                }
            }
        }

        val pickToneBtn = Button(this).apply {
            text = "Choose Custom Alarm Ringtone"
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
            fitsSystemWindows = true
            setPadding(48, 48, 48, 48)
            addView(TextView(context).apply {
                text = "Alexandria Prayer Lite"
                textSize = 24f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, 0, 0, 24)
            })
            addView(statusView)
            addView(placeBox)
            addView(codeBox)
            addView(syncBtn)
            addView(pickToneBtn)
        })

        ensureAndroidPermissions()

        // Background auto sync once a week on Wi-Fi without blocking UI
        thread {
            runCatching {
                val nowMs = SntpSync.exactInternetNowMs(this)
                if (isOnWifi()) {
                    AlexandriaSchedule.syncWeek(this, nowMs, null, false)
                }
                AlarmScheduler.scheduleNext(this)
                val next = AlexandriaSchedule.nextAlarmTarget(this, nowMs, 15)
                runOnUiThread {
                    if (next != null) {
                        statusView.text = "Armed (${next.placeName}): ${next.id} (-15 min)"
                    }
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
}
