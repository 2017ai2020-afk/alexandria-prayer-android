package eg.alexandria.prayerlite

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.icu.util.Calendar as IcuCalendar
import android.icu.util.IslamicCalendar
import android.icu.util.TimeZone as IcuTimeZone
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

data class HolidayItem(
    val dateKey: String,
    val name: String,
    val category: String,
    val isVacation: Boolean,
    val shiftedFromDateKey: String = "",
    val localName: String = ""
)

data class PinnedReminder(
    val id: String,
    val dateKey: String,
    val category: String, // vacation | festival | custom | fasting
    val title: String,
    val customTimes: List<String> = emptyList(),
    val customToneSel: String = "default",
    val customToneUri: String = "",
    val customToneName: String = "",
    val customSlots: List<ReminderSlot> = emptyList(),
    val customDayOffset: String = "global", // global | day_before | same_day
    val customCustomized: Boolean = false,
    val suhoorEnabled: Boolean = true,
    val suhoorOffsetMin: Int = -1, // -1 => inherit global
    val nightPrayerEnabled: Boolean = true,
    val nightPrayerTime: String = "", // "" => inherit global
    val fastingRemEnabled: Boolean = true,
    val fastingRemTime: String = "" // "" => inherit global
)

data class HijriParts(val day: Int, val month: Int, val year: Int, val monthName: String, val label: String)

object NativeHolidays {
    @Volatile
    private var appContext: Context? = null

    fun init(ctx: Context) {
        if (appContext == null) {
            appContext = ctx.applicationContext
        }
    }

