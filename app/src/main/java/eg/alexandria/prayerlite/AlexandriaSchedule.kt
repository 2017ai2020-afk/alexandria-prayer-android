package eg.alexandria.prayerlite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class PrayerTarget(
    val id: String,
    val prayerUtcMs: Long,
    val alarmUtcMs: Long,
    val placeName: String
)

/**
 * Resolves a manually entered place name (default: Alexandria, Egypt),
 * downloads 7 days of exact prayer times, and caches them locally with timezone.
 */
object AlexandriaSchedule {
    private const val PREFS = "alex_schedule_prefs"
    private const val KEY_WEEK_JSON = "week_json"
    private const val KEY_PLACE_NAME = "place_name"
    private const val KEY_PLACE_TZ = "place_tz"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"

    fun savedPlaceName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PLACE_NAME, "Alexandria, Egypt") ?: "Alexandria, Egypt"

    fun syncWeek(context: Context, internetNowMs: Long, placeInput: String? = null, force: Boolean = false): Boolean = runCatching {
        val rawPlace = (placeInput ?: savedPlaceName(context)).trim().ifEmpty { "Alexandria, Egypt" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!force &&
            prefs.getString(KEY_PLACE_NAME, null) == rawPlace &&
            !prefs.getString(KEY_WEEK_JSON, null).isNullOrEmpty() &&
            internetNowMs - prefs.getLong(KEY_LAST_SYNC_MS, 0L) < 12 * 3600_000L
        ) {
            return true
        }
        val encodedPlace = URLEncoder.encode(rawPlace, "UTF-8")

        val probeDay = SimpleDateFormat("dd-MM-yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(internetNowMs))

        val probeUrl = "https://api.aladhan.com/v1/timingsByAddress/$probeDay?address=$encodedPlace&school=0"
        val probeConn = (URL(probeUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
        }
        val probeBody = probeConn.inputStream.bufferedReader().use { it.readText() }
        probeConn.disconnect()

        val probeData = JSONObject(probeBody).getJSONObject("data")
        val meta = probeData.getJSONObject("meta")
        val lat = meta.getDouble("latitude")
        val lng = meta.getDouble("longitude")
        val tzId = meta.optString("timezone", "Africa/Cairo").ifEmpty { "Africa/Cairo" }
        val tz = TimeZone.getTimeZone(tzId)

        val dayFmt = SimpleDateFormat("dd-MM-yyyy", Locale.US).apply { timeZone = tz }
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val out = JSONArray()

        for (offset in 0 until 7) {
            val dayMs = internetNowMs + offset * 86_400_000L
            val ddMmYyyy = dayFmt.format(Date(dayMs))
            val dateKey = keyFmt.format(Date(dayMs))
            val url = "https://api.aladhan.com/v1/timings/$ddMmYyyy?latitude=$lat&longitude=$lng&timezonestring=${URLEncoder.encode(tzId, "UTF-8")}&school=0"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val timings = JSONObject(body).getJSONObject("data").getJSONObject("timings")
            val dayObj = JSONObject().put("dateKey", dateKey)
            for (p in listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")) {
                dayObj.put(p, timings.getString(p).substringBefore(" ").trim())
            }
            out.put(dayObj)
        }

        prefs.edit()
            .putString(KEY_PLACE_NAME, rawPlace)
            .putString(KEY_PLACE_TZ, tzId)
            .putString(KEY_WEEK_JSON, out.toString())
            .putLong(KEY_LAST_SYNC_MS, internetNowMs)
            .apply()
        true
    }.getOrDefault(false)

    fun nextAlarmTarget(context: Context, internetNowMs: Long, leadMinutes: Int = 15): PrayerTarget? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_WEEK_JSON, null) ?: return null
        val placeName = prefs.getString(KEY_PLACE_NAME, "Alexandria, Egypt") ?: "Alexandria, Egypt"
        val tzId = prefs.getString(KEY_PLACE_TZ, "Africa/Cairo") ?: "Africa/Cairo"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId)
        }
        val leadMs = leadMinutes * 60_000L

        for (i in 0 until arr.length()) {
            val day = arr.getJSONObject(i)
            val dateKey = day.getString("dateKey")
            for (p in listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")) {
                val time24 = day.getString(p)
                val prayerMs = parser.parse("$dateKey $time24")?.time ?: continue
                val alarmMs = prayerMs - leadMs
                if (alarmMs > internetNowMs + 1000L) {
                    return PrayerTarget(p, prayerMs, alarmMs, placeName)
                }
            }
        }
        return null
    }
}
