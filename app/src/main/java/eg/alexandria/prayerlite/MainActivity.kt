package eg.alexandria.prayerlite

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)

        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(160, 160).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = 24
            }
        }

        val titleView = TextView(this).apply {
            text = "Alexandria Prayer Lite"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.parseColor("#0F172A"))
        }

        val subtitleView = TextView(this).apply {
            text = "Weekly Wi-Fi Caching · 0 MB Idle RAM · Exact Alarms"
            textSize = 13f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.parseColor("#64748B"))
            setPadding(0, 4, 0, 24)
        }

        statusView = TextView(this).apply {
            text = "Armed · Weekly Wi-Fi Cache Active"
            textSize = 14f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.parseColor("#0F766E"))
            setPadding(24, 16, 24, 16)
            setBackgroundColor(Color.parseColor("#CCFBF1"))
        }

        val placeLabel = TextView(this).apply {
            text = "Prayer Location"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 24, 0, 8)
        }

        val placeBox = EditText(this).apply {
            setText(AlexandriaSchedule.savedPlaceName(this@MainActivity))
            hint = "City (e.g. Alexandria, Cairo, Mecca, London)"
            textSize = 16f
        }

        val codeLabel = TextView(this).apply {
            text = "Alarm Dismiss Stop Code"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 16, 0, 8)
        }

        val codeBox = EditText(this).apply {
            setText(prefs.getString("stop_code", "1234"))
            hint = "4-digit stop code"
            textSize = 16f
        }

        val syncBtn = Button(this).apply {
            text = "Get Times & Sync (Wi-Fi Only)"
            setOnClickListener {
                prefs.edit().putString("stop_code", codeBox.text.toString().trim()).apply()
                val typedPlace = placeBox.text.toString().trim().ifEmpty { "Alexandria, Egypt" }
                checkWifiOrAskMobileData {
                    statusView.text = "Syncing 7-day schedule via Wi-Fi..."
                    thread {
                        val nowMs = SntpSync.syncNow(this@MainActivity)
                        AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, typedPlace, force = true)
                        AlarmScheduler.scheduleNext(this@MainActivity)
                        val next = AlexandriaSchedule.nextAlarmTarget(this@MainActivity, nowMs, 15)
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

        val testAlarmBtn = Button(this).apply {
            text = "Test Alarm Screen Now"
            setOnClickListener {
                val alarmIntent = Intent(this@MainActivity, AlarmActivity::class.java).apply {
                    putExtra("prayer_name", "Fajr (Test)")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(alarmIntent)
            }
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(40, 48, 40, 48)
            addView(iconView)
            addView(titleView)
            addView(subtitleView)
            addView(statusView)
            addView(placeLabel)
            addView(placeBox)
            addView(codeLabel)
            addView(codeBox)
            addView(syncBtn)
            addView(pickToneBtn)
            addView(testAlarmBtn)
        }

        val scrollView = ScrollView(this).apply {
            addView(layout)
        }

        setContentView(scrollView)

        ensureAndroidPermissions()

        thread {
            runCatching {
                val nowMs = SntpSync.exactInternetNowMs(this@MainActivity)
                if (isOnWifi()) {
                    AlexandriaSchedule.syncWeek(this@MainActivity, nowMs, null, false)
                }
                AlarmScheduler.scheduleNext(this@MainActivity)
                val next = AlexandriaSchedule.nextAlarmTarget(this@MainActivity, nowMs, 15)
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