    private val HIJRI_MONTHS = arrayOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani",
        "Jumada al-Ula", "Jumada al-Thani", "Rajab", "Sha'ban",
        "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah"
    )
    private val HIJRI_MONTHS_AR = arrayOf(
        "محرم", "صفر", "ربيع الأول", "ربيع الآخر",
        "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان",
        "رمضان", "شوال", "ذو القعدة", "ذو الحجة"
    )
    private val ISLAMIC_MAJORITY = setOf(
        "EG", "SA", "AE", "KW", "QA", "BH", "OM", "JO", "LB",
        "MA", "DZ", "TN", "IQ", "PS", "SD", "LY", "TR", "PK", "ID", "MY", "BD"
    )
    private val COUNTRY_NAMES = mapOf(
        "EG" to "Egypt",
        "SA" to "Saudi Arabia",
        "AE" to "United Arab Emirates",
        "TR" to "Turkey",
        "GB" to "United Kingdom",
        "US" to "United States",
        "FR" to "France",
        "JP" to "Japan"
    )

    fun countryCode(place: String, tzId: String): String {
        val fromTz = when (tzId) {
            "Africa/Cairo" -> "EG"
            "Asia/Riyadh" -> "SA"
            "Asia/Dubai" -> "AE"
            "Europe/Istanbul" -> "TR"
            "Europe/London" -> "GB"
            "America/New_York", "America/Chicago", "America/Los_Angeles" -> "US"
            "Europe/Paris" -> "FR"
            "Asia/Tokyo" -> "JP"
            else -> ""
        }
        if (fromTz.isNotEmpty()) return fromTz
        val lp = place.lowercase(Locale.US)
        return when {
            lp.contains("egypt") || lp.contains("cairo") || lp.contains("alexandria") -> "EG"
            lp.contains("saudi") || lp.contains("mecca") || lp.contains("medina") || lp.contains("riyadh") -> "SA"
            lp.contains("dubai") || lp.contains("uae") || lp.contains("abu dhabi") -> "AE"
            lp.contains("london") || lp.contains("united kingdom") -> "GB"
            lp.contains("new york") || lp.contains("united states") -> "US"
            lp.contains("paris") || lp.contains("france") -> "FR"
            lp.contains("tokyo") || lp.contains("japan") -> "JP"
            lp.contains("turkey") || lp.contains("istanbul") -> "TR"
            else -> "EG"
        }
    }

    fun countryLabel(cc: String, ar: Boolean = false): String =
        AppLocale.trCountryName(cc, COUNTRY_NAMES[cc] ?: cc, ar)

    private val HIJRI_MONTHS_ID = arrayOf(
        "Muharam", "Safar", "Rabiulawal", "Rabiulakhir",
        "Jumadilawal", "Jumadilakhir", "Rajab", "Syaban",
        "Ramadan", "Syawal", "Zulkaidah", "Zulhijah"
    )
    private val HIJRI_MONTHS_MS = arrayOf(
        "Muharam", "Safar", "Rabiulawal", "Rabiulakhir",
        "Jamadilawal", "Jamadilakhir", "Rejab", "Syaaban",
        "Ramadan", "Syawal", "Zulkaedah", "Zulhijah"
    )
    private val HIJRI_MONTHS_TR = arrayOf(
        "Muharrem", "Safer", "Rebiülevvel", "Rebiülahir",
        "Cemaziyelevvel", "Cemaziyelahir", "Recep", "Şaban",
        "Ramazan", "Şevval", "Zilkade", "Zilhicce"
    )
    private val HIJRI_MONTHS_UR = arrayOf(
        "محرم", "صفر", "ربیع الاول", "ربیع الثانی",
        "جمادی الاول", "جمادی الثانی", "رجب", "شعبان",
        "رمضان", "شوال", "ذوالقعدہ", "ذوالحجہ"
    )
    private val HIJRI_MONTHS_FR = arrayOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani",
        "Jumada al-Ula", "Jumada al-Thani", "Rajab", "Chaabane",
        "Ramadan", "Chawwal", "Dhou al-Qi'dah", "Dhou al-Hijjah"
    )
    private val HIJRI_MONTHS_RU = arrayOf(
        "Мухаррам", "Сафар", "Раби аль-авваль", "Раби ас-сани",
        "Джумада аль-уля", "Джумада ас-сани", "Раджаб", "Шаабан",
        "Рамадан", "Шавваль", "Зуль-када", "Зуль-хиджа"
    )

    fun hijriSuffix(ar: Boolean = false): String = when (if (ar) "ar" else AppLocale.activeLang) {
        "ar" -> " هـ"
        "ur" -> " ھ"
        "id", "ms", "tr", "fr" -> " H"
        "ru" -> " г.х."
        else -> " AH"
    }

    fun hijriMonthName(hm: Int, ar: Boolean = false): String {
        val idx = (hm - 1).coerceIn(0, 11)
        return when (if (ar) "ar" else AppLocale.activeLang) {
            "ar" -> HIJRI_MONTHS_AR[idx]
            "id" -> HIJRI_MONTHS_ID[idx]
            "ms" -> HIJRI_MONTHS_MS[idx]
            "tr" -> HIJRI_MONTHS_TR[idx]
            "ur" -> HIJRI_MONTHS_UR[idx]
            "fr" -> HIJRI_MONTHS_FR[idx]
            "ru" -> HIJRI_MONTHS_RU[idx]
            else -> HIJRI_MONTHS[idx]
        }
    }

    private fun calcTabularHijri(y: Int, m: Int, d: Int): Triple<Int, Int, Int> {
        var yy = y
        var mm = m
        if (mm < 3) { yy -= 1; mm += 12 }
        val a = yy / 100
        val b = 2 - a + a / 4
        val jd = (365.25 * (yy + 4716)).toInt() + (30.6001 * (mm + 1)).toInt() + d + b - 1524
        var l = jd - 1948440 + 10632
        val n = (l - 1) / 10631
        l = l - 10631 * n + 354
        val j = ((10985 - l) / 5316) * ((50 * l) / 17719) + (l / 5670) * ((43 * l) / 15238)
        l = l - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29
        val hm = (24 * l) / 709
        val hd = l - (709 * hm) / 24
        val hy = 30 * n + j - 30
        return Triple(hy, hm.coerceIn(1, 12), hd.coerceIn(1, 30))
    }

    private fun rawIcuOrTabularHijri(y: Int, m: Int, d: Int): Triple<Int, Int, Int> {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(y, m - 1, d, 12, 0, 0)
        }
        val cal = IslamicCalendar(IcuTimeZone.getTimeZone("UTC")).apply {
            calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
            timeInMillis = utc.timeInMillis
        }
        val hy = cal.get(IcuCalendar.YEAR)
        val hm = (cal.get(IcuCalendar.MONTH) + 1).coerceIn(1, 12)
        val hd = cal.get(IcuCalendar.DAY_OF_MONTH).coerceIn(1, 30)
        return if (hy in 1350..1650) Triple(hy, hm, hd) else calcTabularHijri(y, m, d)
    }

    private fun parseYmdEpochDays(dk: String): Long? {
        val p = dk.split("-")
        if (p.size != 3) return null
        val y = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        val d = p[2].toIntOrNull() ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(y, m - 1, d, 12, 0, 0)
        }
        return cal.timeInMillis / 86_400_000L
    }

    fun hijriPartsForYmd(y: Int, m: Int, d: Int, ar: Boolean = false, cc: String = "EG"): HijriParts {
        var dayShift = 0
        val ctx = appContext
        val normCc = cc.uppercase(Locale.US).ifEmpty { "EG" }
        val dk = String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
        if (ctx != null) {
            val adjPrefs = ctx.getSharedPreferences("alex_hijri_adjustments", Context.MODE_PRIVATE)
            dayShift = adjPrefs.getInt("day_offset_" + normCc, 0).coerceIn(-2, 2)
            val startDk = adjPrefs.getString("start_dk_" + normCc, "") ?: ""
            val startHy = adjPrefs.getInt("start_hy_" + normCc, 0)
            val startHm = adjPrefs.getInt("start_hm_" + normCc, 0)
            if (startDk.length == 10 && startHy in 1350..1650 && startHm in 1..12) {
                val targetDays = parseYmdEpochDays(dk)
                val startDays = parseYmdEpochDays(startDk)
                if (targetDays != null && startDays != null) {
                    val delta = (targetDays - startDays).toInt()
                    if (delta in 0..29) {
                        val hd = delta + 1
                        val mName = hijriMonthName(startHm, ar)
                        val label = hd.toString() + " " + mName + " " + startHy + hijriSuffix(ar)
                        return HijriParts(hd, startHm, startHy, mName, label)
                    }
                }
            }
        }
        val adjCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(y, m - 1, d, 12, 0, 0)
            if (dayShift != 0) add(Calendar.DAY_OF_MONTH, dayShift)
        }
        val (hy, hm, hd) = rawIcuOrTabularHijri(
            adjCal.get(Calendar.YEAR),
            adjCal.get(Calendar.MONTH) + 1,
            adjCal.get(Calendar.DAY_OF_MONTH)
        )
        val mName = hijriMonthName(hm, ar)
        val label = hd.toString() + " " + mName + " " + hy + hijriSuffix(ar)
        return HijriParts(hd, hm, hy, mName, label)
    }

    fun formatHijriForEpochMs(utcMs: Long, tzId: String, ar: Boolean = false, cc: String = "EG"): String {
        val localFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId.ifEmpty { "Africa/Cairo" })
        }
        val parts = localFmt.format(Date(utcMs)).split("-")
        if (parts.size != 3) return ""
        return hijriPartsForYmd(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(), ar, cc).label
    }

    private fun orthodoxEasterDateKey(yr: Int): String {
        val a = yr % 4
        val b = yr % 7
        val c = yr % 19
        val d = (19 * c + 15) % 30
        val e = (2 * a + 4 * b - d + 34) % 7
        val m = (d + e + 114) / 31
        val day = ((d + e + 114) % 31) + 1
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(yr, m - 1, day, 12, 0, 0)
            add(Calendar.DAY_OF_MONTH, 13)
        }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(cal.time)
    }

    private fun westernEasterDateKey(yr: Int): String {
        val a = yr % 19
        val b = yr / 100
        val c = yr % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return String.format(Locale.US, "%04d-%02d-%02d", yr, month, day)
    }

    private fun nthWeekdayOfMonth(yr: Int, month: Int, dowSun0: Int, nth: Int): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(yr, month - 1, 1, 12, 0, 0)
        }
        val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1
        val offset = (dowSun0 - firstDow + 7) % 7
        val day = 1 + offset + (nth - 1) * 7
        return String.format(Locale.US, "%04d-%02d-%02d", yr, month, day)
    }

    private fun lastWeekdayOfMonth(yr: Int, month: Int, dowSun0: Int): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(yr, month - 1, 1, 12, 0, 0)
        }
        val lastDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        cal.set(Calendar.DAY_OF_MONTH, lastDay)
        val lastDow = cal.get(Calendar.DAY_OF_WEEK) - 1
        val back = (lastDow - dowSun0 + 7) % 7
        return String.format(Locale.US, "%04d-%02d-%02d", yr, month, lastDay - back)
    }

    private fun shiftDateKey(dk: String, deltaDays: Int): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val dt = fmt.parse(dk) ?: return dk
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            time = dt
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        return fmt.format(cal.time)
    }

    fun holidaysForYear(cc: String, yr: Int): List<HolidayItem> {
        val normCc = cc.uppercase(Locale.US)
        val out = ArrayList<HolidayItem>()
        fun ymd(m: Int, d: Int): String = String.format(Locale.US, "%04d-%02d-%02d", yr, m, d)

        when (normCc) {
            "EG" -> {
                val ce = orthodoxEasterDateKey(yr)
                out.add(HolidayItem(ymd(1, 7), "Coptic Christmas Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(1, 25), "January 25 Revolution & Police Day", "Official Vacation", true))
                out.add(HolidayItem(ce, "Coptic Easter Sunday", "Festival", false))
                out.add(HolidayItem(shiftDateKey(ce, 1), "Sham El-Nessim (Spring Festival)", "Official Vacation", true))
                out.add(HolidayItem(ymd(4, 25), "Sinai Liberation Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 1), "Labour Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(6, 30), "June 30 Revolution Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(7, 23), "July 23 Revolution Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(10, 6), "Armed Forces Day", "Official Vacation", true))
            }
            "SA" -> {
                out.add(HolidayItem(ymd(2, 22), "Saudi Founding Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(3, 11), "Saudi Flag Day", "Festival", false))
                out.add(HolidayItem(ymd(9, 23), "Saudi National Day", "Official Vacation", true))
            }
            "AE" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(11, 30), "Commemoration Day", "National Observance", false))
                out.add(HolidayItem(ymd(12, 2), "UAE National Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(12, 3), "UAE National Day Holiday", "Official Vacation", true))
            }
            "TR" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(4, 23), "National Sovereignty & Children's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 1), "Labour & Solidarity Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 19), "Youth & Sports Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(7, 15), "Democracy & National Unity Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(8, 30), "Victory Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(10, 29), "Republic Day", "Official Vacation", true))
            }
            "GB" -> {
                val easter = westernEasterDateKey(yr)
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Bank Holiday", true))
                out.add(HolidayItem(shiftDateKey(easter, -2), "Good Friday", "Bank Holiday", true))
                out.add(HolidayItem(shiftDateKey(easter, 1), "Easter Monday", "Bank Holiday", true))
                out.add(HolidayItem(nthWeekdayOfMonth(yr, 5, 1, 1), "Early May Bank Holiday", "Bank Holiday", true))
                out.add(HolidayItem(lastWeekdayOfMonth(yr, 5, 1), "Spring Bank Holiday", "Bank Holiday", true))
                out.add(HolidayItem(lastWeekdayOfMonth(yr, 8, 1), "Summer Bank Holiday", "Bank Holiday", true))
                out.add(HolidayItem(ymd(12, 25), "Christmas Day", "Bank Holiday", true))
                out.add(HolidayItem(ymd(12, 26), "Boxing Day", "Bank Holiday", true))
            }
            "US" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Federal Holiday", true))
                out.add(HolidayItem(nthWeekdayOfMonth(yr, 1, 1, 3), "Martin Luther King Jr. Day", "Federal Holiday", true))
                out.add(HolidayItem(nthWeekdayOfMonth(yr, 2, 1, 3), "Presidents' Day", "Federal Holiday", true))
                out.add(HolidayItem(lastWeekdayOfMonth(yr, 5, 1), "Memorial Day", "Federal Holiday", true))
                out.add(HolidayItem(ymd(6, 19), "Juneteenth National Independence Day", "Federal Holiday", true))
                out.add(HolidayItem(ymd(7, 4), "Independence Day", "Federal Holiday", true))
                out.add(HolidayItem(nthWeekdayOfMonth(yr, 9, 1, 1), "Labor Day", "Federal Holiday", true))
                out.add(HolidayItem(ymd(11, 11), "Veterans Day", "Federal Holiday", true))
                out.add(HolidayItem(nthWeekdayOfMonth(yr, 11, 4, 4), "Thanksgiving Day", "Federal Holiday", true))
                out.add(HolidayItem(ymd(12, 25), "Christmas Day", "Federal Holiday", true))
            }
            "FR" -> {
                val easter = westernEasterDateKey(yr)
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Holiday", true))
                out.add(HolidayItem(shiftDateKey(easter, 1), "Easter Monday", "Official Holiday", true))
                out.add(HolidayItem(ymd(5, 1), "Labour Day", "Official Holiday", true))
                out.add(HolidayItem(ymd(5, 8), "Victory in Europe Day", "Official Holiday", true))
                out.add(HolidayItem(shiftDateKey(easter, 39), "Ascension Day", "Official Holiday", true))
                out.add(HolidayItem(ymd(7, 14), "Bastille Day", "Official Holiday", true))
                out.add(HolidayItem(ymd(8, 15), "Assumption Day", "Official Holiday", true))
                out.add(HolidayItem(ymd(11, 1), "All Saints' Day", "Official Holiday", true))
                out.add(HolidayItem(ymd(11, 11), "Armistice Day", "Official Holiday", true))
                out.add(HolidayItem(ymd(12, 25), "Christmas Day", "Official Holiday", true))
            }
            "JP" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "National Holiday", true))
                out.add(HolidayItem(nthWeekdayOfMonth(yr, 1, 1, 2), "Coming of Age Day", "National Holiday", true))
                out.add(HolidayItem(ymd(2, 11), "National Foundation Day", "National Holiday", true))
                out.add(HolidayItem(ymd(2, 23), "Emperor's Birthday", "National Holiday", true))
                out.add(HolidayItem(ymd(4, 29), "Showa Day", "National Holiday", true))
                out.add(HolidayItem(ymd(5, 3), "Constitution Memorial Day", "National Holiday", true))
                out.add(HolidayItem(ymd(5, 4), "Greenery Day", "National Holiday", true))
                out.add(HolidayItem(ymd(5, 5), "Children's Day", "National Holiday", true))
                out.add(HolidayItem(ymd(8, 11), "Mountain Day", "National Holiday", true))
                out.add(HolidayItem(ymd(11, 3), "Culture Day", "National Holiday", true))
                out.add(HolidayItem(ymd(11, 23), "Labour Thanksgiving Day", "National Holiday", true))
            }
            else -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 1), "International Workers' Day", "Official Vacation", true))
            }
        }

        val islVac = ISLAMIC_MAJORITY.contains(normCc)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(yr, Calendar.JANUARY, 1, 12, 0, 0)
        }
        val daysInYear = if ((yr % 4 == 0 && yr % 100 != 0) || yr % 400 == 0) 366 else 365
        for (i in 0 until daysInYear) {
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val dk = String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
            val h = hijriPartsForYmd(y, m, d, false, normCc)
            if (h.day == 29) {
                val nextMonthEn = HIJRI_MONTHS[h.month % 12]
                out.add(HolidayItem(dk, "Moon Sighting Observation ($nextMonthEn Crescent)", "Islamic Observance", false))
            }
            when {
                h.month == 1 && h.day == 1 -> out.add(HolidayItem(dk, "Islamic New Year (1 Muharram)", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 1 && h.day == 10 -> out.add(HolidayItem(dk, "Day of Ashura (10 Muharram)", "Islamic Festival", false))
                h.month == 3 && h.day == 12 -> out.add(HolidayItem(dk, "Mawlid al-Nabi", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 7 && h.day == 27 -> out.add(HolidayItem(dk, "Al-Isra' wal-Mi'raj", "Islamic Festival", false))
                h.month == 8 && h.day == 15 -> out.add(HolidayItem(dk, "Mid-Sha'ban (Laylat al-Bara'ah)", "Islamic Festival", false))
                h.month == 9 && h.day == 1 -> out.add(HolidayItem(dk, "Start of Ramadan", "Ramadan Festival", false))
                h.month == 9 && h.day == 27 -> out.add(HolidayItem(dk, "Laylat al-Qadr (27 Ramadan)", "Islamic Festival", false))
                h.month == 10 && h.day in 1..3 -> out.add(HolidayItem(dk, "Eid Al-Fitr (Day " + h.day + ")", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 12 && h.day == 9 -> out.add(HolidayItem(dk, "Day of Arafah (9 Dhu al-Hijjah)", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 12 && h.day in 10..13 -> out.add(HolidayItem(dk, "Eid Al-Adha (Day " + (h.day - 9) + ")", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
            }
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        return out.sortedBy { it.dateKey }
    }

    fun getCachedPublicHolidays(ctx: Context, cc: String, yr: Int): List<HolidayItem> {
        val normCc = cc.uppercase(Locale.US)
        val raw = ctx.getSharedPreferences("alex_holiday_cache", Context.MODE_PRIVATE)
            .getString("holidays_" + normCc + "_" + yr, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<HolidayItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val dk = o.optString("date", "")
            val locName = o.optString("localName", "")
            val name = o.optString("name", locName)
            if (dk.length == 10 && name.isNotEmpty()) {
                out.add(HolidayItem(dk, name, "Official Vacation", true, localName = locName))
            }
        }
        return out
    }

    fun holidaysWithCache(ctx: Context, cc: String, yr: Int): List<HolidayItem> {
        init(ctx)
        val base = holidaysForYear(cc, yr)
        val cached = getCachedPublicHolidays(ctx, cc, yr)
        if (cached.isEmpty()) return base
        val merged = LinkedHashMap<String, HolidayItem>()
        for (item in base) {
            merged[item.dateKey + "|" + item.name.lowercase(Locale.US)] = item
        }
        for (item in cached) {
            val k = item.dateKey + "|" + item.name.lowercase(Locale.US)
            if (!merged.containsKey(k)) {
                merged[k] = item
            }
        }
        return merged.values.sortedBy { it.dateKey }
    }

    fun fetchPublicHolidaysIfOnline(cc: String, yr: Int): List<HolidayItem>? = runCatching {
        val normCc = cc.uppercase(Locale.US)
        val conn = (URL("https://date.nager.at/api/v3/PublicHolidays/" + yr + "/" + normCc).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4500
            readTimeout = 4500
            setRequestProperty("User-Agent", "PrayerTimes/2.0 (Android)")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            return null
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val arr = JSONArray(text)
        appContext?.getSharedPreferences("alex_holiday_cache", Context.MODE_PRIVATE)
            ?.edit()?.putString("holidays_" + normCc + "_" + yr, text)?.apply()
        val out = ArrayList<HolidayItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val dk = o.optString("date", "")
            val locName = o.optString("localName", "")
            val name = o.optString("name", locName)
            if (dk.isNotEmpty() && name.isNotEmpty()) {
                out.add(HolidayItem(dk, name, "Official Vacation", true, localName = locName))
            }
        }
        out
    }.getOrNull()

    fun syncCalendarAndMoonNow(ctx: Context, cc: String, todayDk: String, force: Boolean = false): Boolean {
        init(ctx)
        val normCc = cc.uppercase(Locale.US).ifEmpty { "EG" }
        val syncPrefs = ctx.getSharedPreferences("alex_cal_sync", Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val lastWeekly = syncPrefs.getLong("last_weekly_" + normCc, 0L)
        val lastDay29 = syncPrefs.getString("last_day29_" + normCc, "") ?: ""

        val p = todayDk.split("-")
        val yr = p.getOrNull(0)?.toIntOrNull() ?: 2026
        val mo = p.getOrNull(1)?.toIntOrNull() ?: 1
        val dy = p.getOrNull(2)?.toIntOrNull() ?: 1
        val hNow = hijriPartsForYmd(yr, mo, dy, false, normCc)

        val weeklyDue = (nowMs - lastWeekly) >= 7L * 86_400_000L
        val day29Due = hNow.day == 29 && lastDay29 != todayDk
        if (!force && !weeklyDue && !day29Due) return false

        var updated = false
        // 1. Keyless Moon Sighting / Hijri sync via Aladhan public gToHCalendar
        runCatching {
            val conn = (URL("https://api.aladhan.com/v1/gToHCalendar/$mo/$yr?calendarMethod=UAQ").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "PrayerTimes/2.0 (Android)")
            }
            if (conn.responseCode in 200..299) {
                val txt = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val arr = JSONObject(txt).optJSONArray("data")
                if (arr != null) {
                    val adjEdit = ctx.getSharedPreferences("alex_hijri_adjustments", Context.MODE_PRIVATE).edit()
                    val wantGreg = String.format(Locale.US, "%02d-%02d-%04d", dy, mo, yr)
                    for (i in 0 until arr.length()) {
                        val row = arr.optJSONObject(i) ?: continue
                        val gregDate = row.optJSONObject("gregorian")?.optString("date", "") ?: ""
                        val hObj = row.optJSONObject("hijri") ?: continue
                        val hDay = hObj.optString("day", "").toIntOrNull() ?: continue
                        val hMonth = hObj.optJSONObject("month")?.optInt("number", 0) ?: 0
                        val hYear = hObj.optString("year", "").toIntOrNull() ?: 0
                        if (hDay == 1 && hMonth in 1..12 && hYear in 1350..1650 && gregDate.length == 10) {
                            val gp = gregDate.split("-")
                            if (gp.size == 3) {
                                val startDk = gp[2] + "-" + gp[1] + "-" + gp[0]
                                adjEdit.putString("start_dk_" + normCc, startDk)
                                adjEdit.putInt("start_hm_" + normCc, hMonth)
                                adjEdit.putInt("start_hy_" + normCc, hYear)
                            }
                        }
                        if (gregDate == wantGreg && hYear in 1350..1650) {
                            val base = rawIcuOrTabularHijri(yr, mo, dy)
                            val diff = (hDay - base.third).coerceIn(-2, 2)
                            adjEdit.putInt("day_offset_" + normCc, diff)
                            updated = true
                        }
                    }
                    adjEdit.apply()
                }
            } else {
                conn.disconnect()
            }
        }

        // 2. Keyless public holidays sync for current & upcoming quarter
        if (fetchPublicHolidaysIfOnline(normCc, yr) != null) updated = true
        if (mo >= 10 && fetchPublicHolidaysIfOnline(normCc, yr + 1) != null) updated = true

        syncPrefs.edit().apply {
            putLong("last_weekly_" + normCc, nowMs)
            if (hNow.day == 29) putString("last_day29_" + normCc, todayDk)
            apply()
        }
        return updated
    }
}

class HolidayCalendarController(
    private val context: Context,
    private val onClose: () -> Unit
) {
    private val monthNames = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    private val monthNamesAr = arrayOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    )
    private val monthNamesMap = mapOf(
        "id" to arrayOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober", "November", "Desember"),
        "ms" to arrayOf("Januari", "Februari", "Mac", "April", "Mei", "Jun", "Julai", "Ogos", "September", "Oktober", "November", "Disember"),
        "tr" to arrayOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"),
        "ur" to arrayOf("جنوری", "فروری", "مارچ", "اپریل", "مئی", "جون", "جولائی", "اگست", "ستمبر", "اکتوبر", "نومبر", "دسمبر"),
        "fr" to arrayOf("Janvier", "Février", "Mars", "Avril", "Mai", "Juin", "Juillet", "Août", "Septembre", "Octobre", "Novembre", "Décembre"),
        "ru" to arrayOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
    )
    private val monthShort = arrayOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
        "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
    )
    private val monthShortAr = arrayOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    )
    private val monthShortMap = mapOf(
        "id" to arrayOf("JAN", "FEB", "MAR", "APR", "MEI", "JUN", "JUL", "AGU", "SEP", "OKT", "NOV", "DES"),
        "ms" to arrayOf("JAN", "FEB", "MAC", "APR", "MEI", "JUN", "JUL", "OGO", "SEP", "OKT", "NOV", "DIS"),
        "tr" to arrayOf("OCA", "ŞUB", "MAR", "NİS", "MAY", "HAZ", "TEM", "AĞU", "EYL", "EKİ", "KAS", "ARA"),
        "ur" to arrayOf("جنو", "فرو", "مار", "اپر", "مئی", "جون", "جول", "اگس", "ستم", "اکتو", "نوم", "دسم"),
        "fr" to arrayOf("JAN", "FÉV", "MAR", "AVR", "MAI", "JUIN", "JUIL", "AOÛ", "SEP", "OCT", "NOV", "DÉC"),
        "ru" to arrayOf("ЯНВ", "ФЕВ", "МАР", "АПР", "МАЙ", "ИЮН", "ИЮЛ", "АВГ", "СЕН", "ОКТ", "НОЯ", "ДЕК")
    )
    private val dayNames = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
    private val dayNamesAr = arrayOf("أحد", "إثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت")
    private val dayNamesMap = mapOf(
        "id" to arrayOf("MIN", "SEN", "SEL", "RAB", "KAM", "JUM", "SAB"),
        "ms" to arrayOf("AHAD", "ISN", "SEL", "RAB", "KHA", "JUM", "SAB"),
        "tr" to arrayOf("PAZ", "PZT", "SAL", "ÇAR", "PER", "CUM", "CMT"),
        "ur" to arrayOf("اتوار", "پیر", "منگل", "بدھ", "جمعرات", "جمعہ", "ہفتہ"),
        "fr" to arrayOf("DIM", "LUN", "MAR", "MER", "JEU", "VEN", "SAM"),
        "ru" to arrayOf("ВС", "ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ")
    )

    private fun gregMonthName(idx: Int, ar: Boolean): String {
        val lang = if (ar) "ar" else AppLocale.activeLang
        if (lang == "ar") return monthNamesAr[idx]
        return monthNamesMap[lang]?.get(idx) ?: monthNames[idx]
    }

    private fun gregMonthShort(idx: Int, ar: Boolean): String {
        val lang = if (ar) "ar" else AppLocale.activeLang
        if (lang == "ar") return monthShortAr[idx]
        return monthShortMap[lang]?.get(idx) ?: monthShort[idx]
    }

    private fun weekdayShort(idx: Int, ar: Boolean): String {
        val lang = if (ar) "ar" else AppLocale.activeLang
        if (lang == "ar") return dayNamesAr[idx]
        return dayNamesMap[lang]?.get(idx) ?: dayNames[idx]
    }

    private var viewYear = 2026
    private var viewMonth = 11 // 0-based
    private var selectedDateKey = ""
    private var categoryFilter = "all" // all | vacations | festivals | fasting
    private var listScope = "month" // month | year
    private var calZoom = 1.0f
    private val apiHolidaysCache = HashMap<String, List<HolidayItem>>()

    private fun readPinnedReminders(): MutableList<PinnedReminder> {
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = prefs.getString("pinned_reminders_json", null) ?: return ArrayList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return ArrayList()
        val list = ArrayList<PinnedReminder>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            val dk = o.optString("dateKey", "")
            val cat = o.optString("category", "custom")
            val title = o.optString("title", "").trim()
            val customTimes = ArrayList<String>()
            o.optJSONArray("customTimes")?.let { ctArr ->
                for (k in 0 until ctArr.length()) {
                    val t = ctArr.optString(k, "").trim()
                    if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && !customTimes.contains(t)) {
                        customTimes.add(t)
                    }
                }
            }
            val customSlots = ArrayList<ReminderSlot>()
            o.optJSONArray("customSlots")?.let { csArr ->
                for (k in 0 until csArr.length()) {
                    val so = csArr.optJSONObject(k) ?: continue
                    val t = so.optString("time", "").trim()
                    if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && customSlots.none { it.time == t }) {
                        customSlots.add(ReminderSlot(t, enforceMaxWords(so.optString("note", ""), 5)))
                    }
                }
            }
            if (customSlots.isEmpty() && customTimes.isNotEmpty()) {
                for (t in customTimes) customSlots.add(ReminderSlot(t, ""))
            }
            val finalTimes = if (customSlots.isNotEmpty()) customSlots.map { it.time } else customTimes
            val customToneSel = o.optString("customToneSel", "default").ifEmpty { "default" }
            val customToneUri = o.optString("customToneUri", "")
            val customToneName = o.optString("customToneName", "")
            val customDayOffset = o.optString("customDayOffset", "global").let {
                if (it == "day_before" || it == "same_day") it else "global"
            }
            val customCustomized = o.optBoolean("customCustomized", false)
            val suhoorEnabled = o.optBoolean("suhoorEnabled", true)
            val suhoorOffsetMin = o.optInt("suhoorOffsetMin", -1)
            val nightPrayerEnabled = o.optBoolean("nightPrayerEnabled", true)
            val nightPrayerTime = o.optString("nightPrayerTime", "").trim()
            val fastingRemEnabled = o.optBoolean("fastingRemEnabled", true)
            val fastingRemTime = o.optString("fastingRemTime", "").trim()
            if (id.isNotEmpty() && dk.length == 10 && title.isNotEmpty()) {
                list.add(
                    PinnedReminder(
                        id = id,
                        dateKey = dk,
                        category = cat,
                        title = title,
                        customTimes = finalTimes.take(3),
                        customToneSel = customToneSel,
                        customToneUri = customToneUri,
                        customToneName = customToneName,
                        customSlots = customSlots.take(3),
                        customDayOffset = customDayOffset,
                        customCustomized = customCustomized,
                        suhoorEnabled = suhoorEnabled,
                        suhoorOffsetMin = suhoorOffsetMin,
                        nightPrayerEnabled = nightPrayerEnabled,
                        nightPrayerTime = nightPrayerTime,
                        fastingRemEnabled = fastingRemEnabled,
                        fastingRemTime = fastingRemTime
                    )
                )
            }
        }
        return list
    }

    private fun savePinnedReminders(list: List<PinnedReminder>) {
        val arr = JSONArray()
        for (r in list) {
            val slotsToSave = (if (r.customSlots.isNotEmpty()) r.customSlots else r.customTimes.map { ReminderSlot(it, "") }).take(3)
            val ctArr = JSONArray()
            val csArr = JSONArray()
            for (s in slotsToSave) {
                ctArr.put(s.time)
                csArr.put(JSONObject().put("time", s.time).put("note", enforceMaxWords(s.note, 5)))
            }
            val obj = JSONObject()
                .put("id", r.id)
                .put("dateKey", r.dateKey)
                .put("category", r.category)
                .put("title", r.title)
            if (ctArr.length() > 0) obj.put("customTimes", ctArr)
            if (r.customCustomized || csArr.length() > 0) obj.put("customSlots", csArr)
            if (r.customCustomized) obj.put("customCustomized", true)
            if (r.customDayOffset != "global") obj.put("customDayOffset", r.customDayOffset)
            if (r.customToneSel != "default") obj.put("customToneSel", r.customToneSel)
            if (r.customToneUri.isNotEmpty()) obj.put("customToneUri", r.customToneUri)
            if (r.customToneName.isNotEmpty()) obj.put("customToneName", r.customToneName)
            if (r.category == "fasting") {
                obj.put("suhoorEnabled", r.suhoorEnabled)
                if (r.suhoorOffsetMin in listOf(60, 90, 120)) obj.put("suhoorOffsetMin", r.suhoorOffsetMin)
                obj.put("nightPrayerEnabled", r.nightPrayerEnabled)
                if (r.nightPrayerTime.isNotEmpty()) obj.put("nightPrayerTime", r.nightPrayerTime)
                obj.put("fastingRemEnabled", r.fastingRemEnabled)
                if (r.fastingRemTime.isNotEmpty()) obj.put("fastingRemTime", r.fastingRemTime)
            }
            arr.put(obj)
        }
        context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .edit().putString("pinned_reminders_json", arr.toString()).commit()
        AlarmScheduler.scheduleNextReminder(context)
    }

    private fun pruneSentKeysForIds(removedIds: Set<String>) {
        if (removedIds.isEmpty()) return
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = prefs.getString("sent_reminder_keys_json", null) ?: return
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val k = arr.optString(i, "")
            val matchesRemoved = removedIds.any { id -> k.startsWith("rem:" + id + ":") || k.startsWith("fast:" + id + ":") }
            if (!matchesRemoved && k.isNotEmpty()) kept.put(k)
        }
        prefs.edit().putString("sent_reminder_keys_json", kept.toString()).commit()
    }

    private fun checkAlarmScheduleFeedback() {
        val ar = AppLocale.isAr(context)
        val scheduled = AlexandriaSchedule.nextReminderTarget(context, SntpSync.exactInternetNowMs(context))
        val msg = if (scheduled != null) {
            AppLocale.tr(ar, "Reminder alarm scheduled", "تمت جدولة منبه التذكير")
        } else {
            AppLocale.tr(ar, "No upcoming reminder alarm slots", "لا توجد مواعيد قادمة لمنبه التذكير")
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    private fun addReminder(
        dateKey: String,
        category: String,
        title: String,
        customSlots: List<ReminderSlot> = emptyList(),
        customDayOffset: String = "global",
        customCustomized: Boolean = false,
        customToneSel: String = "default",
        customToneUri: String = "",
        customToneName: String = ""
    ) {
        val clean = title.trim().take(120)
        if (clean.isEmpty()) return
        val list = readPinnedReminders()
        if (list.any { it.dateKey == dateKey && it.category == category && it.title.equals(clean, ignoreCase = true) }) {
            return
        }
        val newId = System.currentTimeMillis().toString(36) + "-" + (list.size + 1)
        val normSlots = customSlots.take(3)
        list.add(
            PinnedReminder(
                id = newId,
                dateKey = dateKey,
                category = category,
                title = clean,
                customTimes = normSlots.map { it.time },
                customToneSel = customToneSel,
                customToneUri = customToneUri,
                customToneName = customToneName,
                customSlots = normSlots,
                customDayOffset = customDayOffset,
                customCustomized = customCustomized
            )
        )
        savePinnedReminders(list)
        checkAlarmScheduleFeedback()
    }

    private fun removeReminderById(id: String) {
        pruneSentKeysForIds(setOf(id))
        val list = readPinnedReminders().filter { it.id != id }
        savePinnedReminders(list)
    }

    private fun openReminderDialog(
        dateKey: String,
        todayKey: String,
        palette: AppPalette,
        existing: PinnedReminder? = null,
        onSaved: () -> Unit
    ) {
        val ar = AppLocale.isAr(context)
        if (existing == null && dateKey < todayKey) {
            Toast.makeText(context, AppLocale.tr(ar, "Cannot pin past dates", "لا يمكن التثبيت في تواريخ ماضية"), Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val globalDayOffset = prefs.getString("rem_day_offset", "day_before") ?: "day_before"
        val isTodayDate = (dateKey == todayKey)
        val maxVol = prefs.getInt("max_volume", 85).coerceIn(20, 100)
        val globalSlots = AlexandriaSchedule.savedReminderSlots(context)

        var selectedCat = if (existing != null && existing.category in listOf("vacation", "festival", "custom")) existing.category else "custom"
        var customizeExpanded = (existing != null)
        var isCustomized = existing?.customCustomized ?: false
        val activeSlots = ArrayList<ReminderSlot>().apply {
            val init = when {
                existing != null && existing.customCustomized -> existing.customSlots
                existing != null && existing.customSlots.isNotEmpty() -> existing.customSlots
                existing != null && existing.customTimes.isNotEmpty() -> existing.customTimes.map { ReminderSlot(it, "") }
                else -> globalSlots
            }
            addAll(init.take(3))
        }
        var dayOffState = when {
            isTodayDate -> "same_day"
            existing != null && existing.customDayOffset in listOf("day_before", "same_day") -> existing.customDayOffset
            else -> globalDayOffset
        }
        var customToneSel = existing?.customToneSel ?: "default"
        var customToneUri = existing?.customToneUri ?: ""
        var customToneName = existing?.customToneName ?: ""
        var isPreviewPlaying = false

        val scroll = ScrollView(context)
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 8))
        }
        val catTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            background = roundBox(context, palette.insetAlt, 10, palette.border, 1)
        }
        val catBtns = HashMap<String, TextView>()
        val cats = listOf(
            "vacation" to AppLocale.tr(ar, "Vacation", "إجازة"),
            "festival" to AppLocale.tr(ar, "Festival", "عيد"),
            "custom" to AppLocale.tr(ar, "Note", "ملاحظة")
        )
        fun refreshCatTabs() {
            for ((k, tv) in catBtns) {
                val act = (k == selectedCat)
                tv.setTextColor(if (act) palette.tealHeading else palette.mutedText)
                tv.background = if (act) roundBox(context, palette.card, 8) else null
            }
        }
        for ((k, lbl) in cats) {
            val tv = TextView(context).apply {
                text = lbl
                textSize = 14.5f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(context, 6), dp(context, 7), dp(context, 6), dp(context, 7))
                setOnClickListener {
                    selectedCat = k
                    refreshCatTabs()
                }
            }
            catBtns[k] = tv
            catTrack.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        refreshCatTabs()
        wrap.addView(catTrack)

        val noteInput = EditText(context).apply {
            hint = AppLocale.tr(ar, "Written reminder...", "اكتب تذكيراً...")
            if (existing != null) setText(existing.title)
            textSize = 16f
            setTextColor(palette.text)
            setHintTextColor(palette.mutedText)
            setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
        }
        wrap.addView(noteInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 10)
            bottomMargin = dp(context, 8)
        })

        val summaryInfoTv = makeLabel(context, "", 14f, palette.mutedText).apply {
            setLineSpacing(0f, 1.2f)
        }
        wrap.addView(summaryInfoTv)

        fun updateSummaryLabel() {
            val timesDisp = if (activeSlots.isEmpty()) {
                AppLocale.tr(ar, "No active alarms", "لا توجد منبهات نشطة")
            } else {
                activeSlots.joinToString(", ") { sl ->
                    val tStr = AppLocale.format24To12(sl.time, ar)
                    if (sl.note.isNotEmpty()) "$tStr (" + sl.note + ")" else tStr
                }
            }
            summaryInfoTv.text = AppLocale.formatReminderDialogInfo(dayOffState == "same_day", timesDisp, ar)
        }

        // Expandable Customize Alarm section (per-event Custom Time(s) + notes, Day Before/Same Day, Custom Tone)
        val customizeToggleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
        }
        val customizeTitleTv = makeLabel(context, AppLocale.tr(ar, "Customize Alarm", "تخصيص المنبه"), 14.5f, palette.tealText, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val customizeArrowTv = makeLabel(context, if (customizeExpanded) "▾" else "▸", 14.5f, palette.tealText, bold = true)
        customizeToggleRow.addView(customizeTitleTv)
        customizeToggleRow.addView(customizeArrowTv)
        wrap.addView(customizeToggleRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 10)
        })

        val customizePanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (customizeExpanded) View.VISIBLE else View.GONE
            setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
        }
        customizeToggleRow.setOnClickListener {
            customizeExpanded = !customizeExpanded
            customizePanel.visibility = if (customizeExpanded) View.VISIBLE else View.GONE
            customizeArrowTv.text = if (customizeExpanded) "▾" else "▸"
        }

        // Custom Time(s) UI
        val customTimesHdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        customTimesHdr.addView(makeLabel(context, AppLocale.tr(ar, "Custom Time(s)", "أوقات مخصصة"), 14.5f, palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val addCustomTimeBtn = makeLabel(context, AppLocale.tr(ar, "+ Add Time", "+ إضافة وقت"), 13.5f, palette.tealText, bold = true).apply {
            setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
            background = roundBox(context, palette.tealSoft, 8, palette.tealBorder, 1)
        }
        customTimesHdr.addView(addCustomTimeBtn)
        customizePanel.addView(customTimesHdr)

        val customTimesChips = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(context, 6), 0, dp(context, 6))
        }
        customizePanel.addView(customTimesChips)

        fun openSlotDialog(editIdx: Int, initTime24: String, initNote: String, refreshFn: () -> Unit) {
            var chosenTime = initTime24
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 6))
            }
            box.addView(makeLabel(context, AppLocale.tr(ar, "Time", "الوقت"), 14f, palette.mutedText, bold = true).apply {
                setPadding(0, 0, 0, dp(context, 5))
            })
            val timePill = makeLabel(context, "⁦" + AppLocale.format24To12(chosenTime, ar) + "⁩", 15.5f, palette.tealText, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
                background = roundBox(context, palette.tealSoft, 9, palette.tealBorder, 1)
                setOnClickListener {
                    val p = chosenTime.split(":")
                    TimePickerDialog(context, { _, h, m ->
                        chosenTime = String.format(Locale.US, "%02d:%02d", h, m)
                        text = "⁦" + AppLocale.format24To12(chosenTime, ar) + "⁩"
                    }, p.getOrNull(0)?.toIntOrNull() ?: 10, p.getOrNull(1)?.toIntOrNull() ?: 0, false).show()
                }
            }
            box.addView(timePill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 9)
            })
            box.addView(makeLabel(context, AppLocale.tr(ar, "Note (max 5 words)", "ملاحظة (بحد أقصى ٥ كلمات)"), 14f, palette.mutedText, bold = true).apply {
                setPadding(0, 0, 0, dp(context, 5))
            })
            val slotNoteEt = EditText(context).apply {
                setText(initNote)
                hint = AppLocale.tr(ar, "Optional note (max 5 words)", "ملاحظة اختيارية (بحد أقصى ٥ كلمات)")
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(palette.text)
                setHintTextColor(palette.mutedText)
                setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
                background = roundBox(context, palette.cardAlt, 9, palette.border, 1)
                isSingleLine = true
                filters = arrayOf(android.text.InputFilter.LengthFilter(60))
            }
            box.addView(slotNoteEt)
            AlertDialog.Builder(context)
                .setTitle(
                    if (editIdx >= 0) AppLocale.tr(ar, "Edit Time & Note", "تعديل الوقت والملاحظة")
                    else AppLocale.tr(ar, "Add Time & Note", "إضافة وقت وملاحظة")
                )
                .setView(box)
                .setPositiveButton(AppLocale.tr(ar, "Save", "حفظ")) { _, _ ->
                    val cleanNote = enforceMaxWords(slotNoteEt.text.toString(), 5)
                    isCustomized = true
                    if (editIdx >= 0 && editIdx < activeSlots.size) {
                        activeSlots[editIdx] = ReminderSlot(chosenTime, cleanNote)
                    } else {
                        val dupIdx = activeSlots.indexOfFirst { it.time == chosenTime }
                        if (dupIdx >= 0) {
                            activeSlots[dupIdx] = ReminderSlot(chosenTime, cleanNote)
                        } else if (activeSlots.size < 3) {
                            activeSlots.add(ReminderSlot(chosenTime, cleanNote))
                        }
                    }
                    activeSlots.sortBy { it.time }
                    refreshFn()
                }
                .setNegativeButton(AppLocale.tr(ar, "Cancel", "إلغاء"), null)
                .show()
        }

        fun refreshCustomTimesUi() {
            customTimesChips.removeAllViews()
            addCustomTimeBtn.visibility = if (activeSlots.size < 3) View.VISIBLE else View.GONE
            if (activeSlots.isEmpty()) {
                customTimesChips.addView(makeLabel(context, AppLocale.tr(ar, "No active alarms", "لا توجد منبهات نشطة"), 13.5f, palette.mutedText))
                updateSummaryLabel()
                return
            }
            activeSlots.forEachIndexed { idx, slot ->
                val chip = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 9), dp(context, 6), dp(context, 8), dp(context, 6))
                    background = roundBox(context, palette.card, 8, palette.tealBorder, 1)
                    setOnClickListener { openSlotDialog(idx, slot.time, slot.note, ::refreshCustomTimesUi) }
                }
                chip.addView(makeLabel(context, "⁦" + AppLocale.format24To12(slot.time, ar) + "⁩", 13.5f, palette.tealText, bold = true).apply {
                    setPadding(0, 0, dp(context, 8), 0)
                })
                chip.addView(makeLabel(
                    context,
                    if (slot.note.isNotEmpty()) slot.note else AppLocale.tr(ar, "Add note", "إضافة ملاحظة"),
                    13f,
                    if (slot.note.isNotEmpty()) palette.text else palette.mutedText,
                    medium = slot.note.isNotEmpty()
                ).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                chip.addView(makeLabel(context, "  ✕", 13.5f, palette.dangerText, bold = true).apply {
                    setPadding(dp(context, 6), dp(context, 2), dp(context, 4), dp(context, 2))
                    setOnClickListener {
                        isCustomized = true
                        activeSlots.removeAt(idx)
                        refreshCustomTimesUi()
                    }
                })
                customTimesChips.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(context, 5)
                })
            }
            updateSummaryLabel()
        }
        addCustomTimeBtn.setOnClickListener {
            if (activeSlots.size >= 3) return@setOnClickListener
            val defTime = when {
                activeSlots.none { it.time == "10:00" } -> "10:00"
                activeSlots.none { it.time == "22:00" } -> "22:00"
                else -> "14:00"
            }
            openSlotDialog(-1, defTime, "", ::refreshCustomTimesUi)
        }
        refreshCustomTimesUi()

        // Per-event Reminder Day (Day Before / Same Day; Day Before hidden when dateKey == todayKey)
        customizePanel.addView(makeLabel(context, AppLocale.tr(ar, "Reminder Day", "يوم التذكير"), 14.5f, palette.text, bold = true).apply {
            setPadding(0, dp(context, 4), 0, dp(context, 6))
        })
        val daySegRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            background = roundBox(context, palette.insetAlt, 9, palette.border, 1)
        }
        val dayOpts = if (isTodayDate) {
            listOf("same_day" to AppLocale.tr(ar, "Same Day", "في نفس اليوم"))
        } else {
            listOf(
                "day_before" to AppLocale.tr(ar, "Day Before", "قبل الموعد بيوم"),
                "same_day" to AppLocale.tr(ar, "Same Day", "في نفس اليوم")
            )
        }
        fun refreshDaySegUi() {
            daySegRow.removeAllViews()
            dayOpts.forEachIndexed { idx, (k, lbl) ->
                val act = (dayOffState == k)
                daySegRow.addView(makeLabel(context, lbl, 13.5f, if (act) palette.tealHeading else palette.mutedText, bold = act, medium = !act).apply {
                    gravity = Gravity.CENTER
                    background = if (act) roundBox(context, palette.card, 7, palette.border, 1) else null
                    setOnClickListener {
                        dayOffState = k
                        refreshDaySegUi()
                        updateSummaryLabel()
                    }
                }, LinearLayout.LayoutParams(0, dp(context, 32), 1f).apply {
                    if (idx < dayOpts.lastIndex) marginEnd = dp(context, 3)
                })
            }
        }
        refreshDaySegUi()
        customizePanel.addView(daySegRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(context, 6)
        })

        // Custom Tone UI ([ Default | Choose File | (Trash) | Play ])
        customizePanel.addView(makeLabel(context, AppLocale.tr(ar, "Custom Tone", "نغمة مخصصة"), 14.5f, palette.text, bold = true).apply {
            setPadding(0, dp(context, 4), 0, dp(context, 6))
        })
        val toneRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        customizePanel.addView(toneRow)

        fun refreshCustomToneUi() {
            toneRow.removeAllViews()
            val curLabel = when {
                customToneSel == "reminder-custom" && customToneName.isNotEmpty() -> customToneName
                customToneSel == "medina" -> AppLocale.trToneName("medina", ar)
                customToneSel == "bell" -> AppLocale.trToneName("bell", ar)
                customToneSel == "ascending" -> AppLocale.trToneName("ascending", ar)
                else -> AppLocale.tr(ar, "Default (Global)", "افتراضي (عام)")
            }
            val pickerBtn = makeLabel(context, curLabel, 14f, palette.text, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6))
                background = roundBox(context, palette.card, 10, palette.border, 1)
                setOnClickListener {
                    val optKeys = mutableListOf("default", "medina", "bell", "ascending")
                    val optLabels = mutableListOf(
                        AppLocale.tr(ar, "Default (Global)", "افتراضي (عام)"),
                        AppLocale.trToneName("medina", ar),
                        AppLocale.trToneName("bell", ar),
                        AppLocale.trToneName("ascending", ar)
                    )
                    if (customToneName.isNotEmpty()) {
                        optKeys.add(1, "reminder-custom")
                        optLabels.add(1, AppLocale.tr(ar, "File: ", "ملف: ") + customToneName)
                    }
                    AlertDialog.Builder(context)
                        .setTitle(AppLocale.tr(ar, "Custom Tone", "نغمة مخصصة"))
                        .setItems(optLabels.toTypedArray()) { _, which ->
                            customToneSel = optKeys[which]
                            refreshCustomToneUi()
                        }
                        .show()
                }
            }
            toneRow.addView(pickerBtn, LinearLayout.LayoutParams(0, dp(context, 38), 1f).apply {
                marginEnd = dp(context, 6)
            })

            val chooseBtn = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), 0, dp(context, 10), 0)
                background = roundBox(context, palette.card, 10, palette.border, 1)
                setOnClickListener {
                    (context as? MainActivity)?.openRingtonePickerWithCallback { uriStr, fileName ->
                        customToneSel = "reminder-custom"
                        customToneUri = uriStr
                        customToneName = fileName
                        refreshCustomToneUi()
                    }
                }
                addView(VectorIconView(context, "upload", palette.tealText, 2f), LinearLayout.LayoutParams(dp(context, 14), dp(context, 14)).apply { marginEnd = dp(context, 5) })
                addView(makeLabel(context, AppLocale.tr(ar, "Choose File", "اختيار ملف"), 14f, palette.text, bold = true))
            }
            toneRow.addView(chooseBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 38)).apply {
                marginEnd = dp(context, 6)
            })

            if (customToneName.isNotEmpty()) {
                val delBtn = LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(context, palette.card, 10, palette.dangerBorder, 1)
                    setOnClickListener {
                        customToneUri = ""
                        customToneName = ""
                        if (customToneSel == "reminder-custom") customToneSel = "default"
                        refreshCustomToneUi()
                    }
                    addView(VectorIconView(context, "trash", palette.dangerText, 1.9f), LinearLayout.LayoutParams(dp(context, 14), dp(context, 14)))
                }
                toneRow.addView(delBtn, LinearLayout.LayoutParams(dp(context, 36), dp(context, 38)).apply {
                    marginEnd = dp(context, 6)
                })
            }

            val playBtn = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                background = roundBox(context, palette.card, 10, palette.border, 1)
                setOnClickListener {
                    if (isPreviewPlaying) {
                        TonePreviewPlayer.stop()
                        isPreviewPlaying = false
                        refreshCustomToneUi()
                    } else {
                        isPreviewPlaying = true
                        refreshCustomToneUi()
                        TonePreviewPlayer.playCustomUriOrPreset(context, customToneSel, customToneUri.ifEmpty { null }, maxVol) {
                            toneRow.post {
                                isPreviewPlaying = false
                                refreshCustomToneUi()
                            }
                        }
                    }
                }
                addView(
                    VectorIconView(context, if (isPreviewPlaying) "stop" else "play", if (isPreviewPlaying) palette.tealText else palette.text, 2f),
                    LinearLayout.LayoutParams(dp(context, 15), dp(context, 15))
                )
            }
            toneRow.addView(playBtn, LinearLayout.LayoutParams(dp(context, 38), dp(context, 38)))
        }
        refreshCustomToneUi()

        wrap.addView(customizePanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 6)
        })
        scroll.addView(wrap)

        val dlgTitle = if (existing != null) {
            AppLocale.tr(ar, "Edit Reminder", "تعديل التذكير") + " · " + dateKey
        } else {
            AppLocale.tr(ar, "Pin Reminder · ", "تثبيت تذكير · ") + dateKey
        }
        val posBtnText = if (existing != null) AppLocale.tr(ar, "SAVE", "حفظ") else AppLocale.tr(ar, "Pin", "تثبيت")

        AlertDialog.Builder(context)
            .setTitle(dlgTitle)
            .setView(scroll)
            .setPositiveButton(posBtnText) { _, _ ->
                TonePreviewPlayer.stop()
                val txt = noteInput.text.toString().trim()
                if (txt.isEmpty()) return@setPositiveButton
                val saveDayOff = if (isTodayDate) "same_day" else if (dayOffState == globalDayOffset && existing?.customDayOffset == "global") "global" else dayOffState
                val saveSlots = if (isCustomized) activeSlots.toList() else emptyList()
                if (existing != null) {
                    val list = readPinnedReminders()
                    val idx = list.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) {
                        pruneSentKeysForIds(setOf(existing.id))
                        list[idx] = existing.copy(
                            category = selectedCat,
                            title = txt.take(120),
                            customTimes = saveSlots.map { it.time },
                            customToneSel = customToneSel,
                            customToneUri = customToneUri,
                            customToneName = customToneName,
                            customSlots = saveSlots,
                            customDayOffset = saveDayOff,
                            customCustomized = isCustomized
                        )
                        savePinnedReminders(list)
                        Toast.makeText(context, AppLocale.tr(ar, "Reminder updated", "تم تحديث التذكير"), Toast.LENGTH_SHORT).show()
                        onSaved()
                    }
                } else {
                    addReminder(
                        dateKey = dateKey,
                        category = selectedCat,
                        title = txt,
                        customSlots = saveSlots,
                        customDayOffset = saveDayOff,
                        customCustomized = isCustomized,
                        customToneSel = customToneSel,
                        customToneUri = customToneUri,
                        customToneName = customToneName
                    )
                    onSaved()
                }
            }
            .setNegativeButton(AppLocale.tr(ar, "Cancel", "إلغاء")) { _, _ -> TonePreviewPlayer.stop() }
            .setOnDismissListener { TonePreviewPlayer.stop() }
            .show()
    }

    private fun openFastingDialog(
        dateKey: String,
        todayKey: String,
        palette: AppPalette,
        existing: PinnedReminder? = null,
        isRamadan: Boolean = false,
        onSaved: () -> Unit
    ) {
        val ar = AppLocale.isAr(context)
        if (!isRamadan && existing == null && dateKey < todayKey) {
            Toast.makeText(context, AppLocale.tr(ar, "Cannot pin past dates", "لا يمكن التثبيت في تواريخ ماضية"), Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val maxVol = prefs.getInt("max_volume", 85).coerceIn(20, 100)
        val gSuhoorEn = prefs.getBoolean("fasting_suhoor_enabled", true)
        val gSuhoorOff = prefs.getInt("fasting_suhoor_offset_min", 60).let { if (it == 60 || it == 90 || it == 120) it else 60 }
        val gNightEn = prefs.getBoolean("fasting_night_prayer_enabled", true)
        val gNightTime = prefs.getString("fasting_night_prayer_time", "12:00")?.ifEmpty { "12:00" } ?: "12:00"
        val gRemEn = prefs.getBoolean("fasting_reminder_enabled", true)
        val gRemTime = prefs.getString("fasting_reminder_time", "21:00")?.ifEmpty { "21:00" } ?: "21:00"

        val ovRoot = runCatching { JSONObject(prefs.getString("ramadan_fasting_overrides_json", "") ?: "") }.getOrNull() ?: JSONObject()
        val ramOv = if (isRamadan) ovRoot.optJSONObject(dateKey) else null

        var suhoorEn = when {
            isRamadan && ramOv != null -> ramOv.optBoolean("suhoorEnabled", gSuhoorEn)
            existing != null -> existing.suhoorEnabled
            else -> gSuhoorEn
        }
        var suhoorOffMin = when {
            isRamadan && ramOv != null -> ramOv.optInt("suhoorOffsetMin", gSuhoorOff).let { if (it == 60 || it == 90 || it == 120) it else gSuhoorOff }
            existing != null && existing.suhoorOffsetMin in listOf(60, 90, 120) -> existing.suhoorOffsetMin
            else -> gSuhoorOff
        }
        var nightEn = when {
            isRamadan && ramOv != null -> ramOv.optBoolean("nightPrayerEnabled", gNightEn)
            existing != null -> existing.nightPrayerEnabled
            else -> gNightEn
        }
        var nightTime = when {
            isRamadan && ramOv != null -> ramOv.optString("nightPrayerTime", gNightTime).ifEmpty { gNightTime }
            existing != null && existing.nightPrayerTime.isNotEmpty() -> existing.nightPrayerTime
            else -> gNightTime
        }
        var fastRemEn = if (isRamadan) false else (existing?.fastingRemEnabled ?: gRemEn)
        var fastRemTime = existing?.fastingRemTime?.ifEmpty { gRemTime } ?: gRemTime
        var customToneSel = when {
            isRamadan && ramOv != null -> ramOv.optString("customToneSel", "default").ifEmpty { "default" }
            existing != null -> existing.customToneSel
            else -> "default"
        }
        var customToneUri = when {
            isRamadan && ramOv != null -> ramOv.optString("customToneUri", "")
            existing != null -> existing.customToneUri
            else -> ""
        }
        var customToneName = when {
            isRamadan && ramOv != null -> ramOv.optString("customToneName", "")
            existing != null -> existing.customToneName
            else -> ""
        }
        var isPreviewPlaying = false

        val scroll = ScrollView(context)
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 8))
        }

        val noteInput = EditText(context).apply {
            hint = AppLocale.tr(ar, "Optional note (max 5 words)", "ملاحظة اختيارية (بحد أقصى ٥ كلمات)")
            val preTitle = existing?.title ?: ""
            if (preTitle.isNotEmpty() && !preTitle.equals("Fasting", ignoreCase = true) && preTitle != AppLocale.tr(ar, "Fasting", "صيام")) {
                setText(preTitle)
            }
            textSize = 15.5f
            setTextColor(palette.text)
            setHintTextColor(palette.mutedText)
            setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        }
        if (isRamadan) {
            wrap.addView(makeLabel(
                context,
                AppLocale.tr(ar, "Ramadan days are automatically pinned and cannot be removed.", "أيام رمضان مثبّتة تلقائياً ولا يمكن إزالتها."),
                13.5f,
                palette.tealText,
                medium = true
            ).apply {
                setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                background = roundBox(context, palette.tealSoft, 9, palette.tealBorder, 1)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 9)
            })
        } else {
            wrap.addView(makeLabel(context, AppLocale.tr(ar, "Note (max 5 words)", "ملاحظة (بحد أقصى ٥ كلمات)"), 14f, palette.mutedText, bold = true).apply {
                setPadding(0, 0, 0, dp(context, 5))
            })
            wrap.addView(noteInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 9)
            })
        }

        val controlsCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(controlsCol)

        fun renderControls() {
            controlsCol.removeAllViews()

            // Alarm 1: Suhoor
            val suhoorCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
                background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            }
            val sTop = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val sCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            sCol.addView(makeLabel(context, AppLocale.tr(ar, "Suhoor", "السحور"), 15f, palette.text, bold = true))
            sCol.addView(makeLabel(context, AppLocale.tr(ar, "Before Fajr", "قبل الفجر"), 13f, palette.mutedText))
            sTop.addView(sCol)
            sTop.addView(PillSwitchView(context).apply {
                configure(
                    isChecked = suhoorEn,
                    dark = palette.dark,
                    onColor = palette.teal,
                    onToggle = { checked ->
                        suhoorEn = checked
                        renderControls()
                    }
                )
            }, LinearLayout.LayoutParams(dp(context, 50), dp(context, 30)))
            suhoorCard.addView(sTop)

            if (suhoorEn) {
                val leadSeg = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
                    background = roundBox(context, palette.insetAlt, 9, palette.border, 1)
                }
                listOf(
                    60 to AppLocale.tr(ar, "-1 hr", "قبل ١ س"),
                    90 to AppLocale.tr(ar, "-1.5 hr", "قبل ١.٥ س"),
                    120 to AppLocale.tr(ar, "-2 hr", "قبل ٢ س")
                ).forEachIndexed { idx, (mins, lbl) ->
                    val act = (suhoorOffMin == mins)
                    leadSeg.addView(makeLabel(context, lbl, 13.5f, if (act) palette.tealHeading else palette.mutedText, bold = act, medium = !act).apply {
                        gravity = Gravity.CENTER
                        background = if (act) roundBox(context, palette.card, 7, palette.border, 1) else null
                        setOnClickListener {
                            suhoorOffMin = mins
                            renderControls()
                        }
                    }, LinearLayout.LayoutParams(0, dp(context, 32), 1f).apply {
                        if (idx < 2) marginEnd = dp(context, 3)
                    })
                }
                suhoorCard.addView(leadSeg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 8)
                })
            }
            controlsCol.addView(suhoorCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 8)
            })

            // Alarm 2: Night Prayer
            val nightCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
                background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            }
            val nCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(context, 8)
                }
            }
            nCol.addView(makeLabel(context, AppLocale.tr(ar, "Night Prayer", "قيام الليل"), 15f, palette.text, bold = true))
            nCol.addView(makeLabel(context, AppLocale.tr(ar, "On fasting day", "في يوم الصيام"), 13f, palette.mutedText))
            nightCard.addView(nCol)
            if (nightEn) {
                nightCard.addView(makeLabel(context, "⁦" + AppLocale.format24To12(nightTime, ar) + "⁩", 13.5f, palette.tealText, bold = true).apply {
                    setPadding(dp(context, 9), dp(context, 6), dp(context, 9), dp(context, 6))
                    background = roundBox(context, palette.tealSoft, 8, palette.tealBorder, 1)
                    setOnClickListener {
                        val p = nightTime.split(":")
                        TimePickerDialog(context, { _, h, m ->
                            nightTime = String.format(Locale.US, "%02d:%02d", h, m)
                            renderControls()
                        }, p.getOrNull(0)?.toIntOrNull() ?: 12, p.getOrNull(1)?.toIntOrNull() ?: 0, false).show()
                    }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(context, 8)
                })
            }
            nightCard.addView(PillSwitchView(context).apply {
                configure(
                    isChecked = nightEn,
                    dark = palette.dark,
                    onColor = palette.teal,
                    onToggle = { checked ->
                        nightEn = checked
                        renderControls()
                    }
                )
            }, LinearLayout.LayoutParams(dp(context, 50), dp(context, 30)))
            controlsCol.addView(nightCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 8)
            })

            // Alarm 3: Fasting Reminder (Day Before) - COMPLETELY HIDDEN AND DISABLED FOR RAMADAN
            if (!isRamadan) {
                val remCard = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
                    background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
                }
                val rCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(context, 8)
                    }
                }
                rCol.addView(makeLabel(context, AppLocale.tr(ar, "Fasting Reminder", "تذكير الصيام"), 15f, palette.text, bold = true))
                rCol.addView(makeLabel(context, AppLocale.tr(ar, "Day before (skipped in Ramadan)", "في اليوم السابق (يتخطى في رمضان)"), 13f, palette.mutedText))
                remCard.addView(rCol)
                if (fastRemEn) {
                    remCard.addView(makeLabel(context, "⁦" + AppLocale.format24To12(fastRemTime, ar) + "⁩", 13.5f, palette.tealText, bold = true).apply {
                        setPadding(dp(context, 9), dp(context, 6), dp(context, 9), dp(context, 6))
                        background = roundBox(context, palette.tealSoft, 8, palette.tealBorder, 1)
                        setOnClickListener {
                            val p = fastRemTime.split(":")
                            TimePickerDialog(context, { _, h, m ->
                                fastRemTime = String.format(Locale.US, "%02d:%02d", h, m)
                                renderControls()
                            }, p.getOrNull(0)?.toIntOrNull() ?: 21, p.getOrNull(1)?.toIntOrNull() ?: 0, false).show()
                        }
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = dp(context, 8)
                    })
                }
                remCard.addView(PillSwitchView(context).apply {
                    configure(
                        isChecked = fastRemEn,
                        dark = palette.dark,
                        onColor = palette.teal,
                        onToggle = { checked ->
                            fastRemEn = checked
                            renderControls()
                        }
                    )
                }, LinearLayout.LayoutParams(dp(context, 50), dp(context, 30)))
                controlsCol.addView(remCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(context, 8)
                })
            }

            // Custom Tone row (Default (Global) | Choose File | (Trash) | Play)
            controlsCol.addView(makeLabel(context, AppLocale.tr(ar, "Custom Tone", "نغمة مخصصة"), 14.5f, palette.text, bold = true).apply {
                setPadding(0, dp(context, 2), 0, dp(context, 6))
            })
            val toneRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val curLabel = when {
                customToneSel == "fasting-custom" && customToneName.isNotEmpty() -> customToneName
                customToneSel == "medina" -> AppLocale.trToneName("medina", ar)
                customToneSel == "bell" -> AppLocale.trToneName("bell", ar)
                customToneSel == "ascending" -> AppLocale.trToneName("ascending", ar)
                else -> AppLocale.tr(ar, "Default (Global)", "افتراضي (عام)")
            }
            val pickerBtn = makeLabel(context, curLabel, 14f, palette.text, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6))
                background = roundBox(context, palette.card, 10, palette.border, 1)
                setOnClickListener {
                    val optKeys = mutableListOf("default", "medina", "bell", "ascending")
                    val optLabels = mutableListOf(
                        AppLocale.tr(ar, "Default (Global)", "افتراضي (عام)"),
                        AppLocale.trToneName("medina", ar),
                        AppLocale.trToneName("bell", ar),
                        AppLocale.trToneName("ascending", ar)
                    )
                    if (customToneName.isNotEmpty()) {
                        optKeys.add(1, "fasting-custom")
                        optLabels.add(1, AppLocale.tr(ar, "File: ", "ملف: ") + customToneName)
                    }
                    AlertDialog.Builder(context)
                        .setTitle(AppLocale.tr(ar, "Custom Tone", "نغمة مخصصة"))
                        .setItems(optLabels.toTypedArray()) { _, which ->
                            customToneSel = optKeys[which]
                            renderControls()
                        }
                        .show()
                }
            }
            toneRow.addView(pickerBtn, LinearLayout.LayoutParams(0, dp(context, 38), 1f).apply { marginEnd = dp(context, 6) })

            val chooseBtn = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), 0, dp(context, 10), 0)
                background = roundBox(context, palette.card, 10, palette.border, 1)
                setOnClickListener {
                    (context as? MainActivity)?.openRingtonePickerWithCallback { uriStr, fileName ->
                        customToneSel = "fasting-custom"
                        customToneUri = uriStr
                        customToneName = fileName
                        renderControls()
                    }
                }
                addView(VectorIconView(context, "upload", palette.tealText, 2f), LinearLayout.LayoutParams(dp(context, 14), dp(context, 14)).apply { marginEnd = dp(context, 5) })
                addView(makeLabel(context, AppLocale.tr(ar, "Choose File", "اختيار ملف"), 14f, palette.text, bold = true))
            }
            toneRow.addView(chooseBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 38)).apply { marginEnd = dp(context, 6) })

            if (customToneName.isNotEmpty()) {
                val delBtn = LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    background = roundBox(context, palette.card, 10, palette.dangerBorder, 1)
                    setOnClickListener {
                        customToneUri = ""
                        customToneName = ""
                        if (customToneSel == "fasting-custom") customToneSel = "default"
                        renderControls()
                    }
                    addView(VectorIconView(context, "trash", palette.dangerText, 1.9f), LinearLayout.LayoutParams(dp(context, 14), dp(context, 14)))
                }
                toneRow.addView(delBtn, LinearLayout.LayoutParams(dp(context, 36), dp(context, 38)).apply { marginEnd = dp(context, 6) })
            }

            val playBtn = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                background = roundBox(context, palette.card, 10, palette.border, 1)
                setOnClickListener {
                    if (isPreviewPlaying) {
                        TonePreviewPlayer.stop()
                        isPreviewPlaying = false
                        renderControls()
                    } else {
                        isPreviewPlaying = true
                        renderControls()
                        TonePreviewPlayer.playCustomUriOrPreset(
                            context,
                            customToneSel,
                            customToneUri.ifEmpty { null },
                            maxVol,
                            "fasting"
                        ) {
                            toneRow.post {
                                isPreviewPlaying = false
                                renderControls()
                            }
                        }
                    }
                }
                addView(
                    VectorIconView(context, if (isPreviewPlaying) "stop" else "play", if (isPreviewPlaying) palette.tealText else palette.text, 2f),
                    LinearLayout.LayoutParams(dp(context, 15), dp(context, 15))
                )
            }
            toneRow.addView(playBtn, LinearLayout.LayoutParams(dp(context, 38), dp(context, 38)))
            controlsCol.addView(toneRow)
        }
        renderControls()
        scroll.addView(wrap)

        val dlgTitle = when {
            isRamadan -> AppLocale.tr(ar, "Edit Ramadan Fast", "تعديل صيام رمضان") + " · " + dateKey
            existing != null -> AppLocale.tr(ar, "Edit Fasting", "تعديل الصيام") + " · " + dateKey
            else -> AppLocale.tr(ar, "Pin Fasting", "تثبيت صيام") + " · " + dateKey
        }
        val posText = if (isRamadan || existing != null) AppLocale.tr(ar, "SAVE", "حفظ") else AppLocale.tr(ar, "Pin", "تثبيت")

        AlertDialog.Builder(context)
            .setTitle(dlgTitle)
            .setView(scroll)
            .setPositiveButton(posText) { _, _ ->
                TonePreviewPlayer.stop()
                if (isRamadan) {
                    val newOv = JSONObject()
                        .put("suhoorEnabled", suhoorEn)
                        .put("suhoorOffsetMin", suhoorOffMin)
                        .put("nightPrayerEnabled", nightEn)
                        .put("nightPrayerTime", nightTime)
                        .put("customToneSel", customToneSel)
                        .put("customToneUri", customToneUri)
                        .put("customToneName", customToneName)
                    ovRoot.put(dateKey, newOv)
                    prefs.edit().putString("ramadan_fasting_overrides_json", ovRoot.toString()).commit()
                    AlarmScheduler.scheduleNextReminder(context)
                    Toast.makeText(context, AppLocale.tr(ar, "Fasting alarm scheduled", "تمت جدولة منبه الصيام"), Toast.LENGTH_SHORT).show()
                    onSaved()
                    return@setPositiveButton
                }
                val noteTxt = enforceMaxWords(noteInput.text.toString(), 5)
                val finalTitle = if (noteTxt.isNotEmpty()) noteTxt else AppLocale.tr(ar, "Fasting", "صيام")
                val list = readPinnedReminders()
                if (existing != null) {
                    val idx = list.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) {
                        pruneSentKeysForIds(setOf(existing.id))
                        list[idx] = existing.copy(
                            title = finalTitle,
                            customToneSel = customToneSel,
                            customToneUri = customToneUri,
                            customToneName = customToneName,
                            suhoorEnabled = suhoorEn,
                            suhoorOffsetMin = suhoorOffMin,
                            nightPrayerEnabled = nightEn,
                            nightPrayerTime = nightTime,
                            fastingRemEnabled = fastRemEn,
                            fastingRemTime = fastRemTime
                        )
                        savePinnedReminders(list)
                        Toast.makeText(context, AppLocale.tr(ar, "Fasting alarm scheduled", "تمت جدولة منبه الصيام"), Toast.LENGTH_SHORT).show()
                        onSaved()
                    }
                } else {
                    val existingFastIdx = list.indexOfFirst { it.dateKey == dateKey && it.category == "fasting" }
                    if (existingFastIdx >= 0) {
                        val ex = list[existingFastIdx]
                        pruneSentKeysForIds(setOf(ex.id))
                        list[existingFastIdx] = ex.copy(
                            title = finalTitle,
                            customToneSel = customToneSel,
                            customToneUri = customToneUri,
                            customToneName = customToneName,
                            suhoorEnabled = suhoorEn,
                            suhoorOffsetMin = suhoorOffMin,
                            nightPrayerEnabled = nightEn,
                            nightPrayerTime = nightTime,
                            fastingRemEnabled = fastRemEn,
                            fastingRemTime = fastRemTime
                        )
                    } else {
                        val newId = "fast-" + System.currentTimeMillis().toString(36) + "-" + (list.size + 1)
                        list.add(
                            PinnedReminder(
                                id = newId,
                                dateKey = dateKey,
                                category = "fasting",
                                title = finalTitle,
                                customToneSel = customToneSel,
                                customToneUri = customToneUri,
                                customToneName = customToneName,
                                suhoorEnabled = suhoorEn,
                                suhoorOffsetMin = suhoorOffMin,
                                nightPrayerEnabled = nightEn,
                                nightPrayerTime = nightTime,
                                fastingRemEnabled = fastRemEn,
                                fastingRemTime = fastRemTime
                            )
                        )
                    }
                    savePinnedReminders(list)
                    Toast.makeText(context, AppLocale.tr(ar, "Fasting day pinned", "تم تثبيت يوم الصيام"), Toast.LENGTH_SHORT).show()
                    onSaved()
                }
            }
            .setNegativeButton(AppLocale.tr(ar, "Cancel", "إلغاء")) { _, _ -> TonePreviewPlayer.stop() }
            .setOnDismissListener { TonePreviewPlayer.stop() }
            .show()
    }

    fun createView(palette: AppPalette, nowMs: Long, place: String, tzId: String): View {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId.ifEmpty { "Africa/Cairo" })
        }
        val todayKey = fmt.format(Date(nowMs))
        if (selectedDateKey.isEmpty()) {
            val p = todayKey.split("-")
            if (p.size == 3) {
                viewYear = p[0].toInt()
                viewMonth = p[1].toInt() - 1
                selectedDateKey = todayKey
            }
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 12))
        }
        renderContent(root, palette, place, tzId, todayKey)
        return root
    }

    private fun renderContent(
        root: LinearLayout,
        palette: AppPalette,
        place: String,
        tzId: String,
        todayKey: String
    ) {
        root.removeAllViews()
        AlexandriaSchedule.cleanupExpiredReminders(context, SntpSync.exactInternetNowMs(context))
        val ar = AppLocale.isAr(context)
        root.layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val cc = NativeHolidays.countryCode(place, tzId)
        val cacheKey = cc + "-" + viewYear

        val baseList = NativeHolidays.holidaysWithCache(context, cc, viewYear)
        val extraApi = apiHolidaysCache[cacheKey].orEmpty()
        val mergedMap = LinkedHashMap<String, MutableList<HolidayItem>>()
        val allMerged = ArrayList<HolidayItem>()
        for (item in (baseList + extraApi)) {
            val bucket = mergedMap.getOrPut(item.dateKey) { ArrayList() }
            if (bucket.none { it.name.equals(item.name, ignoreCase = true) }) {
                bucket.add(item)
                allMerged.add(item)
            }
        }

        val filteredList = if (categoryFilter == "fasting") {
            emptyList()
        } else {
            allMerged.filter {
                when (categoryFilter) {
                    "vacations" -> it.isVacation
                    "festivals" -> !it.isVacation
                    else -> true
                }
            }
        }
        val filteredMap = LinkedHashMap<String, MutableList<HolidayItem>>()
        for (item in filteredList) {
            filteredMap.getOrPut(item.dateKey) { ArrayList() }.add(item)
        }

        // Card 1: Main Calendar Card (14dp corners, 12dp pad for 360dp portrait)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
            background = roundBox(context, palette.card, 14, palette.border, 1)
        }

        // Top Bar: Back + Title + Today
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backChip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 9), 0, dp(context, 10), 0)
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            setOnClickListener { onClose() }
            addView(VectorIconView(context, if (ar) "arrow_right" else "arrow_left", palette.subText, 2f), LinearLayout.LayoutParams(dp(context, 15), dp(context, 15)).apply {
                marginEnd = dp(context, 4)
            })
            addView(makeLabel(context, AppLocale.tr(ar, "Back", "رجوع"), 15f, palette.text, bold = true))
        }
        topBar.addView(backChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 38)))

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 8), 0, dp(context, 6), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(makeLabel(context, AppLocale.tr(ar, "Calendar", "التقويم"), 18f, palette.text, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        titleCol.addView(makeLabel(
            context,
            NativeHolidays.countryLabel(cc, ar) + " · " + AppLocale.trCityName(place.substringBefore(",").trim(), ar),
            14f,
            palette.subText
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        topBar.addView(titleCol)

        val todayBtn = Button(context).apply {
            text = AppLocale.tr(ar, "Today", "اليوم")
            isAllCaps = false
            textSize = 15f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            setTextColor(Color.WHITE)
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            background = roundBox(context, palette.teal, 10)
            setOnClickListener {
                val p = todayKey.split("-")
                if (p.size == 3) {
                    viewYear = p[0].toInt()
                    viewMonth = p[1].toInt() - 1
                    selectedDateKey = todayKey
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }
        }
        topBar.addView(todayBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 38)))
        card.addView(topBar)
        card.addView(dividerLine(context, palette.borderLight, 10, 10))

        // Month Navigation Row (< Month Year / Hijri >)
        val navRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prevBox = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = roundBox(context, palette.cardAlt, 12, palette.border, 1)
            setOnClickListener {
                viewMonth -= 1
                if (viewMonth < 0) { viewMonth = 11; viewYear -= 1 }
                renderContent(root, palette, place, tzId, todayKey)
            }
            addView(VectorIconView(context, if (ar) "chevron_right" else "chevron_left", palette.text, 2.2f), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)))
        }
        val mCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sHijri = NativeHolidays.hijriPartsForYmd(viewYear, viewMonth + 1, 1, ar, cc)
        val calTemp = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(viewYear, viewMonth, 1)
        }
        val daysInMonth = calTemp.getActualMaximum(Calendar.DAY_OF_MONTH)
        val firstDow = calTemp.get(Calendar.DAY_OF_WEEK) - 1
        val eHijri = NativeHolidays.hijriPartsForYmd(viewYear, viewMonth + 1, daysInMonth, ar, cc)
        val hSuffix = NativeHolidays.hijriSuffix(ar)
        val hijriRange = if (sHijri.monthName == eHijri.monthName) {
            sHijri.monthName + " " + sHijri.year + hSuffix
        } else {
            sHijri.monthName + " – " + eHijri.monthName + " " + eHijri.year + hSuffix
        }
        val dispMonth = gregMonthName(viewMonth, ar)
        mCol.addView(makeLabel(context, dispMonth + " " + viewYear, 18f, palette.text, bold = true).apply { gravity = Gravity.CENTER })
        mCol.addView(makeLabel(context, hijriRange, 14f, palette.tealText, medium = true).apply { gravity = Gravity.CENTER })

        val nextBox = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            setOnClickListener {
                viewMonth += 1
                if (viewMonth > 11) { viewMonth = 0; viewYear += 1 }
                renderContent(root, palette, place, tzId, todayKey)
            }
            addView(VectorIconView(context, if (ar) "chevron_left" else "chevron_right", palette.text, 2.2f), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)))
        }
        navRow.addView(prevBox, LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)))
        navRow.addView(mCol)
        navRow.addView(nextBox, LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)))
        card.addView(navRow)

        // Segmented Filter Strip (All | Vacations | Festivals | Fasting)
        val segTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            background = roundBox(context, palette.insetAlt, 12, palette.border, 1)
        }
        val filterOpts = listOf(
            "all" to AppLocale.tr(ar, "All", "الكل"),
            "vacations" to AppLocale.tr(ar, "Vacations", "إجازات"),
            "festivals" to AppLocale.tr(ar, "Festivals", "أعياد"),
            "fasting" to AppLocale.tr(ar, "Fasting", "صيام")
        )
        for ((fKey, fLabel) in filterOpts) {
            val active = (categoryFilter == fKey)
            val tabBtn = TextView(context).apply {
                text = fLabel
                textSize = 14f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (active) palette.tealHeading else palette.mutedText)
                setPadding(dp(context, 4), dp(context, 7), dp(context, 4), dp(context, 7))
                background = if (active) roundBox(context, palette.card, 9) else null
                setOnClickListener {
                    categoryFilter = fKey
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }
            segTrack.addView(tabBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        card.addView(segTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 10)
        })

        val allReminders = readPinnedReminders()
        val remindersMap = LinkedHashMap<String, MutableList<PinnedReminder>>()
        for (r in allReminders) {
            remindersMap.getOrPut(r.dateKey) { ArrayList() }.add(r)
        }

        // Legend Row + Zoom Reset Chip
        val legendOuter = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 10), 0, dp(context, 8))
        }
        val legendRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun addLegendDot(dotFill: Int, dotStroke: Int, label: String) {
            legendRow.addView(View(context).apply {
                background = roundBox(context, dotFill, 3, dotStroke, if (dotStroke != 0) 2 else 0)
            }, LinearLayout.LayoutParams(dp(context, 9), dp(context, 9)).apply { marginEnd = dp(context, 3) })
            legendRow.addView(makeLabel(context, label, 12.5f, palette.mutedText, medium = true).apply {
                setPadding(dp(context, 1), 0, dp(context, 7), 0)
            })
        }
        addLegendDot(Color.parseColor("#059669"), 0, AppLocale.tr(ar, "Vacation", "إجازة"))
        addLegendDot(Color.parseColor("#F59E0B"), 0, AppLocale.tr(ar, "Festival", "عيد"))
        addLegendDot(palette.teal, 0, AppLocale.tr(ar, "Pinned", "مثبّت"))
        addLegendDot(Color.parseColor("#7C3AED"), 0, AppLocale.tr(ar, "Fasting", "صيام"))
        legendOuter.addView(legendRow)

        val zoomResetSuffix = AppLocale.tr(ar, "% Reset", "% إعادة")
        val zoomPinchHint = AppLocale.tr(ar, "Pinch to zoom", "قرّب للتكبير")
        val zoomResetChip = makeLabel(
            context,
            if (calZoom > 1.04f) ((calZoom * 100f).roundToInt()).toString() + zoomResetSuffix else zoomPinchHint,
            13.5f,
            if (calZoom > 1.04f) palette.tealText else palette.mutedText,
            bold = (calZoom > 1.04f),
            mono = (calZoom > 1.04f)
        ).apply {
            setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
            if (calZoom > 1.04f) {
                background = roundBox(context, palette.tealSoft, 8, palette.tealBorder, 1)
                isClickable = true
                setOnClickListener {
                    calZoom = 1.0f
                    renderContent(root, palette, place, tzId, todayKey)
                }
            } else {
                background = null
                isClickable = false
                setOnClickListener(null)
            }
        }
        legendOuter.addView(zoomResetChip)
        card.addView(legendOuter)

        // Connected 7-Column Month Grid inside 12dp bordered HorizontalScrollView with 2-Finger Pinch Zoom
        val baseGridPx = (context.resources.displayMetrics.widthPixels - dp(context, 42)).coerceAtLeast(dp(context, 280))
        val weekRowCells = ArrayList<View>()
        val dayBadgesList = ArrayList<TextView>()

        val gridShell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            background = roundBox(context, palette.border, 12, palette.border, 1)
            setPadding(dp(context, 1), dp(context, 1), dp(context, 1), dp(context, 1))
        }
        val hdrRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.cardAlt)
        }
        for (idx in 0 until 7) {
            hdrRow.addView(makeLabel(
                context,
                weekdayShort(idx, ar),
                12.5f,
                if (idx == 5) palette.tealText else palette.mutedText,
                bold = true,
                maxFontScale = 1.15f
            ).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, dp(context, 8), 0, dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        gridShell.addView(hdrRow)

        var cellIdx = 0
        var weekRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun pushGridCell(v: View) {
            val lp = LinearLayout.LayoutParams(0, dp(context, (64f * calZoom).roundToInt()), 1f).apply {
                topMargin = dp(context, 1)
                marginEnd = if (cellIdx % 7 < 6) dp(context, 1) else 0
            }
            weekRow.addView(v, lp)
            weekRowCells.add(v)
            cellIdx++
            if (cellIdx % 7 == 0) {
                gridShell.addView(weekRow)
                weekRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            }
        }

        val vacCellBg = if (palette.dark) Color.parseColor("#092A22") else Color.parseColor("#ECFDF5")
        val festCellBg = if (palette.dark) Color.parseColor("#2A1D09") else Color.parseColor("#FFFBEB")
        val fastCellBg = if (palette.dark) Color.parseColor("#1E1633") else Color.parseColor("#F5F3FF")
        val fastTagBg = if (palette.dark) Color.argb(75, 124, 58, 237) else Color.argb(36, 124, 58, 237)
        val fastTagFg = if (palette.dark) Color.parseColor("#DDD6FE") else Color.parseColor("#5B21B6")
        val friCellBg = if (palette.dark) Color.parseColor("#0D1526") else Color.parseColor("#FAFAF8")
        val emptyCellBg = if (palette.dark) Color.parseColor("#060B17") else Color.parseColor("#F8FAFC")

        for (b in 0 until firstDow) {
            pushGridCell(View(context).apply { setBackgroundColor(emptyCellBg) })
        }
        for (day in 1..daysInMonth) {
            val dk = String.format(Locale.US, "%04d-%02d-%02d", viewYear, viewMonth + 1, day)
            val events = filteredMap[dk].orEmpty()
            val dayRemsAll = remindersMap[dk].orEmpty()
            val dayRemsFiltered = if (categoryFilter == "fasting") dayRemsAll.filter { it.category == "fasting" } else dayRemsAll
            val hasVac = events.any { it.isVacation }
            val hasFest = events.any { !it.isVacation }
            val isToday = dk == todayKey
            val isSelected = dk == selectedDateKey
            val isFri = ((firstDow + day - 1) % 7) == 5
            val h = NativeHolidays.hijriPartsForYmd(viewYear, viewMonth + 1, day, ar, cc)
            val isRamadanDay = (h.month == 9)
            val hasPinnedFast = dayRemsAll.any { it.category == "fasting" }
            val showFastCell = isRamadanDay || hasPinnedFast

            val cellBg = when {
                isSelected -> palette.tealSoft
                categoryFilter == "fasting" && showFastCell -> fastCellBg
                hasVac -> vacCellBg
                hasFest -> festCellBg
                showFastCell -> fastCellBg
                isFri -> friCellBg
                else -> palette.card
            }
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 2), dp(context, 3), dp(context, 2), dp(context, 2))
                if (isSelected) {
                    background = roundBox(context, cellBg, 2, palette.teal, 2)
                } else {
                    setBackgroundColor(cellBg)
                }
                setOnClickListener {
                    selectedDateKey = dk
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }

            val topLine = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val dayBadge = TextView(context).apply {
                text = day.toString()
                textDirection = View.TEXT_DIRECTION_LTR
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f * calZoom.coerceAtMost(1.45f))
                typeface = Typeface.create("monospace", Typeface.BOLD)
                setTextColor(
                    when {
                        isToday -> Color.WHITE
                        hasVac -> if (palette.dark) Color.parseColor("#6EE7B7") else Color.parseColor("#065F46")
                        showFastCell -> fastTagFg
                        else -> palette.text
                    }
                )
                gravity = Gravity.CENTER
                includeFontPadding = false
                setLineSpacing(0f, 1.0f)
                minWidth = dp(context, 19)
                minHeight = dp(context, 19)
                setPadding(dp(context, 3), dp(context, 2), dp(context, 3), dp(context, 2))
                if (isToday) {
                    background = roundBox(context, palette.teal, 6)
                }
            }
            dayBadgesList.add(dayBadge)
            topLine.addView(dayBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            topLine.addView(makeLabel(context, h.day.toString(), 11.5f * calZoom.coerceAtMost(1.35f), palette.mutedText, medium = true, maxFontScale = 1.15f).apply {
                includeFontPadding = false
                gravity = Gravity.END
                maxLines = 1
                letterSpacing = -0.02f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            cell.addView(topLine)

            if (isRamadanDay && (categoryFilter == "all" || categoryFilter == "fasting")) {
                val ramTag = makeLabel(context, AppLocale.tr(ar, "Ramadan", "رمضان"), 11f, fastTagFg, bold = true, maxFontScale = 1.15f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    letterSpacing = -0.02f
                    setPadding(dp(context, 3), dp(context, 1), dp(context, 3), dp(context, 1))
                    background = roundBox(context, fastTagBg, 4)
                }
                cell.addView(ramTag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 2)
                })
            } else if (hasPinnedFast && (categoryFilter == "all" || categoryFilter == "fasting")) {
                val fRem = dayRemsAll.firstOrNull { it.category == "fasting" }
                val fastTag = makeLabel(context, fRem?.title ?: AppLocale.tr(ar, "Fasting", "صيام"), 11f, fastTagFg, bold = true, maxFontScale = 1.15f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    letterSpacing = -0.02f
                    setPadding(dp(context, 3), dp(context, 1), dp(context, 3), dp(context, 1))
                    background = roundBox(context, fastTagBg, 4)
                }
                cell.addView(fastTag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 2)
                })
            }

            val nonFastRems = dayRemsFiltered.filter { it.category != "fasting" }
            if (nonFastRems.isNotEmpty() && categoryFilter != "fasting") {
                val pinTag = makeLabel(context, "* " + nonFastRems.first().title, 11.5f, palette.tealText, bold = true, maxFontScale = 1.15f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    letterSpacing = -0.02f
                    setPadding(dp(context, 3), dp(context, 1), dp(context, 3), dp(context, 1))
                    background = roundBox(context, palette.tealSoft, 4, palette.tealBorder, 1)
                }
                cell.addView(pinTag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 2)
                })
            }

            if (events.isNotEmpty()) {
                val firstEv = events.first()
                val pillFill = if (firstEv.isVacation) {
                    if (palette.dark) Color.argb(60, 16, 185, 129) else Color.argb(36, 5, 150, 105)
                } else {
                    if (palette.dark) Color.argb(60, 245, 158, 11) else Color.argb(38, 245, 158, 11)
                }
                val pillFg = if (firstEv.isVacation) {
                    if (palette.dark) Color.parseColor("#A7F3D0") else Color.parseColor("#065F46")
                } else {
                    if (palette.dark) Color.parseColor("#FDE68A") else Color.parseColor("#78350F")
                }
                val tag = makeLabel(context, AppLocale.trHolidayTitle(firstEv.name, ar), 11.5f, pillFg, bold = true, maxFontScale = 1.15f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    letterSpacing = -0.02f
                    setPadding(dp(context, 3), dp(context, 1), dp(context, 3), dp(context, 1))
                    background = roundBox(context, pillFill, 4)
                }
                cell.addView(tag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 2)
                })
            }
            pushGridCell(cell)
        }
        while (cellIdx % 7 != 0) {
            pushGridCell(View(context).apply { setBackgroundColor(emptyCellBg) })
        }

        val gridHScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = true
            isFillViewport = true
            addView(gridShell, FrameLayout.LayoutParams((baseGridPx * calZoom).roundToInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val calScaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                calZoom = (calZoom * detector.scaleFactor).coerceIn(1.0f, 2.2f)
                gridShell.layoutParams = FrameLayout.LayoutParams((baseGridPx * calZoom).roundToInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                val targetCellH = dp(context, (64f * calZoom).roundToInt())
                for (cv in weekRowCells) {
                    val clp = cv.layoutParams
                    if (clp != null) {
                        clp.height = targetCellH
                        cv.layoutParams = clp
                    }
                }
                for (db in dayBadgesList) {
                    db.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f * calZoom.coerceAtMost(1.45f))
                }
                if (calZoom > 1.04f) {
                    zoomResetChip.text = ((calZoom * 100f).roundToInt()).toString() + zoomResetSuffix
                    zoomResetChip.setTextColor(palette.tealText)
                    zoomResetChip.background = roundBox(context, palette.tealSoft, 8, palette.tealBorder, 1)
                    zoomResetChip.isClickable = true
                    zoomResetChip.setOnClickListener {
                        calZoom = 1.0f
                        renderContent(root, palette, place, tzId, todayKey)
                    }
                } else {
                    zoomResetChip.text = zoomPinchHint
                    zoomResetChip.setTextColor(palette.mutedText)
                    zoomResetChip.background = null
                    zoomResetChip.isClickable = false
                    zoomResetChip.setOnClickListener(null)
                }
                return true
            }
        })
        gridHScroll.setOnTouchListener { v, ev ->
            if (ev.pointerCount >= 2) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
            }
            calScaleDetector.onTouchEvent(ev)
            calScaleDetector.isInProgress
        }
        card.addView(gridHScroll)

        // Selected Day Details Box + Reminder & Fasting Pinning Controls (12dp radius)
        val selBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
            background = roundBox(context, palette.cardAlt, 12, palette.border, 1)
        }
        val selHdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val sp = selectedDateKey.split("-")
        val prettySel = if (sp.size == 3) {
            runCatching {
                val calS = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    clear(); set(sp[0].toInt(), sp[1].toInt() - 1, sp[2].toInt(), 12, 0, 0)
                }
                SimpleDateFormat(
                    if (ar || AppLocale.isArScript()) "EEEE، d MMMM yyyy" else "EEE, MMM d, yyyy",
                    if (ar) Locale("ar") else AppLocale.localeFor()
                ).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(calS.time)
            }.getOrDefault(selectedDateKey)
        } else selectedDateKey
        val selHijriObj = if (sp.size == 3) NativeHolidays.hijriPartsForYmd(sp[0].toInt(), sp[1].toInt(), sp[2].toInt(), ar, cc) else null
        val selHijri = selHijriObj?.label ?: ""
        val selIsRamadan = (selHijriObj?.month == 9)
        val isPastSelDate = (selectedDateKey < todayKey)

        val selLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 8)
            }
        }
        selLeft.addView(makeLabel(context, prettySel, 16f, palette.text, bold = true))
        if (selHijri.isNotEmpty()) {
            selLeft.addView(makeLabel(context, selHijri, 14f, palette.tealText, medium = true).apply {
                setPadding(0, dp(context, 2), 0, 0)
            })
        }
        selHdr.addView(selLeft)

        val selBtnsCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val addRemBtn = Button(context).apply {
            text = AppLocale.tr(ar, "+ Reminder", "+ تذكير")
            isAllCaps = false
            textSize = 14f
            alpha = if (isPastSelDate) 0.5f else 1f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            background = roundBox(context, palette.teal, 10)
            setOnClickListener {
                openReminderDialog(selectedDateKey, todayKey, palette, null) {
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }
        }
        selBtnsCol.addView(addRemBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 36)))

        val selFastPinExisting = remindersMap[selectedDateKey].orEmpty().firstOrNull { it.category == "fasting" }
        val addFastBtn = Button(context).apply {
            text = AppLocale.tr(ar, "+ Fasting", "+ صيام")
            isAllCaps = false
            textSize = 14f
            alpha = if (!selIsRamadan && isPastSelDate) 0.5f else 1f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            background = roundBox(context, palette.teal, 10)
            setOnClickListener {
                openFastingDialog(
                    dateKey = selectedDateKey,
                    todayKey = todayKey,
                    palette = palette,
                    existing = if (selIsRamadan) null else selFastPinExisting,
                    isRamadan = selIsRamadan
                ) {
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }
        }
        selBtnsCol.addView(addFastBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 36)).apply {
            topMargin = dp(context, 6)
        })
        selHdr.addView(selBtnsCol)
        selBox.addView(selHdr)

        val remPrefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val gSuhoorEn = remPrefs.getBoolean("fasting_suhoor_enabled", true)
        val gSuhoorOff = remPrefs.getInt("fasting_suhoor_offset_min", 60).let { if (it == 60 || it == 90 || it == 120) it else 60 }
        val gNightEn = remPrefs.getBoolean("fasting_night_prayer_enabled", true)
        val gNightTime = remPrefs.getString("fasting_night_prayer_time", "12:00")?.ifEmpty { "12:00" } ?: "12:00"
        val gFastRemEn = remPrefs.getBoolean("fasting_reminder_enabled", true)
        val gFastRemTime = remPrefs.getString("fasting_reminder_time", "21:00")?.ifEmpty { "21:00" } ?: "21:00"

        if (selIsRamadan) {
            val ovRoot = runCatching { JSONObject(remPrefs.getString("ramadan_fasting_overrides_json", "") ?: "") }.getOrNull()
            val ramOv = ovRoot?.optJSONObject(selectedDateKey)
            val sEn = ramOv?.optBoolean("suhoorEnabled", gSuhoorEn) ?: gSuhoorEn
            val sOff = (ramOv?.optInt("suhoorOffsetMin", gSuhoorOff) ?: gSuhoorOff).let { if (it == 60 || it == 90 || it == 120) it else gSuhoorOff }
            val nEn = ramOv?.optBoolean("nightPrayerEnabled", gNightEn) ?: gNightEn
            val nTime = ramOv?.optString("nightPrayerTime", gNightTime)?.ifEmpty { gNightTime } ?: gNightTime
            val sumParts = ArrayList<String>()
            if (sEn) sumParts.add(AppLocale.trFastingSubName("suhoor", ar) + " (" + AppLocale.formatFastingLead(sOff, ar) + ")")
            if (nEn) sumParts.add(AppLocale.trFastingSubName("night", ar) + " ⁦" + AppLocale.format24To12(nTime, ar) + "⁩")

            val ramCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                background = roundBox(context, fastCellBg, 10, Color.parseColor("#8B5CF6"), 1)
            }
            val ramCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 8) }
            }
            ramCol.addView(makeLabel(context, AppLocale.tr(ar, "Ramadan", "رمضان") + " · " + AppLocale.tr(ar, "Fasting", "صيام"), 15.5f, palette.text, bold = true))
            ramCol.addView(makeLabel(context, AppLocale.tr(ar, "Auto · Ramadan", "تلقائي · رمضان"), 12.5f, fastTagFg, bold = true))
            ramCol.addView(makeLabel(
                context,
                if (sumParts.isNotEmpty()) sumParts.joinToString(" · ") else AppLocale.tr(ar, "No active alarms", "لا توجد منبهات نشطة"),
                13.5f,
                palette.mutedText
            ))
            ramCard.addView(ramCol)
            val editRamBtn = makeLabel(context, AppLocale.tr(ar, "Edit", "تعديل"), 13.5f, palette.tealText, bold = true).apply {
                setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5))
                background = roundBox(context, palette.card, 8, palette.tealBorder, 1)
                setOnClickListener {
                    openFastingDialog(selectedDateKey, todayKey, palette, null, true) {
                        renderContent(root, palette, place, tzId, todayKey)
                    }
                }
            }
            ramCard.addView(editRamBtn)
            selBox.addView(ramCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 8)
            })
        }

        val selReminders = remindersMap[selectedDateKey].orEmpty()
        for (rem in selReminders) {
            if (rem.category == "fasting") {
                if (selIsRamadan) continue
                val sEn = rem.suhoorEnabled
                val sOff = if (rem.suhoorOffsetMin in listOf(60, 90, 120)) rem.suhoorOffsetMin else gSuhoorOff
                val nEn = rem.nightPrayerEnabled
                val nTime = rem.nightPrayerTime.ifEmpty { gNightTime }
                val rEn = rem.fastingRemEnabled
                val rTime = rem.fastingRemTime.ifEmpty { gFastRemTime }
                val fParts = ArrayList<String>()
                if (sEn) fParts.add(AppLocale.trFastingSubName("suhoor", ar) + " (" + AppLocale.formatFastingLead(sOff, ar) + ")")
                if (nEn) fParts.add(AppLocale.trFastingSubName("night", ar) + " ⁦" + AppLocale.format24To12(nTime, ar) + "⁩")
                if (rEn) fParts.add(AppLocale.trFastingSubName("reminder", ar) + " ⁦" + AppLocale.format24To12(rTime, ar) + "⁩")

                val fCard = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                    background = roundBox(context, fastCellBg, 10, Color.parseColor("#8B5CF6"), 1)
                }
                val fCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 8) }
                }
                fCol.addView(makeLabel(context, AppLocale.tr(ar, "Fasting", "صيام") + if (rem.title != AppLocale.tr(ar, "Fasting", "صيام") && !rem.title.equals("Fasting", ignoreCase = true)) " · " + rem.title else "", 15.5f, palette.text, bold = true))
                fCol.addView(makeLabel(
                    context,
                    if (fParts.isNotEmpty()) fParts.joinToString(" · ") else AppLocale.tr(ar, "No active alarms", "لا توجد منبهات نشطة"),
                    13.5f,
                    fastTagFg,
                    medium = true
                ).apply { setLineSpacing(0f, 1.2f) })
                fCard.addView(fCol)

                val editFastBtn = makeLabel(context, AppLocale.tr(ar, "Edit", "تعديل"), 13.5f, palette.tealText, bold = true).apply {
                    setPadding(dp(context, 8), dp(context, 5), dp(context, 8), dp(context, 5))
                    background = roundBox(context, palette.card, 8, palette.tealBorder, 1)
                    setOnClickListener {
                        openFastingDialog(selectedDateKey, todayKey, palette, rem, false) {
                            renderContent(root, palette, place, tzId, todayKey)
                        }
                    }
                }
                fCard.addView(editFastBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(context, 5)
                })
                val delFastBtn = makeLabel(context, AppLocale.tr(ar, "Remove", "حذف"), 13.5f, Color.parseColor("#BE123C"), bold = true).apply {
                    setPadding(dp(context, 8), dp(context, 5), dp(context, 8), dp(context, 5))
                    background = roundBox(context, palette.card, 8, palette.border, 1)
                    setOnClickListener {
                        removeReminderById(rem.id)
                        renderContent(root, palette, place, tzId, todayKey)
                    }
                }
                fCard.addView(delFastBtn)
                selBox.addView(fCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 8)
                })
                continue
            }

            val remCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                background = roundBox(context, palette.tealSoft, 10, palette.tealBorder, 1)
            }
            val remCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 8) }
            }
            val rTypeLabel = AppLocale.trReminderCategory(rem.category, ar)
            val effDayOffset = when (rem.customDayOffset) {
                "same_day", "day_before" -> rem.customDayOffset
                else -> remPrefs.getString("rem_day_offset", "day_before") ?: "day_before"
            }
            val remIsSameDay = (effDayOffset == "same_day") || (rem.dateKey == todayKey && rem.customDayOffset == "global")
            val effSlots = when {
                rem.customCustomized -> rem.customSlots
                rem.customSlots.isNotEmpty() -> rem.customSlots
                rem.customTimes.isNotEmpty() -> rem.customTimes.map { ReminderSlot(it, "") }
                else -> AlexandriaSchedule.savedReminderSlots(context)
            }
            val timesDisp = if (effSlots.isEmpty()) {
                AppLocale.tr(ar, "No active alarms", "لا توجد منبهات نشطة")
            } else {
                effSlots.joinToString(", ") { sl ->
                    val tStr = AppLocale.format24To12(sl.time, ar)
                    if (sl.note.isNotEmpty()) "$tStr (" + sl.note + ")" else tStr
                }
            }
            val hasCustom = rem.customCustomized || effSlots != AlexandriaSchedule.savedReminderSlots(context) || rem.customToneSel != "default" || rem.customDayOffset != "global"
            val remLine = AppLocale.formatReminderScheduleLine(rTypeLabel, remIsSameDay, timesDisp, ar) +
                if (hasCustom) " · " + AppLocale.tr(ar, "Custom", "مخصص") else ""
            remCol.addView(makeLabel(context, rem.title, 15.5f, palette.text, bold = true))
            remCol.addView(makeLabel(context, remLine, 14f, palette.tealText, medium = true).apply {
                setLineSpacing(0f, 1.2f)
            })
            remCard.addView(remCol)

            val editBtn = makeLabel(context, AppLocale.tr(ar, "Edit", "تعديل"), 13.5f, palette.tealText, bold = true).apply {
                setPadding(dp(context, 8), dp(context, 5), dp(context, 8), dp(context, 5))
                background = roundBox(context, palette.card, 8, palette.tealBorder, 1)
                setOnClickListener {
                    openReminderDialog(selectedDateKey, todayKey, palette, rem) {
                        renderContent(root, palette, place, tzId, todayKey)
                    }
                }
            }
            remCard.addView(editBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(context, 5)
            })

            val delBtn = makeLabel(context, AppLocale.tr(ar, "Remove", "حذف"), 13.5f, Color.parseColor("#BE123C"), bold = true).apply {
                setPadding(dp(context, 8), dp(context, 5), dp(context, 8), dp(context, 5))
                background = roundBox(context, palette.card, 8, palette.border, 1)
                setOnClickListener {
                    removeReminderById(rem.id)
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }
            remCard.addView(delBtn)
            selBox.addView(remCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 8)
            })
        }

        val selEvents = filteredMap[selectedDateKey].orEmpty()
        if (selEvents.isEmpty() && selReminders.isEmpty() && !selIsRamadan) {
            selBox.addView(makeLabel(
                context,
                AppLocale.tr(ar, "No events or fasting pinned", "لا توجد مناسبات أو صيام مثبّت"),
                14f,
                palette.mutedText
            ).apply { setPadding(0, dp(context, 6), 0, 0) })
        } else {
            for (ev in selEvents) {
                val evCat = if (ev.isVacation) "vacation" else "festival"
                val locEvName = AppLocale.trHolidayTitle(ev.name, ar)
                val existingPinned = selReminders.firstOrNull {
                    it.category == evCat && (it.title.equals(ev.name, ignoreCase = true) || it.title.equals(locEvName, ignoreCase = true))
                }
                val isEvPast = (ev.dateKey < todayKey)
                val evCard = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                    background = roundBox(context, palette.card, 10, palette.border, 1)
                }
                evCard.addView(makeLabel(context, locEvName, 15.5f, palette.text, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 6) }
                })
                val badgeBg = if (ev.isVacation) {
                    if (palette.dark) Color.argb(60, 16, 185, 129) else Color.argb(34, 5, 150, 105)
                } else {
                    if (palette.dark) Color.argb(60, 245, 158, 11) else Color.argb(38, 245, 158, 11)
                }
                val badgeFg = if (ev.isVacation) {
                    if (palette.dark) Color.parseColor("#A7F3D0") else Color.parseColor("#065F46")
                } else {
                    if (palette.dark) Color.parseColor("#FDE68A") else Color.parseColor("#92400E")
                }
                evCard.addView(makeLabel(context, if (ev.isVacation) AppLocale.tr(ar, "Vacation", "إجازة") else AppLocale.tr(ar, "Festival", "عيد"), 13.5f, badgeFg, bold = true, maxFontScale = 1.2f).apply {
                    setPadding(dp(context, 7), dp(context, 4), dp(context, 7), dp(context, 4))
                    background = roundBox(context, badgeBg, 8)
                })
                if (existingPinned != null) {
                    val evEditChip = makeLabel(context, AppLocale.tr(ar, "Edit", "تعديل"), 13.5f, palette.tealText, bold = true, maxFontScale = 1.2f).apply {
                        setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
                        background = roundBox(context, palette.cardAlt, 8, palette.tealBorder, 1)
                        setOnClickListener {
                            openReminderDialog(ev.dateKey, todayKey, palette, existingPinned) {
                                renderContent(root, palette, place, tzId, todayKey)
                            }
                        }
                    }
                    evCard.addView(evEditChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = dp(context, 6)
                    })
                }
                val pinChip = makeLabel(
                    context,
                    if (existingPinned != null) AppLocale.tr(ar, "Pinned", "مثبّت") else AppLocale.tr(ar, "Pin", "تثبيت"),
                    13.5f,
                    if (existingPinned != null) Color.WHITE else palette.text,
                    bold = true,
                    maxFontScale = 1.2f
                ).apply {
                    alpha = if (existingPinned == null && isEvPast) 0.5f else 1f
                    setPadding(dp(context, 9), dp(context, 4), dp(context, 9), dp(context, 4))
                    background = roundBox(
                        context,
                        if (existingPinned != null) palette.teal else palette.cardAlt,
                        8,
                        if (existingPinned != null) palette.teal else palette.border,
                        1
                    )
                    setOnClickListener {
                        if (existingPinned != null) {
                            removeReminderById(existingPinned.id)
                            renderContent(root, palette, place, tzId, todayKey)
                        } else if (isEvPast) {
                            Toast.makeText(context, AppLocale.tr(ar, "Cannot pin past dates", "لا يمكن التثبيت في تواريخ ماضية"), Toast.LENGTH_SHORT).show()
                        } else {
                            addReminder(ev.dateKey, evCat, locEvName)
                            renderContent(root, palette, place, tzId, todayKey)
                        }
                    }
                }
                evCard.addView(pinChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(context, 6)
                })
                selBox.addView(evCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 8)
                })
            }
        }
        card.addView(selBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 10)
        })
        root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        if (!apiHolidaysCache.containsKey(cacheKey)) {
            thread(start = true) {
                val live = NativeHolidays.fetchPublicHolidaysIfOnline(cc, viewYear) ?: emptyList()
                apiHolidaysCache[cacheKey] = live
                if (live.isNotEmpty()) {
                    root.post { renderContent(root, palette, place, tzId, todayKey) }
                }
            }
        }
    }
}

