package eg.alexandria.prayerlite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

data class PrayerTarget(
    val id: String,
    val prayerUtcMs: Long,
    val alarmUtcMs: Long,
    val placeName: String,
    val prayerTimeStr: String,
    val mode: String = "pre"
)

data class ReminderSlot(
    val time: String,
    val note: String = ""
)

data class ReminderTarget(
    val key: String,
    val title: String,
    val category: String,
    val details: String,
    val timeDisplay: String,
    val durationMin: Int,
    val toneSel: String,
    val toneUri: String,
    val triggerUtcMs: Long,
    val alarmMode: String = "reminder"
)

object AlexandriaSchedule {
    private const val PREFS = "alex_schedule_prefs"
    private const val KEY_WEEK_JSON = "week_json"
    private const val KEY_PLACE_NAME = "place_name"
    private const val KEY_PLACE_TZ = "place_tz"
    private const val KEY_LAT = "place_lat"
    private const val KEY_LNG = "place_lng"
    private const val KEY_IS_EGYPT = "place_is_egypt"
    private const val KEY_SUNRISE = "sunrise"
    private const val KEY_HIJRI = "hijri"
    private const val KEY_METHOD = "method_name"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"
    private const val KEY_IS_OFFLINE_MATH = "is_offline_math"

    private data class CityCoord(
        val keywords: List<String>,
        val displayName: String,
        val lat: Double,
        val lng: Double,
        val tzId: String,
        val isEgypt: Boolean
    )

    private val KNOWN_CITIES = listOf(
        CityCoord(listOf("alexandria", "alex", "اسكندرية", "الإسكندرية"), "Alexandria, Egypt", 31.205753, 29.924526, "Africa/Cairo", true),
        CityCoord(listOf("cairo", "cario", "al qahirah", "القاهرة"), "Cairo, Egypt", 30.0444, 31.2357, "Africa/Cairo", true),
        CityCoord(listOf("giza", "الجيزة"), "Giza, Egypt", 30.0131, 31.2089, "Africa/Cairo", true),
        CityCoord(listOf("luxor", "الأقصر"), "Luxor, Egypt", 25.6872, 32.6396, "Africa/Cairo", true),
        CityCoord(listOf("aswan", "أسوان"), "Aswan, Egypt", 24.0889, 32.8998, "Africa/Cairo", true),
        CityCoord(listOf("port said", "بورسعيد"), "Port Said, Egypt", 31.2653, 32.3019, "Africa/Cairo", true),
        CityCoord(listOf("suez", "السويس"), "Suez, Egypt", 29.9668, 32.5498, "Africa/Cairo", true),
        CityCoord(listOf("mansoura", "المنصورة"), "Mansoura, Egypt", 31.0409, 31.3785, "Africa/Cairo", true),
        CityCoord(listOf("tanta", "طنطا"), "Tanta, Egypt", 30.7865, 31.0004, "Africa/Cairo", true),
        CityCoord(listOf("mecca", "makkah", "مكة"), "Mecca, Saudi Arabia", 21.4225, 39.8262, "Asia/Riyadh", false),
        CityCoord(listOf("medina", "madinah", "المدينة"), "Medina, Saudi Arabia", 24.5247, 39.5692, "Asia/Riyadh", false),
        CityCoord(listOf("riyadh", "الرياض"), "Riyadh, Saudi Arabia", 24.7136, 46.6753, "Asia/Riyadh", false),
        CityCoord(listOf("jeddah", "جدة"), "Jeddah, Saudi Arabia", 21.4858, 39.1925, "Asia/Riyadh", false),
        CityCoord(listOf("dubai", "دبي"), "Dubai, UAE", 25.2048, 55.2708, "Asia/Dubai", false),
        CityCoord(listOf("abu dhabi", "أبوظبي"), "Abu Dhabi, UAE", 24.4539, 54.3773, "Asia/Dubai", false),
        CityCoord(listOf("istanbul"), "Istanbul, Turkey", 41.0082, 28.9784, "Europe/Istanbul", false),
        CityCoord(listOf("london"), "London, United Kingdom", 51.5085, -0.1257, "Europe/London", false),
        CityCoord(listOf("paris"), "Paris, France", 48.8566, 2.3522, "Europe/Paris", false),
        CityCoord(listOf("new york", "nyc"), "New York, United States", 40.7128, -74.0060, "America/New_York", false),
        CityCoord(listOf("tokyo"), "Tokyo, Japan", 35.6762, 139.6503, "Asia/Tokyo", false)
    )

    private fun matchKnownCity(rawPlace: String): CityCoord? {
        val norm = rawPlace.trim().lowercase(Locale.US)
        return KNOWN_CITIES.firstOrNull { city ->
            city.keywords.any { kw -> norm.contains(kw) }
        }
    }

