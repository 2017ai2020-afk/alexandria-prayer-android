package eg.alexandria.prayerlite

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Wakes locked screen on Android 9 (API 28) through Android 16 (API 35+),
 * shows stop-code UI directly over lock screen without forcing keyguard unlock first,
 * and plays audio on STREAM_ALARM (USAGE_ALARM) with exclusive transient audio focus.
 */
class AlarmActivity : Activity() {
    private var player: MediaPlayer? = null
    private var timer: CountDownTimer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prayerName = intent.getStringExtra("prayer_name") ?: "Prayer"
        val prefs = getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val expectedCode = prefs.getString("stop_code", "1234") ?: "1234"
        val ringtoneStr = prefs.getString("ringtone_uri", null)
        val uri = ringtoneStr?.let { Uri.parse(it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

        val countdownLabel = TextView(this).apply {
            textSize = 28f
            gravity = Gravity.CENTER
        }
        val codeInput = EditText(this).apply {
            hint = "Enter stop code"
            gravity = Gravity.CENTER
        }
        val stopBtn = Button(this).apply {
            text = "Stop Alarm"
            setOnClickListener {
                if (codeInput.text.toString().trim() == expectedCode) {
                    finishAlarmAndReschedule()
                } else {
                    codeInput.text.clear()
                    codeInput.error = "Wrong code"
                }
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            fitsSystemWindows = true // Android 15+ edge-to-edge safe inset padding
            setPadding(48, 48, 48, 48)
            addView(TextView(context).apply {
                text = "$prayerName in 15 min · ${AlexandriaSchedule.savedPlaceName(context)}"
                textSize = 20f
                gravity = Gravity.CENTER
            })
            addView(countdownLabel)
            addView(codeInput)
            addView(stopBtn)
        }
        setContentView(root)

        startAlarmSound(uri)

        timer = object : CountDownTimer(120_000L, 1000L) {
            override fun onTick(msLeft: Long) {
                val sec = (msLeft / 1000L).toInt()
                countdownLabel.text = String.format("%02d:%02d", sec / 60, sec % 60)
            }
            override fun onFinish() = finishAlarmAndReschedule()
        }.start()
    }

    private fun startAlarmSound(uri: Uri) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .build()
            .also { audioManager?.requestAudioFocus(it) }

        val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val started = runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@AlarmActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        }.isSuccess

        if (!started && defaultUri != null && defaultUri != uri) {
            runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(this@AlarmActivity, defaultUri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
        }
    }

    private fun finishAlarmAndReschedule() {
        timer?.cancel()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(700)
        AlarmScheduler.scheduleNext(this)
        finish()
    }

    override fun onDestroy() {
        timer?.cancel()
        runCatching { player?.release() }
        super.onDestroy()
    }
}