class HolidaysFestivalsListController(
    private val context: Context,
    private val onClose: () -> Unit
) {
    private val monthShort = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
    private val monthShortAr = arrayOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
    private var categoryFilter = "all" // all | vacations | festivals
    private var isSyncing = false

    private fun readPinnedReminders(): MutableList<PinnedReminder> {
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = prefs.getString("pinned_reminders_json", null) ?: return ArrayList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return ArrayList()
        val list = ArrayList<PinnedReminder>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            val dk = o.optString("dateKey", "")
            val cat = o.optString("category", "custom")
            val title = o.optString("title", "").trim()
            val customTimes = ArrayList<String>()
            o.optJSONArray("customTimes")?.let { ctArr ->
                for (k in 0 until ctArr.length()) {
                    val t = ctArr.optString(k, "").trim()
                    if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && !customTimes.contains(t)) {
                        customTimes.add(t)
                    }
                }
            }
            val customSlots = ArrayList<ReminderSlot>()
            o.optJSONArray("customSlots")?.let { csArr ->
                for (k in 0 until csArr.length()) {
                    val so = csArr.optJSONObject(k) ?: continue
                    val t = so.optString("time", "").trim()
                    if (t.matches(Regex("^[0-9]{2}:[0-9]{2}$")) && customSlots.none { it.time == t }) {
                        customSlots.add(ReminderSlot(t, enforceMaxWords(so.optString("note", ""), 5)))
                    }
                }
            }
            if (customSlots.isEmpty() && customTimes.isNotEmpty()) {
                for (t in customTimes) customSlots.add(ReminderSlot(t, ""))
            }
            val finalTimes = if (customSlots.isNotEmpty()) customSlots.map { it.time } else customTimes
            val customToneSel = o.optString("customToneSel", "default").ifEmpty { "default" }
            val customToneUri = o.optString("customToneUri", "")
            val customToneName = o.optString("customToneName", "")
            val customDayOffset = o.optString("customDayOffset", "global").let {
                if (it == "day_before" || it == "same_day") it else "global"
            }
            val customCustomized = o.optBoolean("customCustomized", false)
            val suhoorEnabled = o.optBoolean("suhoorEnabled", true)
            val suhoorOffsetMin = o.optInt("suhoorOffsetMin", -1)
            val nightPrayerEnabled = o.optBoolean("nightPrayerEnabled", true)
            val nightPrayerTime = o.optString("nightPrayerTime", "").trim()
            val fastingRemEnabled = o.optBoolean("fastingRemEnabled", true)
            val fastingRemTime = o.optString("fastingRemTime", "").trim()
            if (id.isNotEmpty() && dk.length == 10 && title.isNotEmpty()) {
                list.add(
                    PinnedReminder(
                        id = id,
                        dateKey = dk,
                        category = cat,
                        title = title,
                        customTimes = finalTimes.take(3),
                        customToneSel = customToneSel,
                        customToneUri = customToneUri,
                        customToneName = customToneName,
                        customSlots = customSlots.take(3),
                        customDayOffset = customDayOffset,
                        customCustomized = customCustomized,
                        suhoorEnabled = suhoorEnabled,
                        suhoorOffsetMin = suhoorOffsetMin,
                        nightPrayerEnabled = nightPrayerEnabled,
                        nightPrayerTime = nightPrayerTime,
                        fastingRemEnabled = fastingRemEnabled,
                        fastingRemTime = fastingRemTime
                    )
                )
            }
        }
        return list
    }

    private fun savePinnedReminders(list: List<PinnedReminder>) {
        val arr = JSONArray()
        for (r in list) {
            val slotsToSave = (if (r.customSlots.isNotEmpty()) r.customSlots else r.customTimes.map { ReminderSlot(it, "") }).take(3)
            val ctArr = JSONArray()
            val csArr = JSONArray()
            for (s in slotsToSave) {
                ctArr.put(s.time)
                csArr.put(JSONObject().put("time", s.time).put("note", enforceMaxWords(s.note, 5)))
            }
            val obj = JSONObject()
                .put("id", r.id)
                .put("dateKey", r.dateKey)
                .put("category", r.category)
                .put("title", r.title)
            if (ctArr.length() > 0) obj.put("customTimes", ctArr)
            if (r.customCustomized || csArr.length() > 0) obj.put("customSlots", csArr)
            if (r.customCustomized) obj.put("customCustomized", true)
            if (r.customDayOffset != "global") obj.put("customDayOffset", r.customDayOffset)
            if (r.customToneSel != "default") obj.put("customToneSel", r.customToneSel)
            if (r.customToneUri.isNotEmpty()) obj.put("customToneUri", r.customToneUri)
            if (r.customToneName.isNotEmpty()) obj.put("customToneName", r.customToneName)
            if (r.category == "fasting") {
                obj.put("suhoorEnabled", r.suhoorEnabled)
                if (r.suhoorOffsetMin in listOf(60, 90, 120)) obj.put("suhoorOffsetMin", r.suhoorOffsetMin)
                obj.put("nightPrayerEnabled", r.nightPrayerEnabled)
                if (r.nightPrayerTime.isNotEmpty()) obj.put("nightPrayerTime", r.nightPrayerTime)
                obj.put("fastingRemEnabled", r.fastingRemEnabled)
                if (r.fastingRemTime.isNotEmpty()) obj.put("fastingRemTime", r.fastingRemTime)
            }
            arr.put(obj)
        }
        context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .edit().putString("pinned_reminders_json", arr.toString()).commit()
        AlarmScheduler.scheduleNextReminder(context)
    }

    private fun pruneSentKeysForIds(removedIds: Set<String>) {
        if (removedIds.isEmpty()) return
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val raw = prefs.getString("sent_reminder_keys_json", null) ?: return
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val k = arr.optString(i, "")
            val matchesRemoved = removedIds.any { id -> k.startsWith("rem:" + id + ":") || k.startsWith("fast:" + id + ":") }
            if (!matchesRemoved && k.isNotEmpty()) kept.put(k)
        }
        prefs.edit().putString("sent_reminder_keys_json", kept.toString()).commit()
    }

    private fun checkAlarmScheduleFeedback() {
        val ar = AppLocale.isAr(context)
        val scheduled = AlexandriaSchedule.nextReminderTarget(context, SntpSync.exactInternetNowMs(context))
        val msg = if (scheduled != null) {
            AppLocale.tr(ar, "Reminder alarm scheduled", "تمت جدولة منبه التذكير")
        } else {
            AppLocale.tr(ar, "No upcoming reminder alarm slots", "لا توجد مواعيد قادمة لمنبه التذكير")
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    fun createView(palette: AppPalette, nowMs: Long, place: String, tzId: String): View {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId.ifEmpty { "Africa/Cairo" })
        }
        val todayKey = fmt.format(Date(nowMs))
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 12))
        }
        renderList(root, palette, place, tzId, todayKey)
        return root
    }

    private fun renderList(
        root: LinearLayout,
        palette: AppPalette,
        place: String,
        tzId: String,
        todayKey: String
    ) {
        root.removeAllViews()
        AlexandriaSchedule.cleanupExpiredReminders(context, SntpSync.exactInternetNowMs(context))
        val ar = AppLocale.isAr(context)
        root.layoutDirection = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val cc = NativeHolidays.countryCode(place, tzId)

        val tp = todayKey.split("-")
        val tYear = tp.getOrNull(0)?.toIntOrNull() ?: 2026
        val tMonth = tp.getOrNull(1)?.toIntOrNull() ?: 1
        val tDay = tp.getOrNull(2)?.toIntOrNull() ?: 1
        val startCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(tYear, tMonth - 1, tDay, 0, 0, 0)
        }
        val startMs = startCal.timeInMillis
        val endMs = startMs + 92L * 86_400_000L

        val combined = NativeHolidays.holidaysWithCache(context, cc, tYear) +
            if (tMonth >= 10) NativeHolidays.holidaysWithCache(context, cc, tYear + 1) else emptyList()
        val dedup = LinkedHashMap<String, HolidayItem>()
        for (item in combined) {
            dedup.putIfAbsent(item.dateKey + "|" + item.name.lowercase(Locale.US), item)
        }
        val upcoming = dedup.values.filter { item ->
            val ip = item.dateKey.split("-")
            if (ip.size != 3) return@filter false
            val ic = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear(); set(ip[0].toInt(), ip[1].toInt() - 1, ip[2].toInt(), 0, 0, 0)
            }
            val ims = ic.timeInMillis
            ims in startMs..endMs
        }.filter { item ->
            when (categoryFilter) {
                "vacations" -> item.isVacation
                "festivals" -> !item.isVacation
                else -> true
            }
        }.sortedWith(compareBy<HolidayItem> { it.dateKey }.thenBy { it.name })

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
            background = roundBox(context, palette.card, 16, palette.border, 1)
        }

        // Header Row 1: Back button on start + Refresh icon on end (no technical sync clutter)
        val topNav = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backChip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 10), 0, dp(context, 12), 0)
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            setOnClickListener { onClose() }
            addView(VectorIconView(context, if (ar) "arrow_right" else "arrow_left", palette.subText, 2f), LinearLayout.LayoutParams(dp(context, 15), dp(context, 15)).apply {
                marginEnd = dp(context, 5)
            })
            addView(makeLabel(context, AppLocale.tr(ar, "Back", "رجوع"), 15f, palette.text, bold = true))
        }
        topNav.addView(backChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 38)))
        topNav.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        val refreshBtn = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            alpha = if (isSyncing) 0.5f else 1f
            background = roundBox(context, palette.cardAlt, 10, palette.border, 1)
            setOnClickListener {
                if (!isSyncing) {
                    isSyncing = true
                    renderList(root, palette, place, tzId, todayKey)
                    thread(start = true) {
                        NativeHolidays.syncCalendarAndMoonNow(context, cc, todayKey, force = true)
                        root.post {
                            isSyncing = false
                            renderList(root, palette, place, tzId, todayKey)
                        }
                    }
                }
            }
            addView(VectorIconView(context, "refresh", palette.tealText, 2f), LinearLayout.LayoutParams(dp(context, 17), dp(context, 17)))
        }
        topNav.addView(refreshBtn, LinearLayout.LayoutParams(dp(context, 38), dp(context, 38)))
        card.addView(topNav)

        // Header Row 2: Sparkles + "Holiday and Festival" title + Country subtitle + clean non-overlapping "X upcoming" badge
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 12), 0, dp(context, 12))
        }
        val titleLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 8)
            }
        }
        val hLine = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hLine.addView(VectorIconView(context, "sparkles", palette.tealText, 2f), LinearLayout.LayoutParams(dp(context, 19), dp(context, 19)).apply {
            marginEnd = dp(context, 6)
        })
        hLine.addView(makeLabel(context, AppLocale.tr(ar, "Holiday and Festival", "العطلات والمناسبات"), 18.5f, palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleLeft.addView(hLine)
        titleLeft.addView(makeLabel(context, NativeHolidays.countryLabel(cc, ar) + " (" + cc + ")", 14f, palette.mutedText).apply {
            setPadding(0, dp(context, 3), 0, 0)
        })
        titleRow.addView(titleLeft)

        val upcomingBadge = makeLabel(
            context,
            AppLocale.tr(ar, upcoming.size.toString() + " upcoming", upcoming.size.toString() + " مناسبة قادمة"),
            13f,
            palette.tealText,
            bold = true,
            maxFontScale = 1.2f
        ).apply {
            setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6))
            background = roundBox(context, palette.tealSoft, 10, palette.tealBorder, 1)
        }
        titleRow.addView(upcomingBadge)
        card.addView(titleRow)
        card.addView(dividerLine(context, palette.borderLight, 0, 10))

        // 3-Tab Filter Strip: All | Vacations | Festivals
        val segTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            background = roundBox(context, palette.insetAlt, 12, palette.border, 1)
        }
        val filterOpts = listOf(
            "all" to AppLocale.tr(ar, "All", "الكل"),
            "vacations" to AppLocale.tr(ar, "Vacations", "إجازات"),
            "festivals" to AppLocale.tr(ar, "Festivals", "أعياد")
        )
        for ((fKey, fLabel) in filterOpts) {
            val active = (categoryFilter == fKey)
            val tabBtn = TextView(context).apply {
                text = fLabel
                textSize = 15f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (active) palette.tealHeading else palette.mutedText)
                setPadding(dp(context, 6), dp(context, 7), dp(context, 6), dp(context, 7))
                background = if (active) roundBox(context, palette.card, 9) else null
                setOnClickListener {
                    categoryFilter = fKey
                    renderList(root, palette, place, tzId, todayKey)
                }
            }
            segTrack.addView(tabBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        card.addView(segTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(context, 12)
        })

        val pinnedList = readPinnedReminders()
        val allTabPinned = upcoming.isNotEmpty() && upcoming.all { ev ->
            val evCat = if (ev.isVacation) "vacation" else "festival"
            val locTitle = AppLocale.trHolidayTitle(ev.name, ar)
            pinnedList.any {
                it.dateKey == ev.dateKey && it.category == evCat &&
                    (it.title.equals(ev.name, ignoreCase = true) || it.title.equals(locTitle, ignoreCase = true))
            }
        }
        val subHdrRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(context, 6))
        }
        subHdrRow.addView(makeLabel(
            context,
            AppLocale.tr(ar, "Holiday and Festival (Next 3 Months)", "العطلات والمناسبات (الـ ٣ أشهر القادمة)"),
            16f,
            palette.text,
            bold = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 8)
            }
        })
        if (upcoming.isNotEmpty()) {
            val pinAllBtn = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5))
                background = roundBox(
                    context,
                    if (allTabPinned) palette.cardAlt else palette.teal,
                    9,
                    if (allTabPinned) palette.border else palette.teal,
                    1
                )
                setOnClickListener {
                    val updatedPins = readPinnedReminders()
                    if (allTabPinned) {
                        val removedIds = HashSet<String>()
                        for (ev in upcoming) {
                            val evCat = if (ev.isVacation) "vacation" else "festival"
                            val locTitle = AppLocale.trHolidayTitle(ev.name, ar)
                            updatedPins.filter {
                                it.dateKey == ev.dateKey && it.category == evCat &&
                                    (it.title.equals(ev.name, ignoreCase = true) || it.title.equals(locTitle, ignoreCase = true))
                            }.forEach { removedIds.add(it.id) }
                        }
                        updatedPins.removeAll { removedIds.contains(it.id) }
                        pruneSentKeysForIds(removedIds)
                        savePinnedReminders(updatedPins)
                        Toast.makeText(context, AppLocale.tr(ar, "Unpinned all items", "تم إلغاء تثبيت الكل"), Toast.LENGTH_SHORT).show()
                    } else {
                        var idxAdd = 0
                        for (ev in upcoming) {
                            val evCat = if (ev.isVacation) "vacation" else "festival"
                            val locTitle = AppLocale.trHolidayTitle(ev.name, ar)
                            val already = updatedPins.any {
                                it.dateKey == ev.dateKey && it.category == evCat &&
                                    (it.title.equals(ev.name, ignoreCase = true) || it.title.equals(locTitle, ignoreCase = true))
                            }
                            if (!already) {
                                idxAdd += 1
                                val newId = System.currentTimeMillis().toString(36) + "-all-" + idxAdd
                                updatedPins.add(PinnedReminder(newId, ev.dateKey, evCat, locTitle))
                            }
                        }
                        savePinnedReminders(updatedPins)
                        Toast.makeText(context, AppLocale.tr(ar, "Pinned all items", "تم تثبيت الكل"), Toast.LENGTH_SHORT).show()
                    }
                    renderList(root, palette, place, tzId, todayKey)
                }
                addView(VectorIconView(context, "pin", if (allTabPinned) palette.text else Color.WHITE, 2f), LinearLayout.LayoutParams(dp(context, 13), dp(context, 13)).apply {
                    marginEnd = dp(context, 4)
                })
                addView(makeLabel(
                    context,
                    if (allTabPinned) AppLocale.tr(ar, "Unpin All", "إلغاء تثبيت الكل") else AppLocale.tr(ar, "Pin All", "تثبيت الكل"),
                    13.5f,
                    if (allTabPinned) palette.text else Color.WHITE,
                    bold = true,
                    maxFontScale = 1.2f
                ))
            }
            subHdrRow.addView(pinAllBtn)
        }
        card.addView(subHdrRow)

        if (upcoming.isEmpty()) {
            card.addView(makeLabel(
                context,
                AppLocale.tr(ar, "No upcoming holidays or festivals in the next 3 months.", "لا توجد عطلات أو مناسبات خلال الأشهر الثلاثة القادمة."),
                15f,
                palette.mutedText
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(context, 18), 0, dp(context, 14))
            })
        } else {
            val vacCellBg = if (palette.dark) Color.parseColor("#092A22") else Color.parseColor("#ECFDF5")
            val festCellBg = if (palette.dark) Color.parseColor("#2A1D09") else Color.parseColor("#FFFBEB")

            upcoming.forEachIndexed { idx, ev ->
                val ep = ev.dateKey.split("-")
                val yNum = ep[0].toInt()
                val mIdx = (ep[1].toInt() - 1).coerceIn(0, 11)
                val dNum = ep[2].toInt()
                val evCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    clear(); set(yNum, mIdx, dNum, 0, 0, 0)
                }
                val diffDays = ((evCal.timeInMillis - startMs) / 86_400_000L).toInt()
                val cdText = AppLocale.formatDaysCountdown(diffDays, ar)
                val hijri = NativeHolidays.hijriPartsForYmd(yNum, mIdx + 1, dNum, ar, cc)
                val prettyGreg = runCatching {
                    SimpleDateFormat(
                        if (ar || AppLocale.isArScript()) "EEE، d MMM yyyy" else "EEE, MMM d, yyyy",
                        if (ar) Locale("ar") else AppLocale.localeFor()
                    ).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(evCal.time)
                }.getOrDefault(ev.dateKey)

                val evCat = if (ev.isVacation) "vacation" else "festival"
                val locTitle = AppLocale.trHolidayTitle(ev.name, ar)
                val existingPin = pinnedList.firstOrNull {
                    it.dateKey == ev.dateKey && it.category == evCat &&
                        (it.title.equals(ev.name, ignoreCase = true) || it.title.equals(locTitle, ignoreCase = true))
                }

                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    setPadding(0, dp(context, 10), 0, dp(context, 10))
                }
                val badgeBg = if (ev.isVacation) vacCellBg else festCellBg
                val badgeBorder = if (ev.isVacation) {
                    if (palette.dark) Color.parseColor("#065F46") else Color.parseColor("#A7F3D0")
                } else palette.goldBorder
                val badgeFg = if (ev.isVacation) {
                    if (palette.dark) Color.parseColor("#A7F3D0") else Color.parseColor("#065F46")
                } else palette.goldText

                val dateSquare = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = roundBox(context, badgeBg, 10, badgeBorder, 1)
                    addView(makeLabel(context, AppLocale.formatMonthShort(mIdx, ar), 12f, badgeFg, bold = true, maxFontScale = 1.15f).apply { gravity = Gravity.CENTER })
                    addView(makeLabel(context, dNum.toString(), 15.5f, badgeFg, bold = true, maxFontScale = 1.15f).apply { gravity = Gravity.CENTER })
                }
                row.addView(dateSquare, LinearLayout.LayoutParams(dp(context, 46), dp(context, 46)).apply { marginEnd = dp(context, 10) })

                val midCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 8) }
                }
                val tagRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                tagRow.addView(makeLabel(context, cdText, 13.5f, palette.tealHeading, bold = true, maxFontScale = 1.2f).apply {
                    setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
                    background = roundBox(context, palette.tealSoft, 6)
                })
                val catBg = if (ev.isVacation) {
                    if (palette.dark) Color.argb(60, 16, 185, 129) else Color.argb(34, 5, 150, 105)
                } else {
                    if (palette.dark) Color.argb(60, 245, 158, 11) else Color.argb(38, 245, 158, 11)
                }
                tagRow.addView(makeLabel(context, AppLocale.trHolidayTitle(ev.category, ar), 13.5f, badgeFg, bold = true, maxFontScale = 1.2f).apply {
                    setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
                    background = roundBox(context, catBg, 6)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(context, 5)
                })
                midCol.addView(tagRow)

                midCol.addView(makeLabel(context, locTitle, 16f, palette.text, bold = true).apply {
                    setPadding(0, dp(context, 4), 0, dp(context, 2))
                })
                val locSub = AppLocale.trHolidaySubtitle(ev.name, ev.localName, ar)
                if (locSub.isNotEmpty() && locSub != locTitle) {
                    midCol.addView(makeLabel(context, locSub, 13.5f, palette.subText).apply {
                        setPadding(0, 0, 0, dp(context, 2))
                    })
                }
                midCol.addView(makeLabel(context, prettyGreg + " · " + hijri.label, 13.5f, palette.mutedText))
                row.addView(midCol)

                val pinChip = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 9), dp(context, 6), dp(context, 9), dp(context, 6))
                    background = roundBox(
                        context,
                        if (existingPin != null) palette.teal else palette.cardAlt,
                        9,
                        if (existingPin != null) palette.teal else palette.border,
                        1
                    )
                    setOnClickListener {
                        val updatedPins = readPinnedReminders()
                        if (existingPin != null) {
                            pruneSentKeysForIds(setOf(existingPin.id))
                            updatedPins.removeAll { it.id == existingPin.id }
                            savePinnedReminders(updatedPins)
                        } else {
                            val newId = System.currentTimeMillis().toString(36) + "-" + (updatedPins.size + 1)
                            updatedPins.add(PinnedReminder(newId, ev.dateKey, evCat, locTitle))
                            savePinnedReminders(updatedPins)
                            checkAlarmScheduleFeedback()
                        }
                        renderList(root, palette, place, tzId, todayKey)
                    }
                    addView(VectorIconView(context, "pin", if (existingPin != null) Color.WHITE else palette.text, 2f), LinearLayout.LayoutParams(dp(context, 13), dp(context, 13)).apply {
                        marginEnd = dp(context, 4)
                    })
                    addView(makeLabel(
                        context,
                        if (existingPin != null) AppLocale.tr(ar, "Pinned", "مثبّت") else AppLocale.tr(ar, "Pin", "تثبيت"),
                        13.5f,
                        if (existingPin != null) Color.WHITE else palette.text,
                        bold = true,
                        maxFontScale = 1.2f
                    ))
                }
                row.addView(pinChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 4)
                })
                card.addView(row)
                if (idx < upcoming.lastIndex) {
                    card.addView(dividerLine(context, palette.borderLight))
                }
            }
        }
        root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}