    fun savedPlaceName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PLACE_NAME, "Alexandria, Egypt") ?: "Alexandria, Egypt"

    fun savedTimezone(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PLACE_TZ, "Africa/Cairo") ?: "Africa/Cairo"

    fun savedMethodName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_METHOD, "Egyptian General Authority of Survey")
            ?: "Egyptian General Authority of Survey"

    fun savedSunrise(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SUNRISE, "06:30") ?: "06:30"

    fun savedHijri(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_HIJRI, "") ?: ""

    fun lastSyncMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_MS, 0L)

    fun savedIsOfflineMath(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_OFFLINE_MATH, false)

    fun loadWeekRows(context: Context): List<JSONObject> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_WEEK_JSON, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(it) }
        }
        return out
    }

    fun todayDateKey(context: Context, utcMs: Long): String {
        val tz = TimeZone.getTimeZone(savedTimezone(context))
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(Date(utcMs))
    }

    fun isFridayInSavedZone(context: Context, utcMs: Long): Boolean {
        val tz = TimeZone.getTimeZone(savedTimezone(context))
        val cal = Calendar.getInstance(tz).apply { timeInMillis = utcMs }
        return cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
    }

    fun isSunriseBackupArmedToday(context: Context, utcMs: Long): Boolean {
        val armed = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .getString("sunrise_backup_armed_date", "") ?: ""
        return armed.isNotEmpty() && armed == todayDateKey(context, utcMs)
    }

    fun setSunriseBackupArmedToday(context: Context, utcMs: Long, armed: Boolean) {
        val dk = if (armed) todayDateKey(context, utcMs) else ""
        context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
            .putString("sunrise_backup_armed_date", dk)
            .apply()
    }

    private const val KEY_MODEL_VER = "calc_model_ver"
    private const val CURRENT_MODEL_VER = 3

    fun ensureDefaultSchedule(context: Context, internetNowMs: Long) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getString(KEY_WEEK_JSON, null).isNullOrEmpty() && prefs.getInt(KEY_MODEL_VER, 0) >= CURRENT_MODEL_VER) return
        val existingPlace = prefs.getString(KEY_PLACE_NAME, null)
        val known = if (!existingPlace.isNullOrEmpty()) matchKnownCity(existingPlace) else null
        val coord = known ?: KNOWN_CITIES.first()
        saveCalculatedOfflineWeek(
            prefs,
            if (!existingPlace.isNullOrEmpty()) existingPlace else coord.displayName,
            known?.lat ?: prefs.getFloat(KEY_LAT, coord.lat.toFloat()).toDouble(),
            known?.lng ?: prefs.getFloat(KEY_LNG, coord.lng.toFloat()).toDouble(),
            prefs.getString(KEY_PLACE_TZ, coord.tzId) ?: coord.tzId,
            prefs.getBoolean(KEY_IS_EGYPT, coord.isEgypt),
            internetNowMs
        )
    }

    fun syncWeek(context: Context, internetNowMs: Long, placeInput: String? = null, force: Boolean = false): Boolean {
        val rawPlace = (placeInput ?: savedPlaceName(context)).trim().ifEmpty { "Alexandria, Egypt" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val known = matchKnownCity(rawPlace)
        val resolvedCoord = known ?: runCatching { geocodeCity(rawPlace) }.getOrNull()
        val targetQuery = resolvedCoord?.displayName ?: rawPlace

        val modelOutdated = prefs.getInt(KEY_MODEL_VER, 0) < CURRENT_MODEL_VER
        if (!force && !modelOutdated &&
            prefs.getString(KEY_PLACE_NAME, null).equals(targetQuery, ignoreCase = true) &&
            !prefs.getString(KEY_WEEK_JSON, null).isNullOrEmpty() &&
            internetNowMs - prefs.getLong(KEY_LAST_SYNC_MS, 0L) < 7 * 24 * 3600_000L
        ) {
            return true
        }

        // 1) Try fast Aladhan calendar fetch (single request per month, method=5 EGAS for Egypt)
        val liveOk = runCatching { fetchAladhanWeek(prefs, targetQuery, resolvedCoord, internetNowMs) }.getOrDefault(false)
        if (liveOk) return true

        // 2) Local astronomical formula matching EGAS
        if (resolvedCoord != null) {
            saveCalculatedOfflineWeek(prefs, resolvedCoord.displayName, resolvedCoord.lat, resolvedCoord.lng, resolvedCoord.tzId, resolvedCoord.isEgypt, internetNowMs)
            return true
        }

        return false
    }

    private fun fetchAladhanWeek(
        prefs: android.content.SharedPreferences,
        targetPlace: String,
        known: CityCoord?,
        internetNowMs: Long
    ): Boolean {
        val calUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = internetNowMs }
        val yr = calUtc.get(Calendar.YEAR)
        val mo = calUtc.get(Calendar.MONTH) + 1
        val encoded = URLEncoder.encode(targetPlace, "UTF-8")
        val isEgypt = known?.isEgypt ?: targetPlace.lowercase(Locale.US).contains("egypt")
        val methodParam = if (isEgypt) "&method=5" else ""

        val urlStr = if (known != null) {
            "https://api.aladhan.com/v1/calendar/" + yr + "/" + mo + "?latitude=" + known.lat + "&longitude=" + known.lng + methodParam
        } else {
            "https://api.aladhan.com/v1/calendarByAddress/" + yr + "/" + mo + "?address=" + encoded + methodParam
        }

        val month1Data = fetchJsonArrayFromAladhan(urlStr) ?: return false
        if (month1Data.length() == 0) return false

        val firstMeta = month1Data.getJSONObject(0).getJSONObject("meta")
        val tzId = known?.tzId ?: firstMeta.optString("timezone", "Africa/Cairo").ifEmpty { "Africa/Cairo" }
        val tz = TimeZone.getTimeZone(tzId)
        val methodName = firstMeta.optJSONObject("method")?.optString("name", "")?.ifEmpty {
            if (isEgypt) "Egyptian General Authority of Survey" else "Islamic Prayer Authority"
        } ?: if (isEgypt) "Egyptian General Authority of Survey" else "Islamic Prayer Authority"

        val dayByKey = LinkedHashMap<String, JSONObject>()
        var todaySunrise = ""
        var todayHijri = ""

        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val todayKey = keyFmt.format(Date(internetNowMs))

        fun ingestMonth(arr: JSONArray) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val dateObj = item.optJSONObject("date") ?: continue
                val gregDate = dateObj.optJSONObject("gregorian")?.optString("date", "") ?: ""
                // Aladhan gregorian.date is dd-MM-yyyy
                val parts = gregDate.split("-")
                if (parts.size != 3) continue
                val dateKey = parts[2] + "-" + parts[1] + "-" + parts[0]
                val timings = item.optJSONObject("timings") ?: continue
                val dayObj = JSONObject().put("dateKey", dateKey)
                for (p in listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")) {
                    dayObj.put(p, timings.getString(p).substringBefore(" ").trim())
                }
                val sr = timings.optString("Sunrise", "").substringBefore(" ").trim()
                if (sr.isNotEmpty()) dayObj.put("Sunrise", sr)
                dayByKey[dateKey] = dayObj
                if (dateKey == todayKey) {
                    todaySunrise = sr
                    val hObj = dateObj.optJSONObject("hijri")
                    if (hObj != null) {
                        val hd = hObj.optString("day", "")
                        val hm = hObj.optJSONObject("month")?.optString("en", "") ?: ""
                        val hy = hObj.optString("year", "")
                        if (hd.isNotEmpty() && hm.isNotEmpty()) {
                            todayHijri = hd + " " + hm + " " + hy + " AH"
                        }
                    }
                }
            }
        }

        ingestMonth(month1Data)

        // Check if 7-day range crosses into next calendar month
        val lastNeedKey = keyFmt.format(Date(internetNowMs + 6 * 86_400_000L))
        if (!dayByKey.containsKey(lastNeedKey)) {
            val nextCal = Calendar.getInstance(tz).apply {
                timeInMillis = internetNowMs + 6 * 86_400_000L
            }
            val ny = nextCal.get(Calendar.YEAR)
            val nm = nextCal.get(Calendar.MONTH) + 1
            val nextUrl = if (known != null) {
                "https://api.aladhan.com/v1/calendar/" + ny + "/" + nm + "?latitude=" + known.lat + "&longitude=" + known.lng + methodParam
            } else {
                "https://api.aladhan.com/v1/calendarByAddress/" + ny + "/" + nm + "?address=" + encoded + methodParam
            }
            val month2Data = runCatching { fetchJsonArrayFromAladhan(nextUrl) }.getOrNull()
            if (month2Data != null) ingestMonth(month2Data)
        }

        val out = JSONArray()
        for (offset in 0 until 7) {
            val k = keyFmt.format(Date(internetNowMs + offset * 86_400_000L))
            val row = dayByKey[k]
            if (row != null) {
                out.put(row)
            } else if (known != null) {
                val calc = computeAstronomicalDay(k, known.lat, known.lng, tz, known.isEgypt)
                out.put(calc.first)
            }
        }

        if (out.length() == 0) return false

        val targetLat = known?.lat ?: firstMeta.optDouble("latitude", 31.205753)
        val targetLng = known?.lng ?: firstMeta.optDouble("longitude", 29.924526)

        prefs.edit()
            .putString(KEY_PLACE_NAME, targetPlace)
            .putString(KEY_PLACE_TZ, tzId)
            .putFloat(KEY_LAT, targetLat.toFloat())
            .putFloat(KEY_LNG, targetLng.toFloat())
            .putBoolean(KEY_IS_EGYPT, isEgypt)
            .putString(KEY_WEEK_JSON, out.toString())
            .putString(KEY_SUNRISE, todaySunrise)
            .putString(KEY_HIJRI, todayHijri)
            .putString(KEY_METHOD, methodName)
            .putLong(KEY_LAST_SYNC_MS, internetNowMs)
            .putBoolean(KEY_IS_OFFLINE_MATH, false)
            .putInt(KEY_MODEL_VER, CURRENT_MODEL_VER)
            .apply()
        return true
    }

    private fun fetchJsonArrayFromAladhan(urlStr: String): JSONArray? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("User-Agent", "PrayerTimes/2.0 (Android)")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            return null
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return JSONObject(body).optJSONArray("data")
    }

    private fun geocodeCity(query: String): CityCoord? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" + enc + "&count=1&language=en&format=json"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("User-Agent", "PrayerTimes/2.0 (Android)")
        }
        val body = try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val results = JSONObject(body).optJSONArray("results") ?: return null
        if (results.length() == 0) return null
        val first = results.getJSONObject(0)
        val name = first.optString("name", query)
        val country = first.optString("country", "")
        val display = if (country.isNotEmpty()) name + ", " + country else name
        val lat = first.getDouble("latitude")
        val lng = first.getDouble("longitude")
        val tzId = first.optString("timezone", "UTC").ifEmpty { "UTC" }
        val cc = first.optString("country_code", "")
        return CityCoord(listOf(), display, lat, lng, tzId, cc.equals("EG", ignoreCase = true))
    }

    private fun saveCalculatedOfflineWeek(
        prefs: android.content.SharedPreferences,
        placeName: String,
        lat: Double,
        lng: Double,
        tzId: String,
        isEgypt: Boolean,
        internetNowMs: Long
    ) {
        val tz = TimeZone.getTimeZone(tzId)
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val out = JSONArray()
        var firstSunrise = "06:30"
        for (offset in 0 until 7) {
            val k = keyFmt.format(Date(internetNowMs + offset * 86_400_000L))
            val res = computeAstronomicalDay(k, lat, lng, tz, isEgypt)
            out.put(res.first)
            if (offset == 0) firstSunrise = res.second
        }
        val method = if (isEgypt) "Egyptian General Authority of Survey" else "Muslim World League"
        val cc = NativeHolidays.countryCode(placeName, tzId)
        val hijriStr = NativeHolidays.formatHijriForEpochMs(internetNowMs, tzId, false, cc)
        prefs.edit()
            .putString(KEY_PLACE_NAME, placeName)
            .putString(KEY_PLACE_TZ, tzId)
            .putFloat(KEY_LAT, lat.toFloat())
            .putFloat(KEY_LNG, lng.toFloat())
            .putBoolean(KEY_IS_EGYPT, isEgypt)
            .putString(KEY_WEEK_JSON, out.toString())
            .putString(KEY_SUNRISE, firstSunrise)
            .putString(KEY_HIJRI, hijriStr)
            .putString(KEY_METHOD, method)
            .putLong(KEY_LAST_SYNC_MS, internetNowMs)
            .putBoolean(KEY_IS_OFFLINE_MATH, true)
            .putInt(KEY_MODEL_VER, CURRENT_MODEL_VER)
            .apply()
    }

    private fun computeAstronomicalDay(
        dateKey: String,
        latDeg: Double,
        lngDeg: Double,
        tz: TimeZone,
        isEgypt: Boolean
    ): Pair<JSONObject, String> {
        val parts = dateKey.split("-").map { it.toInt() }
        var y = parts[0]
        var m = parts[1]
        val dDay = parts[2]

        val noonFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
        val noonMs = noonFmt.parse(dateKey + " 12:00")?.time ?: System.currentTimeMillis()
        val tzHours = tz.getOffset(noonMs) / 3600000.0

        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2.0 - a + floor(a / 4.0)
        val jd = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + dDay + b - 1524.5

        val d = jd - 2451545.0 + 0.5 - lngDeg / 360.0
        val g = Math.toRadians(((357.529 + 0.98560028 * d) % 360.0 + 360.0) % 360.0)
        val qDeg = ((280.459 + 0.98564736 * d) % 360.0 + 360.0) % 360.0
        val lRad = Math.toRadians(((qDeg + 1.915 * sin(g) + 0.020 * sin(2 * g)) % 360.0 + 360.0) % 360.0)
        val eRad = Math.toRadians(23.439 - 0.00000036 * d)

        val decl = asin(sin(eRad) * sin(lRad))
        var raHours = Math.toDegrees(atan2(cos(eRad) * sin(lRad), cos(lRad))) / 15.0
        while (raHours < 0.0) raHours += 24.0
        while (raHours >= 24.0) raHours -= 24.0

        var eqt = qDeg / 15.0 - raHours
        if (eqt > 12.0) eqt -= 24.0
        if (eqt < -12.0) eqt += 24.0

        val dhuhr = 12.0 + tzHours - lngDeg / 15.0 - eqt
        val latRad = Math.toRadians(latDeg)

        fun sunAngleHours(angleDeg: Double): Double {
            val top = -sin(Math.toRadians(angleDeg)) - sin(latRad) * sin(decl)
            val bottom = cos(latRad) * cos(decl)
            val cosH = (top / bottom).coerceIn(-0.9999, 0.9999)
            return Math.toDegrees(acos(cosH)) / 15.0
        }

        fun asrHours(): Double {
            val angleRad = atan(1.0 / (1.0 + tan(abs(latRad - decl))))
            val top = sin(angleRad) - sin(latRad) * sin(decl)
            val bottom = cos(latRad) * cos(decl)
            val cosH = (top / bottom).coerceIn(-0.9999, 0.9999)
            return Math.toDegrees(acos(cosH)) / 15.0
        }

        val fajrAngle = if (isEgypt) 19.5 else 18.0
        val ishaAngle = if (isEgypt) 17.5 else 17.0

        val fajrH = dhuhr - sunAngleHours(fajrAngle)
        val sunriseH = dhuhr - sunAngleHours(0.833)
        val dhuhrH = dhuhr
        val asrH = dhuhr + asrHours()
        val maghribH = dhuhr + sunAngleHours(0.833)
        val ishaH = dhuhr + sunAngleHours(ishaAngle)

        fun fmtH(hr: Double): String {
            var mins = (hr * 60.0).roundToInt()
            mins = ((mins % 1440) + 1440) % 1440
            return String.format(Locale.US, "%02d:%02d", mins / 60, mins % 60)
        }

        val srStr = fmtH(sunriseH)
        val obj = JSONObject()
            .put("dateKey", dateKey)
            .put("Fajr", fmtH(fajrH))
            .put("Sunrise", srStr)
            .put("Dhuhr", fmtH(dhuhrH))
            .put("Asr", fmtH(asrH))
            .put("Maghrib", fmtH(maghribH))
            .put("Isha", fmtH(ishaH))
        return Pair(obj, srStr)
    }

    fun nextAlarmTarget(context: Context, internetNowMs: Long, leadMinutes: Int = 15): PrayerTarget? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val settingsPrefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_WEEK_JSON, null) ?: return null
        val placeName = prefs.getString(KEY_PLACE_NAME, "Alexandria, Egypt") ?: "Alexandria, Egypt"
        val tzId = prefs.getString(KEY_PLACE_TZ, "Africa/Cairo") ?: "Africa/Cairo"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId)
        }
        val dispFmt = SimpleDateFormat("h:mm a", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId)
        }
        val leadMs = leadMinutes * 60_000L
        var best: PrayerTarget? = null

        for (i in 0 until arr.length()) {
            val day = arr.getJSONObject(i)
            val dateKey = day.getString("dateKey")
            for (p in listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")) {
                if (!settingsPrefs.getBoolean("enabled_" + p, true)) continue
                val time24 = day.getString(p)
                val prayerMs = parser.parse(dateKey + " " + time24)?.time ?: continue
                val pretty = dispFmt.format(Date(prayerMs))

                val preMs = prayerMs - leadMs
                if (preMs > internetNowMs) {
                    val cand = PrayerTarget(p, prayerMs, preMs, placeName, pretty, "pre")
                    if (best == null || cand.alarmUtcMs < best.alarmUtcMs) best = cand
                }
                if (prayerMs > internetNowMs) {
                    val cand = PrayerTarget(p, prayerMs, prayerMs, placeName, pretty, "adhan")
                    if (best == null || cand.alarmUtcMs < best.alarmUtcMs) best = cand
                }
            }
            if (isSunriseBackupArmedToday(context, internetNowMs) && dateKey == todayDateKey(context, internetNowMs)) {
                val sr24 = day.optString("Sunrise", savedSunrise(context))
                val srMs = parser.parse(dateKey + " " + sr24)?.time
                if (srMs != null && srMs > internetNowMs) {
                    val cand = PrayerTarget("Sunrise", srMs, srMs, placeName, dispFmt.format(Date(srMs)), "sunrise-backup")
                    if (best == null || cand.alarmUtcMs < best.alarmUtcMs) best = cand
                }
            }
        }
        return best
    }

    fun shiftDateKey(dateKey: String, deltaDays: Int): String {
        val parts = dateKey.split("-")
        if (parts.size != 3) return dateKey
        val y = parts[0].toIntOrNull() ?: return dateKey
        val m = parts[1].toIntOrNull() ?: return dateKey
        val d = parts[2].toIntOrNull() ?: return dateKey
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(y, m - 1, d, 12, 0, 0)
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(cal.time)
    }

    fun prayerTimestampForDate(context: Context, dateKey: String, prayerName: String): Long? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val tzId = prefs.getString(KEY_PLACE_TZ, "Africa/Cairo") ?: "Africa/Cairo"
        val tz = TimeZone.getTimeZone(tzId)
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }

        val raw = prefs.getString(KEY_WEEK_JSON, null)
        if (!raw.isNullOrEmpty()) {
            val arr = runCatching { JSONArray(raw) }.getOrNull()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.optString("dateKey") == dateKey) {
                        val t24 = obj.optString(prayerName, "")
                        if (t24.isNotEmpty()) {
                            parser.parse(dateKey + " " + t24)?.time?.let { return it }
                        }
                    }
                }
            }
        }

        val lat = prefs.getFloat(KEY_LAT, 31.205753f).toDouble()
        val lng = prefs.getFloat(KEY_LNG, 29.924526f).toDouble()
        val isEgypt = prefs.getBoolean(KEY_IS_EGYPT, tzId == "Africa/Cairo")
        val calcObj = runCatching { computeAstronomicalDay(dateKey, lat, lng, tz, isEgypt).first }.getOrNull()
            ?: return null
        val t24 = calcObj.optString(prayerName, "")
        if (t24.isEmpty()) return null
        return parser.parse(dateKey + " " + t24)?.time
    }

    fun savedReminderSlots(context: Context): List<ReminderSlot> {
        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val rawSlots = settings.getString("rem_daily_slots_json", null)
        val out = ArrayList<ReminderSlot>()
        if (!rawSlots.isNullOrEmpty()) {
            runCatching { JSONArray(rawSlots) }.getOrNull()?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val t = obj.optString("time", "").trim()
                    val note = enforceMaxWords(obj.optString("note", ""), 5)
                    if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && out.none { it.time == t }) {
                        out.add(ReminderSlot(t, note))
                    }
                }
            }
        }
        if (out.isNotEmpty()) return out.take(3)
        return savedReminderTimes(context).map { ReminderSlot(it, "") }
    }

    fun saveReminderSlots(context: Context, slots: List<ReminderSlot>) {
        val dedup = LinkedHashMap<String, ReminderSlot>()
        for (s in slots) {
            val t = s.time.trim()
            if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && !dedup.containsKey(t)) {
                dedup[t] = ReminderSlot(t, enforceMaxWords(s.note, 5))
            }
        }
        val sorted = dedup.values.sortedBy { it.time }.take(3)
        val finalSlots = if (sorted.isEmpty()) {
            listOf(ReminderSlot("10:00", ""), ReminderSlot("22:00", ""))
        } else sorted

        val slotsArr = JSONArray()
        val timesArr = JSONArray()
        for (s in finalSlots) {
            slotsArr.put(JSONObject().put("time", s.time).put("note", s.note))
            timesArr.put(s.time)
        }
        context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE).edit()
            .putString("rem_daily_slots_json", slotsArr.toString())
            .putString("rem_daily_times_json", timesArr.toString())
            .apply()
    }

    fun savedReminderTimes(context: Context): List<String> {
        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = settings.getString("rem_daily_times_json", null)
        val out = ArrayList<String>()
        if (!raw.isNullOrEmpty()) {
            runCatching { JSONArray(raw) }.getOrNull()?.let { arr ->
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i, "").trim()
                    if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && !out.contains(t)) {
                        out.add(t)
                    }
                }
            }
        }
        return if (out.isEmpty()) listOf("10:00", "22:00") else out.take(3)
    }

    fun saveReminderTimes(context: Context, times: List<String>) {
        val existingNotes = savedReminderSlots(context).associate { it.time to it.note }
        val cleaned = times
            .map { it.trim() }
            .filter { it.matches(Regex("^[0-9]{2}:[0-9]{2}$")) }
            .distinct()
            .sorted()
            .take(3)
        val finalTimes = if (cleaned.isEmpty()) listOf("10:00", "22:00") else cleaned
        saveReminderSlots(context, finalTimes.map { t -> ReminderSlot(t, existingNotes[t] ?: "") })
    }

    private fun isDateKeyInRamadan(context: Context, dateKey: String): Boolean {
        val p = dateKey.split("-")
        if (p.size != 3) return false
        val y = p[0].toIntOrNull() ?: return false
        val m = p[1].toIntOrNull() ?: return false
        val d = p[2].toIntOrNull() ?: return false
        val cc = NativeHolidays.countryCode(savedPlaceName(context), savedTimezone(context))
        return NativeHolidays.hijriPartsForYmd(y, m, d, false, cc).month == 9
    }

    fun cleanupExpiredReminders(context: Context, internetNowMs: Long) {
        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = settings.getString("pinned_reminders_json", null) ?: return
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        if (arr.length() == 0) return

        val tz = TimeZone.getTimeZone(savedTimezone(context))
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
        val globalSlots = savedReminderSlots(context)
        val globalDayOffset = settings.getString("rem_day_offset", "day_before") ?: "day_before"
        val gSuhoorEn = settings.getBoolean("fasting_suhoor_enabled", true)
        val gSuhoorOff = settings.getInt("fasting_suhoor_offset_min", 60).let { if (it == 90 || it == 120) it else 60 }
        val gNightEn = settings.getBoolean("fasting_night_prayer_enabled", true)
        val gNightTime = settings.getString("fasting_night_prayer_time", "12:00")?.ifEmpty { "12:00" } ?: "12:00"
        val gRemEn = settings.getBoolean("fasting_reminder_enabled", true)
        val gRemTime = settings.getString("fasting_reminder_time", "21:00")?.ifEmpty { "21:00" } ?: "21:00"

        val kept = JSONArray()
        val removedIds = HashSet<String>()
        var changed = false

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id", "")
            val dateKey = item.optString("dateKey", "")
            val cat = item.optString("category", "custom")
            val title = item.optString("title", "").trim()
            if (id.isEmpty() || dateKey.length != 10 || title.isEmpty()) {
                changed = true
                continue
            }

            val triggers = ArrayList<Long>()
            if (cat == "fasting") {
                val inRamadan = isDateKeyInRamadan(context, dateKey)
                val sEn = if (item.has("suhoorEnabled")) item.optBoolean("suhoorEnabled", gSuhoorEn) else gSuhoorEn
                val sOff = item.optInt("suhoorOffsetMin", -1).let { if (it == 60 || it == 90 || it == 120) it else gSuhoorOff }
                val nEn = if (item.has("nightPrayerEnabled")) item.optBoolean("nightPrayerEnabled", gNightEn) else gNightEn
                val nTime = item.optString("nightPrayerTime", "").trim().ifEmpty { gNightTime }
                val rEn = if (item.has("fastingRemEnabled")) item.optBoolean("fastingRemEnabled", gRemEn) else gRemEn
                val rTime = item.optString("fastingRemTime", "").trim().ifEmpty { gRemTime }

                if (sEn) {
                    prayerTimestampForDate(context, dateKey, "Fajr")?.let { triggers.add(it - sOff * 60_000L) }
                }
                if (nEn) {
                    parser.parse(dateKey + " " + nTime)?.time?.let { triggers.add(it) }
                }
                if (rEn && !inRamadan) {
                    parser.parse(shiftDateKey(dateKey, -1) + " " + rTime)?.time?.let { triggers.add(it) }
                }
                if (triggers.isEmpty()) {
                    parser.parse(dateKey + " 23:59")?.time?.let { triggers.add(it) }
                }
            } else {
                val isCustomized = item.optBoolean("customCustomized", false)
                val itemSlots = ArrayList<ReminderSlot>()
                item.optJSONArray("customSlots")?.let { csArr ->
                    for (k in 0 until csArr.length()) {
                        val so = csArr.optJSONObject(k) ?: continue
                        val t = so.optString("time", "").trim()
                        if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && itemSlots.none { it.time == t }) {
                            itemSlots.add(ReminderSlot(t, enforceMaxWords(so.optString("note", ""), 5)))
                        }
                    }
                }
                if (itemSlots.isEmpty()) {
                    item.optJSONArray("customTimes")?.let { ctArr ->
                        for (k in 0 until ctArr.length()) {
                            val t = ctArr.optString(k, "").trim()
                            if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && itemSlots.none { it.time == t }) {
                                itemSlots.add(ReminderSlot(t, ""))
                            }
                        }
                    }
                }
                val slotsToUse = when {
                    isCustomized -> itemSlots.take(3)
                    itemSlots.isNotEmpty() -> itemSlots.take(3)
                    else -> globalSlots
                }
                val itemDayOff = item.optString("customDayOffset", "global")
                val effSameDay = when (itemDayOff) {
                    "same_day" -> true
                    "day_before" -> false
                    else -> (globalDayOffset == "same_day")
                }
                val trigDate = if (effSameDay) dateKey else shiftDateKey(dateKey, -1)
                for (sl in slotsToUse) {
                    parser.parse(trigDate + " " + sl.time)?.time?.let { triggers.add(it) }
                }
                if (triggers.isEmpty()) {
                    parser.parse(dateKey + " 23:59")?.time?.let { triggers.add(it) }
                }
            }

            if (triggers.any { it > internetNowMs }) {
                kept.put(item)
            } else {
                changed = true
                removedIds.add(id)
            }
        }

        if (changed) {
            val edit = settings.edit().putString("pinned_reminders_json", kept.toString())
            val sentRaw = settings.getString("sent_reminder_keys_json", null)
            if (!sentRaw.isNullOrEmpty() && removedIds.isNotEmpty()) {
                runCatching { JSONArray(sentRaw) }.getOrNull()?.let { sa ->
                    val keptSent = JSONArray()
                    for (k in 0 until sa.length()) {
                        val sk = sa.optString(k, "")
                        val match = removedIds.any { rid -> sk.startsWith("rem:" + rid + ":") || sk.startsWith("fast:" + rid + ":") }
                        if (!match && sk.isNotEmpty()) keptSent.put(sk)
                    }
                    edit.putString("sent_reminder_keys_json", keptSent.toString())
                }
            }
            edit.commit()
        }
    }

    fun nextReminderTarget(context: Context, internetNowMs: Long): ReminderTarget? {
        cleanupExpiredReminders(context, internetNowMs)
        val settings = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val sentRaw = settings.getString("sent_reminder_keys_json", null)
        val sentSet = HashSet<String>()
        if (!sentRaw.isNullOrEmpty()) {
            runCatching { JSONArray(sentRaw) }.getOrNull()?.let { sa ->
                for (i in 0 until sa.length()) sentSet.add(sa.optString(i))
            }
        }

        val dayOffset = settings.getString("rem_day_offset", "day_before") ?: "day_before"
        val durationMin = settings.getInt("rem_duration_minutes", 4).let { if (it == 2 || it == 4 || it == 6) it else 4 }
        val globalSlots = savedReminderSlots(context)
        val globalToneSel = settings.getString("rem_tone_sel", "default") ?: "default"
        val globalToneUri = settings.getString("rem_tone_uri", "") ?: ""

        val fastDurMin = settings.getInt("fasting_duration_minutes", 4).let { if (it == 2 || it == 4 || it == 6) it else 4 }
        val fastToneSel = settings.getString("fasting_tone_sel", "default") ?: "default"
        val fastToneUri = settings.getString("fasting_tone_uri", "") ?: ""
        val gSuhoorEn = settings.getBoolean("fasting_suhoor_enabled", true)
        val gSuhoorOff = settings.getInt("fasting_suhoor_offset_min", 60).let { if (it == 90 || it == 120) it else 60 }
        val gNightEn = settings.getBoolean("fasting_night_prayer_enabled", true)
        val gNightTime = settings.getString("fasting_night_prayer_time", "12:00")?.ifEmpty { "12:00" } ?: "12:00"
        val gRemEn = settings.getBoolean("fasting_reminder_enabled", true)
        val gRemTime = settings.getString("fasting_reminder_time", "21:00")?.ifEmpty { "21:00" } ?: "21:00"

        val tz = TimeZone.getTimeZone(savedTimezone(context))
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
        val hhmmFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }
        val isAr = AppLocale.isAr(context)
        val todayKey = todayDateKey(context, internetNowMs)
        val cc = NativeHolidays.countryCode(savedPlaceName(context), savedTimezone(context))

        var best: ReminderTarget? = null

        fun considerCandidate(cand: ReminderTarget) {
            if (cand.triggerUtcMs <= internetNowMs + 1000L) return
            if (sentSet.contains(cand.key)) return
            if (best == null || cand.triggerUtcMs < best!!.triggerUtcMs) {
                best = cand
            }
        }

        // 1. Pinned reminders (including non-Ramadan pinned fasting days)
        val raw = settings.getString("pinned_reminders_json", null)
        val arr = if (!raw.isNullOrEmpty()) runCatching { JSONArray(raw) }.getOrNull() else null
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id", "")
                val dateKey = item.optString("dateKey", "")
                val cat = item.optString("category", "custom")
                val title = item.optString("title", "").trim()
                if (id.isEmpty() || dateKey.length != 10 || title.isEmpty()) continue

                val itemToneSel = item.optString("customToneSel", "default").ifEmpty { "default" }
                val itemToneUri = item.optString("customToneUri", "")

                if (cat == "fasting") {
                    if (isDateKeyInRamadan(context, dateKey)) continue
                    val effToneSel = if (itemToneSel != "default") itemToneSel else fastToneSel
                    val effToneUri = if (itemToneSel != "default") itemToneUri else fastToneUri
                    val sEn = if (item.has("suhoorEnabled")) item.optBoolean("suhoorEnabled", gSuhoorEn) else gSuhoorEn
                    val sOff = item.optInt("suhoorOffsetMin", -1).let { if (it == 60 || it == 90 || it == 120) it else gSuhoorOff }
                    val nEn = if (item.has("nightPrayerEnabled")) item.optBoolean("nightPrayerEnabled", gNightEn) else gNightEn
                    val nTime = item.optString("nightPrayerTime", "").trim().ifEmpty { gNightTime }
                    val rEn = if (item.has("fastingRemEnabled")) item.optBoolean("fastingRemEnabled", gRemEn) else gRemEn
                    val rTime = item.optString("fastingRemTime", "").trim().ifEmpty { gRemTime }
                    val noteSuffix = if (title.isNotEmpty() && !title.equals("Fasting", ignoreCase = true) && title != AppLocale.tr(isAr, "Fasting", "صيام")) " · " + title else ""

                    if (sEn) {
                        val fajrMs = prayerTimestampForDate(context, dateKey, "Fajr")
                        if (fajrMs != null) {
                            val trigMs = fajrMs - sOff * 60_000L
                            val t24 = hhmmFmt.format(Date(trigMs))
                            val disp = AppLocale.format24To12(t24, isAr)
                            val leadStr = AppLocale.formatFastingLead(sOff, isAr)
                            considerCandidate(ReminderTarget(
                                key = "fast:" + id + ":suhoor:" + dateKey + ":" + sOff,
                                title = AppLocale.trFastingSubName("suhoor", isAr),
                                category = "fasting",
                                details = AppLocale.tr(isAr, "Fasting", "صيام") + noteSuffix + " · " + leadStr + " " + AppLocale.trPrayerName("Fajr", false, isAr) + " · ⁦" + disp + "⁩",
                                timeDisplay = disp,
                                durationMin = fastDurMin,
                                toneSel = effToneSel,
                                toneUri = effToneUri,
                                triggerUtcMs = trigMs,
                                alarmMode = "fasting"
                            ))
                        }
                    }
                    if (nEn) {
                        val trigMs = parser.parse(dateKey + " " + nTime)?.time
                        if (trigMs != null) {
                            val disp = AppLocale.format24To12(nTime, isAr)
                            considerCandidate(ReminderTarget(
                                key = "fast:" + id + ":night:" + dateKey + ":" + nTime,
                                title = AppLocale.trFastingSubName("night", isAr),
                                category = "fasting",
                                details = AppLocale.tr(isAr, "Fasting", "صيام") + noteSuffix + " · " + dateKey + " · ⁦" + disp + "⁩",
                                timeDisplay = disp,
                                durationMin = fastDurMin,
                                toneSel = effToneSel,
                                toneUri = effToneUri,
                                triggerUtcMs = trigMs,
                                alarmMode = "fasting"
                            ))
                        }
                    }
                    if (rEn) {
                        val prevKey = shiftDateKey(dateKey, -1)
                        val trigMs = parser.parse(prevKey + " " + rTime)?.time
                        if (trigMs != null) {
                            val disp = AppLocale.format24To12(rTime, isAr)
                            considerCandidate(ReminderTarget(
                                key = "fast:" + id + ":frem:" + dateKey + ":" + rTime,
                                title = AppLocale.trFastingSubName("reminder", isAr),
                                category = "fasting",
                                details = AppLocale.tr(isAr, "Tomorrow", "غداً") + " (" + dateKey + ")" + noteSuffix + " · ⁦" + disp + "⁩",
                                timeDisplay = disp,
                                durationMin = fastDurMin,
                                toneSel = effToneSel,
                                toneUri = effToneUri,
                                triggerUtcMs = trigMs,
                                alarmMode = "fasting"
                            ))
                        }
                    }
                    continue
                }

                val isCustomized = item.optBoolean("customCustomized", false)
                val customSlotsList = ArrayList<ReminderSlot>()
                item.optJSONArray("customSlots")?.let { csArr ->
                    for (k in 0 until csArr.length()) {
                        val so = csArr.optJSONObject(k) ?: continue
                        val t = so.optString("time", "").trim()
                        if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && customSlotsList.none { it.time == t }) {
                            customSlotsList.add(ReminderSlot(t, enforceMaxWords(so.optString("note", ""), 5)))
                        }
                    }
                }
                if (customSlotsList.isEmpty()) {
                    item.optJSONArray("customTimes")?.let { ctArr ->
                        for (k in 0 until ctArr.length()) {
                            val t = ctArr.optString(k, "").trim()
                            if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && customSlotsList.none { it.time == t }) {
                                customSlotsList.add(ReminderSlot(t, ""))
                            }
                        }
                    }
                }
                val slotsToUse = when {
                    isCustomized -> customSlotsList.take(3)
                    customSlotsList.isNotEmpty() -> customSlotsList.take(3)
                    else -> globalSlots
                }
                if (slotsToUse.isEmpty()) continue

                val itemDayOff = item.optString("customDayOffset", "global")
                val effDayOffset = if (itemDayOff == "same_day" || itemDayOff == "day_before") itemDayOff else dayOffset
                val isSameDay = (effDayOffset == "same_day") || (dateKey == todayKey && itemDayOff == "global")
                val effToneSel = if (itemToneSel != "default") itemToneSel else globalToneSel
                val effToneUri = if (itemToneSel != "default") itemToneUri else globalToneUri
                val triggerDateKey = if (isSameDay) dateKey else shiftDateKey(dateKey, -1)
                val catLabel = AppLocale.trReminderCategory(cat, isAr)
                val dayTag = if (isSameDay) AppLocale.tr(isAr, "Today", "اليوم") else AppLocale.tr(isAr, "Tomorrow", "غداً")

                for (slot in slotsToUse) {
                    val triggerMs = parser.parse(triggerDateKey + " " + slot.time)?.time ?: continue
                    val rKey = "rem:" + id + ":" + effDayOffset + ":" + slot.time + ":" + triggerDateKey
                    val dispTime = AppLocale.format24To12(slot.time, isAr)
                    val notePrefix = if (slot.note.isNotEmpty()) slot.note + " · " else ""
                    val details = notePrefix + catLabel + " · " + dayTag + " (" + dateKey + ") · ⁦" + dispTime + "⁩"
                    considerCandidate(ReminderTarget(
                        key = rKey,
                        title = title,
                        category = cat,
                        details = details,
                        timeDisplay = dispTime,
                        durationMin = durationMin,
                        toneSel = effToneSel,
                        toneUri = effToneUri,
                        triggerUtcMs = triggerMs,
                        alarmMode = "reminder"
                    ))
                }
            }
        }

        // 2. Automatic Ramadan Fasting Days (Hijri month == 9, Alarm 3 always disabled/skipped)
        val ovRaw = settings.getString("ramadan_fasting_overrides_json", null)
        val ovRoot = if (!ovRaw.isNullOrEmpty()) runCatching { JSONObject(ovRaw) }.getOrNull() else null
        for (dOff in 0..35) {
            val dk = shiftDateKey(todayKey, dOff)
            val dpParts = dk.split("-")
            if (dpParts.size != 3) continue
            val y = dpParts[0].toIntOrNull() ?: continue
            val m = dpParts[1].toIntOrNull() ?: continue
            val d = dpParts[2].toIntOrNull() ?: continue
            val hp = NativeHolidays.hijriPartsForYmd(y, m, d, isAr, cc)
            if (hp.month != 9) continue

            val ov = ovRoot?.optJSONObject(dk)
            val sEn = ov?.optBoolean("suhoorEnabled", gSuhoorEn) ?: gSuhoorEn
            val sOff = (ov?.optInt("suhoorOffsetMin", -1) ?: -1).let { if (it == 60 || it == 90 || it == 120) it else gSuhoorOff }
            val nEn = ov?.optBoolean("nightPrayerEnabled", gNightEn) ?: gNightEn
            val nTime = ov?.optString("nightPrayerTime", "")?.trim()?.ifEmpty { gNightTime } ?: gNightTime
            val ovToneSel = ov?.optString("customToneSel", "default")?.ifEmpty { "default" } ?: "default"
            val ovToneUri = ov?.optString("customToneUri", "") ?: ""
            val effToneSel = if (ovToneSel != "default") ovToneSel else fastToneSel
            val effToneUri = if (ovToneSel != "default") ovToneUri else fastToneUri

            if (sEn) {
                val fajrMs = prayerTimestampForDate(context, dk, "Fajr")
                if (fajrMs != null) {
                    val trigMs = fajrMs - sOff * 60_000L
                    val t24 = hhmmFmt.format(Date(trigMs))
                    val disp = AppLocale.format24To12(t24, isAr)
                    val leadStr = AppLocale.formatFastingLead(sOff, isAr)
                    considerCandidate(ReminderTarget(
                        key = "ramadan:" + dk + ":suhoor:" + sOff,
                        title = AppLocale.trFastingSubName("suhoor", isAr),
                        category = "fasting",
                        details = hp.label + " · " + leadStr + " " + AppLocale.trPrayerName("Fajr", false, isAr) + " · ⁦" + disp + "⁩",
                        timeDisplay = disp,
                        durationMin = fastDurMin,
                        toneSel = effToneSel,
                        toneUri = effToneUri,
                        triggerUtcMs = trigMs,
                        alarmMode = "fasting"
                    ))
                }
            }
            if (nEn) {
                val trigMs = parser.parse(dk + " " + nTime)?.time
                if (trigMs != null) {
                    val disp = AppLocale.format24To12(nTime, isAr)
                    considerCandidate(ReminderTarget(
                        key = "ramadan:" + dk + ":night:" + nTime,
                        title = AppLocale.trFastingSubName("night", isAr),
                        category = "fasting",
                        details = hp.label + " · ⁦" + disp + "⁩",
                        timeDisplay = disp,
                        durationMin = fastDurMin,
                        toneSel = effToneSel,
                        toneUri = effToneUri,
                        triggerUtcMs = trigMs,
                        alarmMode = "fasting"
                    ))
                }
            }
        }
        return best
    }
}