class QuranReaderController(
    private val activity: Activity,
    private val onClose: () -> Unit = {}
) {
    private val arDigits = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
    private var surahArray: JSONArray? = null
    private var juzArray: JSONArray? = null
    private var pagesArray: JSONArray? = null

    private val prefs = activity.getSharedPreferences("alex_quran_prefs", Context.MODE_PRIVATE)
    private var currentPage = (readStopSign()?.first ?: prefs.getInt("last_page", 1)).coerceIn(1, 604)
    private var zoomScale = prefs.getFloat("zoom_scale", 1.0f).coerceIn(0.75f, 2.8f)
    private var paperTheme = prefs.getString("paper_theme", "cream") ?: "cream" // cream | sepia | night
    private var isLandscape = true
    private var selectedAyahKey: String? = null

    private val amiriRegularTypeface: Typeface by lazy {
        runCatching { Typeface.createFromAsset(activity.assets, "fonts/amiri_regular.ttf") }.getOrElse { Typeface.create(Typeface.SERIF, Typeface.NORMAL) }
    }
    private val amiriBoldTypeface: Typeface by lazy {
        runCatching { Typeface.createFromAsset(activity.assets, "fonts/amiri_bold.ttf") }.getOrElse { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    }

    private var surahTitleHeaderTv: TextView? = null
    private var subtitleHeaderTv: TextView? = null
    private var mushafCard: LinearLayout? = null
    private var metaJuzTv: TextView? = null
    private var metaSurahTv: TextView? = null
    private var metaStopChip: TextView? = null
    private var metaPageTv: TextView? = null
    private var metaDividerView: View? = null
    private var metaBmIcon: VectorIconView? = null
    private var surahsContainer: LinearLayout? = null
    private var footerPageInput: EditText? = null
    private var footerPctTv: TextView? = null
    private var prevFooterBtn: LinearLayout? = null
    private var nextFooterBtn: LinearLayout? = null
    private var stopToolbarBtn: LinearLayout? = null
    private var stopToolbarIcon: VectorIconView? = null
    private var stopToolbarLabel: TextView? = null
    private var goStopBtn: LinearLayout? = null
    private var goStopLabel: TextView? = null
    private var zoomLabelTv: TextView? = null
    private var themeBtns = HashMap<String, TextView>()
    private var progressBar: ProgressBar? = null
    private var topHeaderView: LinearLayout? = null
    private var headerDividerView: View? = null
    private var paperStageView: LinearLayout? = null
    private var footerView: LinearLayout? = null
    private var readerToastTv: TextView? = null
    private var cardFillColor = Color.parseColor("#FFFDF7")
    private var cardBorderColor = Color.argb(95, 217, 119, 6)
    private var ayahTvList = ArrayList<TextView>()
    private var barsVisible = true
    private var hasShownFadeHint = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private val autoFadeRunnable = Runnable { setBarsVisible(false) }
    private val hideToastRunnable = Runnable {
        readerToastTv?.apply {
            animate().cancel()
            animate().alpha(0f).setDuration(220L).withEndAction { visibility = View.GONE }.start()
        }
    }
    private var activePinchDetector: ScaleGestureDetector? = null
    private var activeTapDetector: GestureDetector? = null
    private var activePaperScroll: ScrollView? = null

    private fun showReaderNotice(msg: String) {
        val tv = readerToastTv ?: return
        uiHandler.removeCallbacks(hideToastRunnable)
        tv.text = msg
        tv.visibility = View.VISIBLE
        tv.alpha = 0f
        tv.animate().cancel()
        tv.animate().alpha(1f).setDuration(180L).start()
        uiHandler.postDelayed(hideToastRunnable, 2200L)
    }

    private fun scheduleAutoFade() {
        uiHandler.removeCallbacks(autoFadeRunnable)
        uiHandler.postDelayed(autoFadeRunnable, 10000L)
    }

    private fun setBarsVisible(visible: Boolean) {
        barsVisible = visible
        uiHandler.removeCallbacks(autoFadeRunnable)
        if (visible) {
            topHeaderView?.apply {
                animate().cancel()
                visibility = View.VISIBLE
                alpha = 0f
                animate().alpha(1f).setDuration(220L).start()
            }
            headerDividerView?.visibility = View.VISIBLE
            progressBar?.visibility = View.VISIBLE
            footerView?.apply {
                animate().cancel()
                visibility = View.VISIBLE
                alpha = 0f
                animate().alpha(1f).setDuration(220L).start()
            }
            paperStageView?.setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
            mushafCard?.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 14))
            mushafCard?.background = roundBox(activity, cardFillColor, 14, cardBorderColor, 2)
            scheduleAutoFade()
        } else {
            if (!hasShownFadeHint) {
                hasShownFadeHint = true
                val ar = AppLocale.isAr(activity)
                showReaderNotice(AppLocale.tr(ar, "Tap page for controls · Swipe to turn", "المس الصفحة للأدوات · اسحب لتقليب الصفحات"))
            }
            topHeaderView?.apply {
                animate().cancel()
                animate().alpha(0f).setDuration(260L).withEndAction {
                    if (!barsVisible) visibility = View.GONE
                }.start()
            }
            headerDividerView?.visibility = View.GONE
            progressBar?.visibility = View.GONE
            footerView?.apply {
                animate().cancel()
                animate().alpha(0f).setDuration(260L).withEndAction {
                    if (!barsVisible) visibility = View.GONE
                }.start()
            }
            paperStageView?.setPadding(dp(activity, 2), dp(activity, 2), dp(activity, 2), dp(activity, 2))
            mushafCard?.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 12))
            mushafCard?.background = roundBox(activity, cardFillColor, 0, cardBorderColor, 0)
        }
    }

    private fun normArabicSearch(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                in '\u064B'..'\u065F', '\u0670', '\u0640' -> Unit
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ة' -> sb.append('ه')
                'ى' -> sb.append('ي')
                else -> sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString().trim()
    }

    private fun toArabicNum(n: Int): String =
        n.toString().map { c -> if (c in '0'..'9') arDigits[c - '0'] else c }.joinToString("")

    private fun ensureLoaded() {
        if (pagesArray != null) return
        runCatching {
            val rawStream: InputStream = listOf("quran.dat", "quran", "quran.gz")
                .firstNotNullOfOrNull { name -> runCatching { activity.assets.open(name) }.getOrNull() }
                ?: return
            val buffered = BufferedInputStream(rawStream, 8192)
            buffered.mark(4)
            val b0 = buffered.read()
            val b1 = buffered.read()
            buffered.reset()
            val textStream: InputStream = if (b0 == 0x1F && b1 == 0x8B) {
                GZIPInputStream(buffered)
            } else {
                buffered
            }
            textStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val obj = JSONObject(reader.readText())
                surahArray = obj.getJSONArray("s")
                juzArray = obj.getJSONArray("j")
                pagesArray = obj.getJSONArray("p")
            }
        }
    }

    private var activeHighlightColor: String = prefs.getString("active_hl_color", "green") ?: "green"
    private val highlightedAyahs = HashMap<String, String>().apply {
        val raw = prefs.getString("highlights_json", null)
        if (!raw.isNullOrEmpty()) {
            runCatching {
                val o = JSONObject(raw)
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = o.optString(k, "")
                    if (v.isNotEmpty()) put(k, v)
                }
            }
        }
    }
    private val highlightSwatches = listOf(
        "green" to "#10B981",
        "yellow" to "#F59E0B",
        "blue" to "#0EA5E9",
        "pink" to "#F43F5E",
        "purple" to "#A855F7"
    )
    private val hlBtns = HashMap<String, View>()

    private fun saveHighlights() {
        val o = JSONObject()
        for ((k, v) in highlightedAyahs) o.put(k, v)
        prefs.edit().putString("highlights_json", o.toString()).apply()
    }

    private fun ayahHighlightColor(s: Int, a: Int): String? = highlightedAyahs["$s:$a"]
    private fun toggleAyahHighlight(s: Int, a: Int) {
        val k = "$s:$a"
        selectedAyahKey = if (selectedAyahKey == k) null else k
        val existed = highlightedAyahs.containsKey(k)
        highlightedAyahs.clear()
        if (!existed) {
            highlightedAyahs[k] = activeHighlightColor
        }
        saveHighlights()
        renderPage(currentPage)
        if (existed) {
            showReaderNotice(AppLocale.tr(AppLocale.isAr(activity), "Highlight removed", "تمت إزالة التظليل"))
        }
    }

    private fun readStopSign(): Triple<Int, Int, Int>? {
        val p = prefs.getInt("stop_page", -1)
        val s = prefs.getInt("stop_surah", -1)
        val a = prefs.getInt("stop_ayah", -1)
        return if (p in 1..604 && s >= 1 && a >= 1) Triple(p, s, a) else null
    }

    private fun saveStopSign(page: Int, surah: Int, ayah: Int) {
        prefs.edit()
            .putInt("stop_page", page)
            .putInt("stop_surah", surah)
            .putInt("stop_ayah", ayah)
            .apply()
        renderPage(currentPage)
        val ar = AppLocale.isAr(activity)
        showReaderNotice(AppLocale.tr(ar, "Stop Sign: Ayah " + ayah, "علامة الوقف: آية " + toArabicNum(ayah)))
    }

    private fun readBookmarks(): MutableList<Int> {
        val raw = prefs.getString("bookmarks_csv", "") ?: ""
        return raw.split(",").mapNotNull { it.toIntOrNull() }.filter { it in 1..604 }.distinct().sorted().toMutableList()
    }

    private fun saveBookmarks(list: List<Int>) {
        prefs.edit().putString("bookmarks_csv", list.sorted().distinct().joinToString(",")).apply()
    }

    fun createView(palette: AppPalette): View {
        ensureLoaded()
        barsVisible = true
        isLandscape = (activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val ar = AppLocale.isAr(activity)
        val arScript = ar || AppLocale.isArScript()

        val darkHeader = Color.parseColor("#0F172A")
        val darkStage = Color.parseColor("#020617")
        val darkBtn = Color.parseColor("#1E293B")
        val darkBorder = Color.parseColor("#334155")
        val slateBorder = Color.parseColor("#1E293B")
        val tealSolid = Color.parseColor("#0F766E")
        val tealAccent = Color.parseColor("#2DD4BF")

        val dirMode = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val readerShell = FrameLayout(activity).apply {
            layoutDirection = dirMode
            setBackgroundColor(darkStage)
        }

        val studioRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = dirMode
            setBackgroundColor(darkStage)
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    scheduleAutoFade()
                }
                override fun onViewDetachedFromWindow(v: View) {
                    uiHandler.removeCallbacksAndMessages(null)
                }
            })
        }

        // Auto-Fading Top Header for Quran Reader
        val topHeader = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = dirMode
            setBackgroundColor(darkHeader)
            setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8))
            setOnClickListener { scheduleAutoFade() }
        }.also { topHeaderView = it }

        val brandLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bookBox = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            background = roundBox(activity, Color.parseColor("#113438"), 10, Color.parseColor("#115E59"), 1)
            addView(VectorIconView(activity, "book", tealAccent, 2f), LinearLayout.LayoutParams(dp(activity, 17), dp(activity, 17)))
        }
        brandLine.addView(bookBox, LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)).apply { marginEnd = dp(activity, 8) })

        val hCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hTitleRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hTitleRow.addView(makeLabel(activity, AppLocale.tr(ar, "Noble Quran", "القرآن الكريم"), 16f, Color.WHITE, bold = true).apply {
            setPadding(dp(activity, 4), 0, dp(activity, 6), 0)
        })
        val sBadge = makeLabel(activity, if (arScript) "الفاتحة" else "Al-Fatihah · الفاتحة", 14f, Color.parseColor("#5EEAD4"), bold = true, maxFontScale = 1.15f).apply {
            setPadding(dp(activity, 7), dp(activity, 2), dp(activity, 7), dp(activity, 2))
            background = roundBox(activity, Color.parseColor("#0B2E2B"), 8, Color.parseColor("#115E59"), 1)
        }.also { surahTitleHeaderTv = it }
        hTitleRow.addView(sBadge)
        hCol.addView(hTitleRow)
        val subTv = makeLabel(activity, AppLocale.formatQuranSub(1, 1, ar), 14f, Color.parseColor("#94A3B8"), maxFontScale = 1.15f).also { subtitleHeaderTv = it }
        hCol.addView(subTv)
        brandLine.addView(hCol)

        val closePill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 10), 0, dp(activity, 10), 0)
            background = roundBox(activity, tealSolid, 10)
            setOnClickListener {
                if (isLandscape) {
                    isLandscape = false
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                onClose()
            }
            addView(VectorIconView(activity, "close", Color.WHITE, 2.2f), LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { marginEnd = dp(activity, 4) })
            addView(makeLabel(activity, AppLocale.tr(ar, "Close", "إغلاق"), 14f, Color.WHITE, bold = true))
        }
        brandLine.addView(closePill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 36)))
        topHeader.addView(brandLine)

        // Compact Scrollable Toolbar Row
        val ctrlScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(activity, 8), 0, 0)
            setOnTouchListener { _, _ -> scheduleAutoFade(); false }
        }
        val ctrlRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val indexBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10), 0, dp(activity, 10), 0)
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnClickListener { scheduleAutoFade(); openIndexDialog(palette) }
            addView(VectorIconView(activity, "list", tealAccent, 2f), LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { marginEnd = dp(activity, 5) })
            addView(makeLabel(activity, AppLocale.tr(ar, "Index", "الفهرس"), 14.5f, Color.WHITE, bold = true))
        }
        ctrlRow.addView(indexBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { marginEnd = dp(activity, 6) })

        val sIcon = VectorIconView(activity, "bookmark", Color.parseColor("#FBBF24"), 2f).also { stopToolbarIcon = it }
        val sLbl = makeLabel(activity, AppLocale.tr(ar, "Stop Sign", "علامة الوقف"), 14.5f, Color.WHITE, bold = true).also { stopToolbarLabel = it }
        val stopBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10), 0, dp(activity, 10), 0)
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnClickListener {
                val arr = pagesArray ?: return@setOnClickListener
                val pObj = arr.optJSONArray(currentPage - 1) ?: return@setOnClickListener
                val runs = pObj.optJSONArray(1)
                val first = runs?.optJSONArray(0)
                val sNum = first?.optInt(0, 1) ?: 1
                val aNum = first?.optInt(1, 1) ?: 1
                val existing = readStopSign()
                if (existing != null && existing.first == currentPage) {
                    prefs.edit().remove("stop_page").remove("stop_surah").remove("stop_ayah").apply()
                    renderPage(currentPage)
                    showReaderNotice(AppLocale.tr(ar, "Stop Sign cleared", "تم مسح علامة التوقف"))
                } else {
                    saveStopSign(currentPage, sNum, aNum)
                }
                scheduleAutoFade()
            }
            addView(sIcon, LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { marginEnd = dp(activity, 5) })
            addView(sLbl)
        }.also { stopToolbarBtn = it }
        ctrlRow.addView(stopBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { marginEnd = dp(activity, 6) })

        val gsLbl = makeLabel(activity, AppLocale.tr(ar, "Go p.1", "انتقال ص 1"), 14.5f, Color.parseColor("#FDE68A"), bold = true).also { goStopLabel = it }
        val gsBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(activity, 9), 0, dp(activity, 9), 0)
            background = roundBox(activity, Color.parseColor("#2A1D09"), 10, Color.parseColor("#D97706"), 1)
            setOnClickListener { readStopSign()?.let { goToPage(it.first) }; scheduleAutoFade() }
            addView(VectorIconView(activity, "bookmark_filled", Color.parseColor("#FBBF24"), 2f), LinearLayout.LayoutParams(dp(activity, 13), dp(activity, 13)).apply { marginEnd = dp(activity, 4) })
            addView(gsLbl)
        }.also { goStopBtn = it }
        ctrlRow.addView(gsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { marginEnd = dp(activity, 6) })

        val themeTrack = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 3), dp(activity, 3), dp(activity, 3), dp(activity, 3))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
        }
        themeBtns.clear()
        val themeOpts = listOf(
            "cream" to AppLocale.tr(ar, "Cream", "كريمي"),
            "sepia" to AppLocale.tr(ar, "Sepia", "ورقي"),
            "night" to AppLocale.tr(ar, "Night", "ليلي")
        )
        for ((tKey, tName) in themeOpts) {
            val tb = makeLabel(activity, tName, 14.5f, Color.WHITE, bold = true).apply {
                setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
                setOnClickListener {
                    paperTheme = tKey
                    prefs.edit().putString("paper_theme", paperTheme).apply()
                    renderPage(currentPage)
                    scheduleAutoFade()
                }
            }
            themeBtns[tKey] = tb
            themeTrack.addView(tb)
        }
        ctrlRow.addView(themeTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { marginEnd = dp(activity, 6) })

        val zoomPill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 4), dp(activity, 2), dp(activity, 4), dp(activity, 2))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
        }
        val zOut = makeLabel(activity, "A-", 14.5f, Color.parseColor("#CBD5E1"), bold = true).apply {
            setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
            setOnClickListener {
                zoomScale = (zoomScale - 0.15f).coerceAtLeast(0.75f)
                prefs.edit().putFloat("zoom_scale", zoomScale).apply()
                renderPage(currentPage)
                scheduleAutoFade()
            }
        }
        val zLbl = makeLabel(activity, "100%", 13.5f, tealAccent, bold = true, mono = true).apply {
            setPadding(dp(activity, 4), 0, dp(activity, 4), 0)
        }.also { zoomLabelTv = it }
        val zIn = makeLabel(activity, "A+", 14.5f, Color.parseColor("#CBD5E1"), bold = true).apply {
            setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
            setOnClickListener {
                zoomScale = (zoomScale + 0.15f).coerceAtMost(2.8f)
                prefs.edit().putFloat("zoom_scale", zoomScale).apply()
                renderPage(currentPage)
                scheduleAutoFade()
            }
        }
        zoomPill.addView(zOut)
        zoomPill.addView(zLbl)
        zoomPill.addView(zIn)
        ctrlRow.addView(zoomPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { marginEnd = dp(activity, 6) })

        val hlTrack = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 7), dp(activity, 4), dp(activity, 7), dp(activity, 4))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
        }
        hlBtns.clear()
        hlTrack.addView(
            VectorIconView(activity, "pen", Color.parseColor("#CBD5E1"), 2f),
            LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { marginEnd = dp(activity, 6) }
        )
        val hlTitles = mapOf(
            "green" to ("Green" to "أخضر"),
            "yellow" to ("Yellow" to "أصفر"),
            "blue" to ("Blue" to "أزرق"),
            "pink" to ("Pink" to "وردي"),
            "purple" to ("Purple" to "بنفسجي")
        )
        for ((cId, hex) in highlightSwatches) {
            val hlPair = hlTitles[cId] ?: ("Green" to "أخضر")
            val dot = View(activity).apply {
                contentDescription = AppLocale.tr(ar, hlPair.first, hlPair.second)
                setOnClickListener {
                    activeHighlightColor = cId
                    prefs.edit().putString("active_hl_color", cId).apply()
                    renderPage(currentPage)
                    scheduleAutoFade()
                }
            }
            hlBtns[cId] = dot
            hlTrack.addView(dot, LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20)).apply {
                marginEnd = dp(activity, 4)
            })
        }
        ctrlRow.addView(hlTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { marginEnd = dp(activity, 6) })

        val landLbl = makeLabel(
            activity,
            if (isLandscape) AppLocale.tr(ar, "Portrait", "عمودي") else AppLocale.tr(ar, "Rotate", "تدوير"),
            14.5f,
            Color.parseColor("#5EEAD4"),
            bold = true
        )
        val landBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 9), 0, dp(activity, 9), 0)
            background = roundBox(activity, Color.parseColor("#0B2E2B"), 10, Color.parseColor("#0F766E"), 1)
            setOnClickListener {
                isLandscape = !isLandscape
                landLbl.text = if (isLandscape) AppLocale.tr(ar, "Portrait", "عمودي") else AppLocale.tr(ar, "Rotate", "تدوير")
                activity.requestedOrientation = if (isLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                scheduleAutoFade()
            }
            addView(VectorIconView(activity, "maximize", tealAccent, 2f), LinearLayout.LayoutParams(dp(activity, 13), dp(activity, 13)).apply { marginEnd = dp(activity, 4) })
            addView(landLbl)
        }
        ctrlRow.addView(landBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)))

        ctrlScroll.addView(ctrlRow)
        topHeader.addView(ctrlScroll)
        studioRoot.addView(topHeader, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val hDiv = dividerLine(activity, slateBorder).also { headerDividerView = it }
        studioRoot.addView(hDiv)

        // Mushaf Paper Stage
        val paperStage = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setClipToPadding(false)
            clipChildren = false
            setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
        }.also { paperStageView = it }
        val mCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setClipToPadding(false)
            clipChildren = false
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 14))
        }.also { mushafCard = it }

        // Metadata Top Row inside Paper Card (tap toggles immersive bars)
        val metaRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(activity, 8))
            setOnClickListener { setBarsVisible(!barsVisible) }
        }
        val mJuz = makeLabel(activity, "الجزء ١", 14f, Color.parseColor("#78350F"), bold = true).also { metaJuzTv = it }
        val surahCenterWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val mSurah = makeLabel(activity, "سورة الفاتحة", 16f, Color.parseColor("#78350F"), bold = true).apply {
            gravity = Gravity.CENTER
        }.also { metaSurahTv = it }
        val stopChip = makeLabel(activity, AppLocale.trStopHere(ar), 13.5f, Color.WHITE, bold = true, maxFontScale = 1.15f).apply {
            visibility = View.GONE
            setPadding(dp(activity, 7), dp(activity, 2), dp(activity, 7), dp(activity, 2))
            background = roundBox(activity, Color.parseColor("#047857"), 8)
        }.also { metaStopChip = it }
        surahCenterWrap.addView(mSurah)
        surahCenterWrap.addView(stopChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(activity, 6)
        })
        val mPage = makeLabel(activity, "صفحة ١ (1)", 14f, Color.parseColor("#78350F"), bold = true, mono = true).apply {
            setPadding(dp(activity, 6), 0, dp(activity, 6), 0)
        }.also { metaPageTv = it }
        val bmBtn = VectorIconView(activity, "bookmark", Color.parseColor("#94A3B8"), 2f).apply {
            setOnClickListener {
                val list = readBookmarks()
                if (list.contains(currentPage)) list.remove(currentPage) else list.add(currentPage)
                saveBookmarks(list)
                renderPage(currentPage)
            }
        }.also { metaBmIcon = it }

        metaRow.addView(mJuz)
        metaRow.addView(surahCenterWrap)
        metaRow.addView(mPage)
        metaRow.addView(bmBtn, LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20)))
        mCard.addView(metaRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val mDiv = View(activity).apply {
            setBackgroundColor(Color.parseColor("#FDE68A"))
        }.also { metaDividerView = it }
        mCard.addView(mDiv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 2)).apply {
            bottomMargin = dp(activity, 12)
        })

        val sContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setClipToPadding(false)
            clipChildren = false
        }.also { surahsContainer = it }
        mCard.addView(sContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        paperStage.addView(mCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        lateinit var paperScrollRef: ScrollView
        val quranScaleDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomScale = (zoomScale * detector.scaleFactor).coerceIn(0.75f, 2.8f)
                val sp = 38f * zoomScale
                val effDp = if (!isLandscape && activity.resources.configuration.screenWidthDp < 520) (sp * 0.80f).coerceAtLeast(22f) else sp
                for (tv in ayahTvList) {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, effDp)
                }
                zoomLabelTv?.text = ((zoomScale * 100f).roundToInt()).toString() + "%"
                return true
            }
            override fun onScaleEnd(detector: ScaleGestureDetector) {
                prefs.edit().putFloat("zoom_scale", zoomScale).apply()
            }
        })
        val quranTapGesture = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                setBarsVisible(!barsVisible)
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > dp(activity, 72) && abs(dx) > abs(dy) * 1.4f) {
                    if (dx < 0) turnPage(1) else turnPage(-1)
                    return true
                }
                return false
            }
        })
        activePinchDetector = quranScaleDetector
        activeTapDetector = quranTapGesture

        val paperScroll = ScrollView(activity).apply {
            isFillViewport = true
            setClipToPadding(false)
            addView(paperStage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            setOnTouchListener { v, ev ->
                if (ev.pointerCount >= 2) {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                quranScaleDetector.onTouchEvent(ev)
                quranTapGesture.onTouchEvent(ev)
                quranScaleDetector.isInProgress
            }
        }.also { paperScrollRef = it }
        activePaperScroll = paperScrollRef
        studioRoot.addView(paperScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Khatmah Progress Bar
        val pBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 604
            progress = currentPage
            progressTintList = ColorStateList.valueOf(Color.parseColor("#14B8A6"))
            progressBackgroundTintList = ColorStateList.valueOf(slateBorder)
        }.also { progressBar = it }
        studioRoot.addView(pBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 4)))

        // Auto-Fading Bottom Footer Bar
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = dirMode
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(darkHeader)
            setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8))
            setOnClickListener { scheduleAutoFade() }
        }.also { footerView = it }
        val prevBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnClickListener { turnPage(-1); scheduleAutoFade() }
            addView(VectorIconView(activity, if (ar) "arrow_right" else "arrow_left", Color.WHITE, 2f), LinearLayout.LayoutParams(dp(activity, 15), dp(activity, 15)).apply { marginEnd = dp(activity, 5) })
            addView(makeLabel(activity, AppLocale.tr(ar, "Prev", "السابق"), 15f, Color.WHITE, bold = true))
        }.also { prevFooterBtn = it }

        val centerPg = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val pgInputBox = EditText(activity).apply {
            setText(currentPage.toString())
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            textDirection = View.TEXT_DIRECTION_LTR
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setSingleLine(true)
            setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnEditorActionListener { v, actionId, event ->
                val isDone = actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                    (event != null && event.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_DOWN)
                if (isDone) {
                    v.text.toString().trim().toIntOrNull()?.let { goToPage(it) }
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                    imm?.hideSoftInputFromWindow(v.windowToken, 0)
                    v.clearFocus()
                    scheduleAutoFade()
                    true
                } else {
                    false
                }
            }
        }.also { footerPageInput = it }
        val pctLabel = makeLabel(activity, " / 604", 14f, Color.parseColor("#94A3B8"), medium = true).also { footerPctTv = it }
        centerPg.addView(pgInputBox, LinearLayout.LayoutParams(dp(activity, 56), dp(activity, 34)))
        centerPg.addView(pctLabel)

        val nextBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnClickListener { turnPage(1); scheduleAutoFade() }
            addView(makeLabel(activity, AppLocale.tr(ar, "Next", "التالي"), 15f, Color.WHITE, bold = true))
            addView(VectorIconView(activity, if (ar) "arrow_left" else "arrow_right", Color.WHITE, 2f), LinearLayout.LayoutParams(dp(activity, 15), dp(activity, 15)).apply { marginStart = dp(activity, 5) })
        }.also { nextFooterBtn = it }

        footer.addView(prevBtn)
        footer.addView(centerPg)
        footer.addView(nextBtn)
        studioRoot.addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val toastPill = makeLabel(activity, "", 14f, Color.WHITE, bold = true).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            setPadding(dp(activity, 14), dp(activity, 8), dp(activity, 14), dp(activity, 8))
            background = roundBox(activity, darkHeader, 20, tealSolid, 1)
            elevation = dpf(activity, 6f)
        }.also { readerToastTv = it }
        readerShell.addView(studioRoot, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        readerShell.addView(toastPill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(activity, 62)
        })

        renderPage(currentPage)
        scheduleAutoFade()
        return readerShell
    }

    private fun TextView.rightPaddingCompat(px: Int) {
        setPadding(paddingLeft, paddingTop, px, paddingBottom)
    }

    private fun turnPage(delta: Int) = goToPage(currentPage + delta)

    fun goToPage(p: Int) {
        currentPage = p.coerceIn(1, 604)
        prefs.edit().putInt("last_page", currentPage).apply()
        renderPage(currentPage)
        activePaperScroll?.scrollTo(0, 0)
    }

    private fun renderPage(pageNum: Int) {
        val pArr = pagesArray ?: return
        val packed = pArr.optJSONArray(pageNum - 1) ?: return
        val juz = packed.optInt(0, 1)
        val runs = packed.optJSONArray(1) ?: JSONArray()

        // Theme color specs matching QuranReaderPanel.tsx lines 439-466
        val cardFill: Int
        val cardBorder: Int
        val metaColor: Int
        val metaBorder: Int
        val bannerFill: Int
        val bannerBorder: Int
        val bannerText: Int
        val bismColor: Int
        val ayahColor: Int
        val verseNumColor: Int
        val stopBgColor: Int

        when (paperTheme) {
            "sepia" -> {
                cardFill = Color.parseColor("#F4ECD8")
                cardBorder = Color.argb(95, 146, 64, 14)
                metaColor = Color.parseColor("#451A03")
                metaBorder = Color.argb(55, 146, 64, 14)
                bannerFill = Color.parseColor("#EBDFC2")
                bannerBorder = Color.argb(120, 180, 83, 9)
                bannerText = Color.parseColor("#451A03")
                bismColor = Color.parseColor("#042F2E")
                ayahColor = Color.parseColor("#2B2118")
                verseNumColor = Color.parseColor("#78350F")
                stopBgColor = Color.argb(65, 16, 185, 129)
            }
            "night" -> {
                cardFill = Color.parseColor("#0F172A")
                cardBorder = Color.argb(150, 15, 118, 110)
                metaColor = Color.parseColor("#FCD34D")
                metaBorder = Color.parseColor("#334155")
                bannerFill = Color.parseColor("#0B2E2B")
                bannerBorder = Color.argb(150, 13, 148, 136)
                bannerText = Color.parseColor("#FDE68A")
                bismColor = Color.parseColor("#5EEAD4")
                ayahColor = Color.parseColor("#FFFBEB")
                verseNumColor = Color.parseColor("#FCD34D")
                stopBgColor = Color.argb(90, 16, 185, 129)
            }
            else -> {
                cardFill = Color.parseColor("#FFFDF7")
                cardBorder = Color.argb(95, 217, 119, 6)
                metaColor = Color.parseColor("#78350F")
                metaBorder = Color.parseColor("#FDE68A")
                bannerFill = Color.parseColor("#FFFBEB")
                bannerBorder = Color.argb(130, 245, 158, 11)
                bannerText = Color.parseColor("#451A03")
                bismColor = Color.parseColor("#134E4A")
                ayahColor = Color.parseColor("#0F172A")
                verseNumColor = Color.parseColor("#92400E")
                stopBgColor = Color.argb(52, 16, 185, 129)
            }
        }

        // Update theme segmented tabs & highlighter color swatches
        for ((k, btn) in themeBtns) {
            val active = (k == paperTheme)
            btn.setTextColor(if (active) Color.WHITE else Color.parseColor("#CBD5E1"))
            btn.background = if (active) roundBox(activity, Color.parseColor("#0F766E"), 7) else null
        }
        for ((cId, hex) in highlightSwatches) {
            val v = hlBtns[cId] ?: continue
            val act = (cId == activeHighlightColor)
            v.background = circleBox(activity, Color.parseColor(hex), if (act) Color.WHITE else 0, if (act) 2 else 0)
        }

        cardFillColor = cardFill
        cardBorderColor = cardBorder
        zoomLabelTv?.text = ((zoomScale * 100f).roundToInt()).toString() + "%"
        val ayahFontSp = 48f * zoomScale
        val effectiveAyahDp = if (!isLandscape && activity.resources.configuration.screenWidthDp < 520) (ayahFontSp * 0.90f).coerceAtLeast(30f) else ayahFontSp

        mushafCard?.background = if (barsVisible) {
            roundBox(activity, cardFill, 14, cardBorder, 2)
        } else {
            roundBox(activity, cardFill, 0, cardBorder, 0)
        }
        metaDividerView?.setBackgroundColor(metaBorder)
        metaJuzTv?.setTextColor(metaColor)
        metaSurahTv?.setTextColor(metaColor)
        metaPageTv?.setTextColor(metaColor)

        val surahMap = HashMap<Int, JSONArray>()
        surahArray?.let { sa ->
            for (i in 0 until sa.length()) {
                val item = sa.optJSONArray(i) ?: continue
                surahMap[item.optInt(0)] = item
            }
        }

        val ar = AppLocale.isAr(activity)
        val arScript = ar || AppLocale.isArScript()
        val firstRun = runs.optJSONArray(0)
        val firstSurahNum = firstRun?.optInt(0, 1) ?: 1
        val firstSurah = surahMap[firstSurahNum]
        val sArName = firstSurah?.optString(1, "") ?: ""
        val sEnName = firstSurah?.optString(2, "Surah " + firstSurahNum) ?: ""

        surahTitleHeaderTv?.text = if (arScript && sArName.isNotEmpty()) {
            sArName
        } else if (sArName.isNotEmpty()) {
            "$sEnName · $sArName"
        } else {
            sEnName
        }
        subtitleHeaderTv?.text = AppLocale.formatQuranSub(pageNum, juz, ar)
        metaJuzTv?.text = "الجزء " + toArabicNum(juz)
        metaSurahTv?.text = sArName
        metaPageTv?.text = "صفحة " + toArabicNum(pageNum) + " (⁦" + pageNum + "⁩)"

        val isBm = readBookmarks().contains(pageNum)
        metaBmIcon?.setIcon(
            if (isBm) "bookmark_filled" else "bookmark",
            if (isBm) Color.parseColor("#F59E0B") else Color.argb(150, Color.red(metaColor), Color.green(metaColor), Color.blue(metaColor))
        )

        val pct = ((pageNum * 100f) / 604f).roundToInt()
        progressBar?.progress = pageNum
        footerPageInput?.setText(pageNum.toString())
        footerPctTv?.text = " / 604 (" + pct + "%)"
        prevFooterBtn?.alpha = if (pageNum <= 1) 0.45f else 1f
        nextFooterBtn?.alpha = if (pageNum >= 604) 0.45f else 1f

        val stopSign = readStopSign()
        val stopHere = (stopSign != null && stopSign.first == pageNum)
        metaStopChip?.apply {
            text = AppLocale.trStopHere(ar)
            visibility = if (stopHere) View.VISIBLE else View.GONE
        }
        if (stopHere) {
            stopToolbarLabel?.text = AppLocale.tr(ar, "Stop Sign Set", "تم تحديد الوقف")
            stopToolbarLabel?.setTextColor(Color.parseColor("#6EE7B7"))
            stopToolbarIcon?.setIcon("bookmark_filled", Color.parseColor("#34D399"))
            stopToolbarBtn?.background = roundBox(activity, Color.parseColor("#064E3B"), 10, Color.parseColor("#10B981"), 1)
        } else {
            stopToolbarLabel?.text = AppLocale.tr(ar, "Stop Sign", "علامة الوقف")
            stopToolbarLabel?.setTextColor(Color.WHITE)
            stopToolbarIcon?.setIcon("bookmark", Color.parseColor("#FBBF24"))
            stopToolbarBtn?.background = roundBox(activity, Color.parseColor("#1E293B"), 10, Color.parseColor("#334155"), 1)
        }
        if (stopSign != null && stopSign.first != pageNum) {
            goStopBtn?.visibility = View.VISIBLE
            goStopLabel?.text = if (arScript) {
                "ص " + toArabicNum(stopSign.first)
            } else {
                AppLocale.tr(ar, "Go p." + stopSign.first, "انتقال ص " + stopSign.first)
            }
        } else {
            goStopBtn?.visibility = View.GONE
        }

        // Render formatted Surah Banners, Bismillah, & Interactive Ayah Sections
        val container = surahsContainer ?: return
        container.removeAllViews()
        ayahTvList.clear()

        val bismPrefix = "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ "
        for (r in 0 until runs.length()) {
            val run = runs.optJSONArray(r) ?: continue
            val sNum = run.optInt(0, 1)
            val startAyah = run.optInt(1, 1)
            val texts = run.optJSONArray(2) ?: continue

            if (startAyah == 1) {
                val sr = surahMap[sNum]
                val sBannerTitle = sr?.optString(1, "سورة " + sNum) ?: ("سورة " + sNum)
                val bannerTv = makeLabel(activity, sBannerTitle, 19f, bannerText, bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(activity, 16), dp(activity, 9), dp(activity, 16), dp(activity, 9))
                    background = roundBox(activity, bannerFill, 16, bannerBorder, 2)
                }
                container.addView(bannerTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(activity, 4)
                    bottomMargin = dp(activity, 10)
                })
                if (sNum != 1 && sNum != 9) {
                    val bismTv = makeLabel(activity, "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ", 24f * zoomScale.coerceIn(0.9f, 1.4f), bismColor, bold = true).apply {
                        if (!isLandscape && activity.resources.configuration.screenWidthDp < 520) {
                            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f * zoomScale.coerceIn(0.9f, 1.4f))
                        }
                        gravity = Gravity.CENTER
                        setLineSpacing(dp(activity, 8).toFloat(), 1.6f)
                        setPadding(0, 0, 0, dp(activity, 10))
                    }
                    container.addView(bismTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                }
            }

            val ssb = SpannableStringBuilder()
            for (i in 0 until texts.length()) {
                val aNum = startAyah + i
                var verseText = texts.optString(i, "").trimStart('\uFEFF')
                if (aNum == 1 && sNum != 1 && sNum != 9 && verseText.startsWith(bismPrefix)) {
                    verseText = verseText.substring(bismPrefix.length)
                }
                val startSpan = ssb.length
                val isSelected = selectedAyahKey == "$sNum:$aNum"

                ssb.append(verseText).append(" ")
                val vStart = ssb.length
                ssb.append("﴿").append(toArabicNum(aNum)).append("﴾")
                val vEnd = ssb.length
                ssb.setSpan(ForegroundColorSpan(verseNumColor), vStart, vEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(StyleSpan(Typeface.BOLD), vStart, vEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.append(" ")
                val endSpan = ssb.length

                val hlColorName = ayahHighlightColor(sNum, aNum)

                ssb.setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        toggleAyahHighlight(sNum, aNum)
                    }
                    override fun updateDrawState(ds: android.text.TextPaint) {
                        ds.isUnderlineText = false
                    }
                }, startSpan, endSpan, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                if (hlColorName != null) {
                    val hlBg = when (paperTheme) {
                        "night" -> when (hlColorName) {
                            "yellow" -> Color.argb(72, 251, 191, 36)
                            "blue" -> Color.argb(72, 56, 189, 248)
                            "pink" -> Color.argb(72, 251, 113, 133)
                            "purple" -> Color.argb(72, 192, 132, 252)
                            else -> Color.argb(72, 16, 185, 129)
                        }
                        "sepia" -> when (hlColorName) {
                            "yellow" -> Color.argb(78, 217, 119, 6)
                            "blue" -> Color.argb(66, 2, 132, 199)
                            "pink" -> Color.argb(66, 225, 29, 72)
                            "purple" -> Color.argb(66, 147, 51, 234)
                            else -> Color.argb(68, 5, 150, 105)
                        }
                        else -> when (hlColorName) {
                            "yellow" -> Color.argb(92, 245, 158, 11)
                            "blue" -> Color.argb(76, 14, 165, 233)
                            "pink" -> Color.argb(76, 244, 63, 94)
                            "purple" -> Color.argb(76, 168, 85, 247)
                            else -> Color.argb(78, 16, 185, 129)
                        }
                    }
                    ssb.setSpan(BackgroundColorSpan(hlBg), startSpan, endSpan, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(ayahColor), startSpan, endSpan, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else if (isSelected) {
                    ssb.setSpan(BackgroundColorSpan(stopBgColor), startSpan, endSpan, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(ayahColor), startSpan, endSpan, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }

            val aTv = TextView(activity).apply {
                textDirection = View.TEXT_DIRECTION_RTL
                gravity = Gravity.RIGHT
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, effectiveAyahDp)
                typeface = amiriRegularTypeface
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    breakStrategy = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY
                    hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    justificationMode = android.text.Layout.JUSTIFICATION_MODE_NONE
                }
                setHorizontallyScrolling(false)
                maxLines = Int.MAX_VALUE
                ellipsize = null
                setTextColor(ayahColor)
                setLineSpacing(dp(activity, 16).toFloat(), 1.9f)
                highlightColor = Color.TRANSPARENT
                text = ssb
                setPadding(dp(activity, 8), dp(activity, 2), dp(activity, 8), dp(activity, 14))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                val tv = this
                val ayahTapDetector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        val tvLayout = tv.layout
                        if (tvLayout != null && tvLayout.lineCount > 0) {
                            val localX = (e.x - tv.totalPaddingLeft + tv.scrollX).coerceIn(0f, (tv.width - tv.totalPaddingLeft - tv.totalPaddingRight).coerceAtLeast(1).toFloat())
                            val localY = (e.y - tv.totalPaddingTop + tv.scrollY).toInt().coerceAtLeast(0)
                            val line = tvLayout.getLineForVertical(localY).coerceIn(0, tvLayout.lineCount - 1)
                            if (localX >= tvLayout.getLineLeft(line) - dp(activity, 10) && localX <= tvLayout.getLineRight(line) + dp(activity, 10)) {
                                val offset = tvLayout.getOffsetForHorizontal(line, localX)
                                val spans = ssb.getSpans(offset, offset, ClickableSpan::class.java)
                                if (spans.isNotEmpty()) {
                                    spans[0].onClick(tv)
                                    return true
                                }
                            }
                        }
                        setBarsVisible(!barsVisible)
                        return true
                    }
                    override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                        if (e1 == null) return false
                        val dx = e2.x - e1.x
                        val dy = e2.y - e1.y
                        if (abs(dx) > dp(activity, 72) && abs(dx) > abs(dy) * 1.4f) {
                            if (dx < 0) turnPage(1) else turnPage(-1)
                            return true
                        }
                        return false
                    }
                })
                setOnTouchListener { _, ev ->
                    if (ev.pointerCount >= 2) {
                        activePaperScroll?.requestDisallowInterceptTouchEvent(true)
                    }
                    activePinchDetector?.onTouchEvent(ev)
                    if (activePinchDetector?.isInProgress != true && ev.pointerCount < 2) {
                        ayahTapDetector.onTouchEvent(ev)
                    }
                    true
                }
            }
            ayahTvList.add(aTv)
            container.addView(aTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun openIndexDialog(palette: AppPalette) {
        ensureLoaded()
        val isAr = AppLocale.isAr(activity)
        val isArScript = isAr || AppLocale.isArScript()
        var activeTab = "surahs"
        val darkModalBg = Color.parseColor("#0F172A")
        val darkRowBg = Color.parseColor("#1E293B")
        val darkBorder = Color.parseColor("#334155")
        val tealSolid = Color.parseColor("#0F766E")
        val tealBright = Color.parseColor("#5EEAD4")
        val curPack = pagesArray?.optJSONArray(currentPage - 1)
        val activeJuz = curPack?.optInt(0, 1) ?: 1
        val activeSurahNum = curPack?.optJSONArray(1)?.optJSONArray(0)?.optInt(0, 1) ?: 1

        val surahLookup = HashMap<Int, JSONArray>()
        surahArray?.let { sa ->
            for (i in 0 until sa.length()) {
                val it = sa.optJSONArray(i) ?: continue
                surahLookup[it.optInt(0)] = it
            }
        }

        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14))
            setBackgroundColor(darkModalBg)
        }

        val mHdr = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(activity, 10))
        }
        val mCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(activity, 8)
            }
        }
        mCol.addView(makeLabel(activity, AppLocale.tr(isAr, "Quran Index · فهرس القرآن الكريم", "فهرس القرآن الكريم"), 16f, Color.WHITE, bold = true))
        mCol.addView(makeLabel(activity, AppLocale.tr(isAr, "114 Surahs · 30 Juz · Stop Reading Sign", "١١٤ سورة · ٣٠ جزءاً · علامة التوقف"), 14f, Color.parseColor("#94A3B8")))
        mHdr.addView(mCol)

        val idxThemeTrack = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 3), dp(activity, 3), dp(activity, 3), dp(activity, 3))
            background = roundBox(activity, darkRowBg, 10, darkBorder, 1)
        }
        val idxThemeBtns = HashMap<String, TextView>()
        val idxThemeOpts = listOf(
            "cream" to AppLocale.tr(isAr, "Cream", "كريمي"),
            "sepia" to AppLocale.tr(isAr, "Sepia", "ورقي"),
            "night" to AppLocale.tr(isAr, "Night", "ليلي")
        )
        fun refreshIdxThemes() {
            for ((k, btn) in idxThemeBtns) {
                val active = (k == paperTheme)
                btn.setTextColor(if (active) Color.WHITE else Color.parseColor("#CBD5E1"))
                btn.background = if (active) roundBox(activity, tealSolid, 7) else null
            }
        }
        for ((tKey, tName) in idxThemeOpts) {
            val tb = makeLabel(activity, tName, 14f, Color.WHITE, bold = true).apply {
                setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
                setOnClickListener {
                    paperTheme = tKey
                    prefs.edit().putString("paper_theme", paperTheme).apply()
                    refreshIdxThemes()
                    renderPage(currentPage)
                }
            }
            idxThemeBtns[tKey] = tb
            idxThemeTrack.addView(tb)
        }
        refreshIdxThemes()
        val dialog = AlertDialog.Builder(activity)
            .setView(wrap)
            .setNegativeButton(AppLocale.tr(isAr, "Close", "إغلاق"), null)
            .create()

        val closeIdxBtn = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            background = roundBox(activity, darkRowBg, 10, darkBorder, 1)
            setOnClickListener { dialog.dismiss() }
            addView(VectorIconView(activity, "close", Color.parseColor("#CBD5E1"), 2f), LinearLayout.LayoutParams(dp(activity, 15), dp(activity, 15)))
        }
        mHdr.addView(idxThemeTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(activity, 8)
        })
        mHdr.addView(closeIdxBtn, LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 34)))
        wrap.addView(mHdr)

        val tabsRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val btnSurahs = makeLabel(activity, AppLocale.tr(isAr, "Surahs (114)", "السور (١١٤)"), 14f, Color.WHITE, bold = true, maxFontScale = 1.15f).apply { gravity = Gravity.CENTER; setPadding(0, dp(activity, 9), 0, dp(activity, 9)) }
        val btnJuz = makeLabel(activity, AppLocale.tr(isAr, "Juz (30)", "الأجزاء (٣٠)"), 14f, Color.WHITE, bold = true, maxFontScale = 1.15f).apply { gravity = Gravity.CENTER; setPadding(0, dp(activity, 9), 0, dp(activity, 9)) }
        val btnBm = makeLabel(activity, AppLocale.tr(isAr, "Stop & Marks", "العلامات"), 14f, Color.WHITE, bold = true, maxFontScale = 1.15f).apply { gravity = Gravity.CENTER; setPadding(0, dp(activity, 9), 0, dp(activity, 9)) }
        tabsRow.addView(btnSurahs, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 6) })
        tabsRow.addView(btnJuz, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 6) })
        tabsRow.addView(btnBm, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        wrap.addView(tabsRow)

        val searchInput = EditText(activity).apply {
            hint = AppLocale.tr(isAr, "Search Surah name or #", "ابحث باسم السورة أو رقمها")
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            textSize = 15.5f
            setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
            background = roundBox(activity, darkRowBg, 10, darkBorder, 1)
        }
        wrap.addView(searchInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(activity, 10)
            bottomMargin = dp(activity, 10)
        })

        val listScroll = ScrollView(activity)
        val listBody = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        listScroll.addView(listBody)
        wrap.addView(listScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 370)))

        fun refreshIndex() {
            listBody.removeAllViews()
            btnSurahs.background = roundBox(activity, if (activeTab == "surahs") tealSolid else darkRowBg, 10)
            btnSurahs.setTextColor(if (activeTab == "surahs") Color.WHITE else Color.parseColor("#CBD5E1"))
            btnJuz.background = roundBox(activity, if (activeTab == "juz") tealSolid else darkRowBg, 10)
            btnJuz.setTextColor(if (activeTab == "juz") Color.WHITE else Color.parseColor("#CBD5E1"))
            btnBm.background = roundBox(activity, if (activeTab == "bm") tealSolid else darkRowBg, 10)
            btnBm.setTextColor(if (activeTab == "bm") Color.WHITE else Color.parseColor("#CBD5E1"))

            searchInput.visibility = if (activeTab == "surahs") View.VISIBLE else View.GONE

            if (activeTab == "surahs") {
                val rawQ = searchInput.text.toString().trim()
                val q = rawQ.lowercase(Locale.US)
                val qNorm = normArabicSearch(rawQ)
                val sa = surahArray ?: return
                val twoCol = activity.resources.configuration.screenWidthDp >= 560
                val matched = ArrayList<JSONArray>()
                for (i in 0 until sa.length()) {
                    val s = sa.optJSONArray(i) ?: continue
                    val num = s.optInt(0)
                    val arName = s.optString(1)
                    val enName = s.optString(2)
                    if (rawQ.isNotEmpty() && !num.toString().contains(q) && !normArabicSearch(arName).contains(qNorm) && !enName.lowercase(Locale.US).contains(q)) {
                        continue
                    }
                    matched.add(s)
                }
                if (matched.isEmpty()) {
                    val emptyCol = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(activity, 16), dp(activity, 28), dp(activity, 16), dp(activity, 16))
                    }
                    emptyCol.addView(makeLabel(
                        activity,
                        AppLocale.tr(isAr, "No matching Surah found", "لا توجد سورة مطابقة"),
                        14f,
                        Color.parseColor("#94A3B8"),
                        bold = true
                    ).apply { gravity = Gravity.CENTER })
                    emptyCol.addView(makeLabel(
                        activity,
                        AppLocale.tr(isAr, "Clear search", "مسح البحث"),
                        14f,
                        tealBright,
                        bold = true
                    ).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(activity, 14), dp(activity, 7), dp(activity, 14), dp(activity, 7))
                        background = roundBox(activity, darkRowBg, 10, darkBorder, 1)
                        setOnClickListener { searchInput.setText("") }
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(activity, 10)
                    })
                    listBody.addView(emptyCol)
                } else {
                    val cols = if (twoCol) 2 else 1
                    for (chunk in matched.chunked(cols)) {
                        val gridRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                        chunk.forEachIndexed { cIdx, s ->
                            val num = s.optInt(0)
                            val arName = s.optString(1)
                            val enName = s.optString(2)
                            val ac = s.optInt(3, 0)
                            val pg = s.optInt(4, 1)
                            val isCur = (num == activeSurahNum)
                            val cellFill = if (isCur) Color.parseColor("#132E2B") else Color.parseColor("#162033")
                            val cellStroke = if (isCur) tealSolid else darkBorder
                            val row = LinearLayout(activity).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                                background = roundBox(activity, cellFill, 14, cellStroke, if (isCur) 2 else 1)
                                setOnClickListener {
                                    goToPage(pg)
                                    dialog.dismiss()
                                }
                            }
                            val numSq = makeLabel(activity, num.toString(), 13.5f, tealBright, bold = true, mono = true).apply {
                                gravity = Gravity.CENTER
                                background = roundBox(activity, Color.parseColor("#0F172A"), 10, darkBorder, 1)
                            }
                            row.addView(numSq, LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 34)).apply { marginEnd = dp(activity, 10) })
                            val mid = LinearLayout(activity).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                    marginEnd = dp(activity, 6)
                                }
                            }
                            mid.addView(makeLabel(activity, if (isArScript) arName else enName, 15f, Color.WHITE, bold = true).apply {
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                            })
                            val pgMeta = if (isArScript) {
                                ac.toString() + AppLocale.tr(isAr, " Ayahs · Page ", " آية · ") + "ص " + pg
                            } else {
                                ac.toString() + AppLocale.tr(isAr, " Ayahs · Page ", " آية · صفحة ") + pg
                            }
                            mid.addView(makeLabel(activity, pgMeta, 14f, Color.parseColor("#94A3B8")))
                            row.addView(mid)
                            row.addView(makeLabel(activity, if (isArScript) enName else arName, if (isArScript) 13f else 16f, Color.parseColor("#FDE68A"), bold = true))
                            gridRow.addView(row, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (cols > 1 && cIdx == 0) marginEnd = dp(activity, 6)
                            })
                        }
                        if (cols > 1 && chunk.size == 1) {
                            gridRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                        }
                        listBody.addView(gridRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(activity, 6)
                        })
                    }
                }
            } else if (activeTab == "juz") {
                val ja = juzArray ?: return
                var gridRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                for (i in 0 until ja.length()) {
                    val j = ja.optJSONArray(i) ?: continue
                    val jNum = j.optInt(0)
                    val pg = j.optInt(1, 1)
                    val sNum = j.optInt(2, 1)
                    val aNum = j.optInt(3, 1)
                    val isCurJuz = (jNum == activeJuz)
                    val jFill = if (isCurJuz) Color.parseColor("#132E2B") else Color.parseColor("#162033")
                    val jStroke = if (isCurJuz) tealSolid else darkBorder
                    val sMeta = surahLookup[sNum]
                    val startLabel = if (sMeta != null) {
                        val sTitle = if (isArScript) sMeta.optString(1, "") else sMeta.optString(2, "")
                        sTitle + " · " + aNum
                    } else {
                        AppLocale.tr(isAr, "Ayah", "آية") + " " + aNum
                    }
                    val cell = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10))
                        background = roundBox(activity, jFill, 14, jStroke, if (isCurJuz) 2 else 1)
                        setOnClickListener {
                            goToPage(pg)
                            dialog.dismiss()
                        }
                    }
                    val jTopRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    jTopRow.addView(makeLabel(
                        activity,
                        if (isArScript) "الجزء " + toArabicNum(jNum) else AppLocale.tr(isAr, "Juz " + jNum, "جزء " + jNum),
                        14f,
                        tealBright,
                        bold = true
                    ).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
                    if (!isArScript) {
                        jTopRow.addView(makeLabel(activity, "الجزء " + toArabicNum(jNum), 14f, Color.parseColor("#FDE68A"), bold = true))
                    }
                    cell.addView(jTopRow)
                    cell.addView(makeLabel(activity, startLabel, 13.5f, Color.parseColor("#CBD5E1")).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(activity, 3), 0, 0)
                    })
                    cell.addView(makeLabel(activity, if (isArScript) "ص " + pg else AppLocale.tr(isAr, "Page " + pg, "صفحة " + pg), 13.5f, Color.parseColor("#94A3B8")).apply {
                        setPadding(0, dp(activity, 2), 0, 0)
                    })
                    gridRow.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(dp(activity, 3), 0, dp(activity, 3), dp(activity, 6))
                    })
                    if ((i + 1) % 3 == 0 || i == ja.length() - 1) {
                        listBody.addView(gridRow)
                        gridRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                    }
                }
            } else {
                val stop = readStopSign()
                val stopSurahLabel = stop?.let { st ->
                    val found = surahLookup[st.second]
                    val lbl = if (found != null) {
                        if (isArScript) found.optString(1, "") else found.optString(2, "")
                    } else ""
                    lbl.ifEmpty { st.second.toString() }
                } ?: ""
                val stopCard = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
                    background = roundBox(activity, Color.parseColor("#063329"), 14, Color.parseColor("#059669"), 1)
                    addView(makeLabel(activity, AppLocale.tr(isAr, "STOP READING SIGN · علامة التوقف", "علامة التوقف للقراءة"), 13.5f, Color.parseColor("#6EE7B7"), bold = true))
                    addView(makeLabel(
                        activity,
                        if (stop != null) {
                            AppLocale.formatStopMarkSummary(stop.first, stopSurahLabel, stop.third, isAr)
                        } else {
                            AppLocale.tr(isAr, "No Stop Sign saved yet (tap any verse on a page).", "لم تُحفظ علامة وقف بعد (اضغط على أي آية).")
                        },
                        14f,
                        Color.WHITE,
                        bold = true
                    ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 10)) })

                    val stopActions = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    if (stop != null) {
                        val resumeBtn = Button(activity).apply {
                            text = AppLocale.tr(isAr, "Resume Reading", "متابعة القراءة")
                            isAllCaps = false
                            textSize = 14f
                            setTextColor(Color.WHITE)
                            background = roundBox(activity, Color.parseColor("#047857"), 10)
                            setOnClickListener { goToPage(stop.first); dialog.dismiss() }
                        }
                        stopActions.addView(resumeBtn, LinearLayout.LayoutParams(0, dp(activity, 40), 1f).apply {
                            marginEnd = dp(activity, 8)
                        })
                        val clearStopBtn = LinearLayout(activity).apply {
                            gravity = Gravity.CENTER
                            background = roundBox(activity, Color.argb(40, 244, 63, 94), 10, Color.parseColor("#FDA4AF"), 1)
                            setOnClickListener {
                                prefs.edit().remove("stop_page").remove("stop_surah").remove("stop_ayah").apply()
                                showReaderNotice(AppLocale.tr(isAr, "Stop Sign cleared", "تم مسح علامة التوقف"))
                                refreshIndex()
                                renderPage(currentPage)
                            }
                            addView(VectorIconView(activity, "trash", Color.parseColor("#FDA4AF"), 2f), LinearLayout.LayoutParams(dp(activity, 16), dp(activity, 16)))
                        }
                        stopActions.addView(clearStopBtn, LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40)))
                    } else {
                        val markPgBtn = Button(activity).apply {
                            text = AppLocale.tr(isAr, "Mark Page", "حفظ موضع القراءة")
                            isAllCaps = false
                            textSize = 14f
                            setTextColor(Color.WHITE)
                            background = roundBox(activity, tealSolid, 10)
                            setOnClickListener {
                                val arr = pagesArray
                                val pObj = arr?.optJSONArray(currentPage - 1)
                                val runs = pObj?.optJSONArray(1)
                                val first = runs?.optJSONArray(0)
                                val sNum = first?.optInt(0, 1) ?: 1
                                val aNum = first?.optInt(1, 1) ?: 1
                                saveStopSign(currentPage, sNum, aNum)
                                refreshIndex()
                            }
                        }
                        stopActions.addView(markPgBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 40)))
                    }
                    addView(stopActions)
                }
                listBody.addView(stopCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 14)
                })

                val bms = readBookmarks()
                val bmHdr = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 0, 0, dp(activity, 8))
                }
                bmHdr.addView(
                    makeLabel(
                        activity,
                        AppLocale.tr(isAr, "Bookmarks", "الصفحات المحفوظة") + " (" + bms.size + ")",
                        14.5f,
                        Color.parseColor("#CBD5E1"),
                        bold = true
                    ).apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
                )
                val bmToggleTv = makeLabel(
                    activity,
                    if (bms.contains(currentPage)) {
                        AppLocale.tr(isAr, "Remove Page " + currentPage + " Bookmark", "إزالة علامة صفحة " + currentPage)
                    } else {
                        AppLocale.tr(isAr, "+ Bookmark Page " + currentPage, "+ حفظ صفحة " + currentPage)
                    },
                    14f,
                    tealBright,
                    bold = true
                ).apply {
                    setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 4), dp(activity, 4))
                    setOnClickListener {
                        if (bms.contains(currentPage)) bms.remove(currentPage) else bms.add(currentPage)
                        saveBookmarks(bms)
                        refreshIndex()
                        renderPage(currentPage)
                    }
                }
                bmHdr.addView(bmToggleTv)
                listBody.addView(bmHdr)

                if (bms.isEmpty()) {
                    listBody.addView(
                        makeLabel(
                            activity,
                            AppLocale.tr(isAr, "No bookmarks saved", "لا توجد علامات محفوظة"),
                            14f,
                            Color.parseColor("#94A3B8")
                        ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 8)) }
                    )
                } else {
                    for (chipChunk in bms.chunked(3)) {
                        val chipsRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                        for (pg in chipChunk) {
                            val chip = LinearLayout(activity).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 8), dp(activity, 6))
                                background = roundBox(activity, darkRowBg, 10, darkBorder, 1)
                            }
                            val pgLabel = makeLabel(
                                activity,
                                if (isArScript) "ص " + pg else AppLocale.tr(isAr, "Page " + pg, "صفحة " + pg),
                                14.5f,
                                Color.WHITE,
                                bold = true
                            ).apply {
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                                setOnClickListener { goToPage(pg); dialog.dismiss() }
                            }
                            val delBtn = LinearLayout(activity).apply {
                                gravity = Gravity.CENTER
                                setOnClickListener {
                                    bms.remove(pg)
                                    saveBookmarks(bms)
                                    refreshIndex()
                                    renderPage(currentPage)
                                }
                                addView(VectorIconView(activity, "close", Color.parseColor("#94A3B8"), 2f), LinearLayout.LayoutParams(dp(activity, 12), dp(activity, 12)))
                            }
                            chip.addView(pgLabel)
                            chip.addView(delBtn, LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24)))
                            chipsRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginEnd = dp(activity, 6)
                            })
                        }
                        for (pad in chipChunk.size until 3) {
                            chipsRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                        }
                        listBody.addView(chipsRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(activity, 6)
                        })
                    }
                }
            }
        }

        btnSurahs.setOnClickListener { activeTab = "surahs"; refreshIndex() }
        btnJuz.setOnClickListener { activeTab = "juz"; refreshIndex() }
        btnBm.setOnClickListener { activeTab = "bm"; refreshIndex() }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { refreshIndex() }
            override fun afterTextChanged(s: Editable?) {}
        })

        refreshIndex()
        dialog.show()
    }
}
