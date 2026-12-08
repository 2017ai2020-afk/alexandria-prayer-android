package eg.alexandria.prayerlite

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.icu.util.Calendar as IcuCalendar
import android.icu.util.IslamicCalendar
import android.icu.util.TimeZone as IcuTimeZone
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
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
import kotlin.math.roundToInt

data class HolidayItem(
    val dateKey: String,
    val name: String,
    val category: String,
    val isVacation: Boolean
)

data class HijriParts(val day: Int, val month: Int, val year: Int, val monthName: String, val label: String)

object NativeHolidays {
    private val HIJRI_MONTHS = arrayOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani",
        "Jumada al-Ula", "Jumada al-Thani", "Rajab", "Sha'ban",
        "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah"
    )
    private val ISLAMIC_MAJORITY = setOf("EG", "SA", "AE", "TR", "PK", "ID", "MY", "MA", "DZ", "TN", "JO", "KW", "QA", "BH", "OM")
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

    fun countryLabel(cc: String): String = COUNTRY_NAMES[cc] ?: cc

    fun hijriPartsForYmd(y: Int, m: Int, d: Int): HijriParts {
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
        val hd = cal.get(IcuCalendar.DAY_OF_MONTH)
        val mName = HIJRI_MONTHS[hm - 1]
        return HijriParts(hd, hm, hy, mName, hd.toString() + " " + mName + " " + hy + " AH")
    }

    fun formatHijriForEpochMs(utcMs: Long, tzId: String): String {
        val localFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(tzId.ifEmpty { "Africa/Cairo" })
        }
        val parts = localFmt.format(Date(utcMs)).split("-")
        if (parts.size != 3) return ""
        return hijriPartsForYmd(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()).label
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
        val out = ArrayList<HolidayItem>()
        fun ymd(m: Int, d: Int): String = String.format(Locale.US, "%04d-%02d-%02d", yr, m, d)

        when (cc) {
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
                out.add(HolidayItem(ymd(11, 30), "Commemoration Day", "Official Vacation", true))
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
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(12, 25), "Christmas Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(12, 26), "Boxing Day", "Official Vacation", true))
            }
            "US" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(6, 19), "Juneteenth National Independence Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(7, 4), "Independence Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(11, 11), "Veterans Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(12, 25), "Christmas Day", "Official Vacation", true))
            }
            "FR" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 1), "Labour Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 8), "Victory in Europe Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(7, 14), "Bastille Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(11, 11), "Armistice Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(12, 25), "Christmas Day", "Official Vacation", true))
            }
            "JP" -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(2, 11), "National Foundation Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(2, 23), "Emperor's Birthday", "Official Vacation", true))
                out.add(HolidayItem(ymd(4, 29), "Showa Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 3), "Constitution Memorial Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 5), "Children's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(11, 3), "Culture Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(11, 23), "Labour Thanksgiving Day", "Official Vacation", true))
            }
            else -> {
                out.add(HolidayItem(ymd(1, 1), "New Year's Day", "Official Vacation", true))
                out.add(HolidayItem(ymd(5, 1), "International Workers' Day", "Official Vacation", true))
            }
        }

        val islVac = ISLAMIC_MAJORITY.contains(cc)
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
            val h = hijriPartsForYmd(y, m, d)
            when {
                h.month == 1 && h.day == 1 -> out.add(HolidayItem(dk, "Islamic New Year (1 Muharram)", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 1 && h.day == 10 -> out.add(HolidayItem(dk, "Day of Ashura (10 Muharram)", "Islamic Festival", false))
                h.month == 3 && h.day == 12 -> out.add(HolidayItem(dk, "Mawlid al-Nabi", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 7 && h.day == 27 -> out.add(HolidayItem(dk, "Al-Isra' wal-Mi'raj", "Islamic Festival", false))
                h.month == 9 && h.day == 1 -> out.add(HolidayItem(dk, "Start of Ramadan", "Islamic Festival", false))
                h.month == 9 && h.day == 27 -> out.add(HolidayItem(dk, "Laylat al-Qadr (27 Ramadan)", "Islamic Festival", false))
                h.month == 10 && h.day in 1..3 -> out.add(HolidayItem(dk, "Eid Al-Fitr (Day " + h.day + ")", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 12 && h.day == 9 -> out.add(HolidayItem(dk, "Day of Arafah (9 Dhu al-Hijjah)", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
                h.month == 12 && h.day in 10..12 -> out.add(HolidayItem(dk, "Eid Al-Adha (Day " + (h.day - 9) + ")", if (islVac) "Official Vacation" else "Islamic Festival", islVac))
            }
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        return out.sortedBy { it.dateKey }
    }

    fun fetchPublicHolidaysIfOnline(cc: String, yr: Int): List<HolidayItem>? = runCatching {
        val conn = (URL("https://date.nager.at/api/v3/PublicHolidays/" + yr + "/" + cc).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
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
        val out = ArrayList<HolidayItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val dk = o.optString("date", "")
            val name = o.optString("name", o.optString("localName", ""))
            if (dk.isNotEmpty() && name.isNotEmpty()) {
                out.add(HolidayItem(dk, name, "Official Vacation", true))
            }
        }
        out
    }.getOrNull()
}

class HolidayCalendarController(
    private val context: Context,
    private val onClose: () -> Unit
) {
    private val monthNames = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    private val monthShort = arrayOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
        "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
    )
    private val dayNames = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

    private var viewYear = 2026
    private var viewMonth = 11 // 0-based
    private var selectedDateKey = ""
    private var categoryFilter = "all" // all | vacations | festivals
    private var listScope = "month" // month | year
    private val apiHolidaysCache = HashMap<String, List<HolidayItem>>()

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
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 22))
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
        val cc = NativeHolidays.countryCode(place, tzId)
        val cacheKey = cc + "-" + viewYear

        val baseList = NativeHolidays.holidaysForYear(cc, viewYear)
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

        val filteredList = allMerged.filter {
            when (categoryFilter) {
                "vacations" -> it.isVacation
                "festivals" -> !it.isVacation
                else -> true
            }
        }
        val filteredMap = LinkedHashMap<String, MutableList<HolidayItem>>()
        for (item in filteredList) {
            filteredMap.getOrPut(item.dateKey) { ArrayList() }.add(item)
        }

        // Card 1: Main Calendar Card (rounded-3xl 24dp matching HolidayCalendarPanel.tsx)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 18), dp(context, 16), dp(context, 18))
            background = roundBox(context, palette.card, 24, palette.border, 1)
        }

        // Top Bar: Back + Title + Today
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backChip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 10), dp(context, 8), dp(context, 12), dp(context, 8))
            background = roundBox(context, palette.card, 12, palette.border, 1)
            setOnClickListener { onClose() }
            addView(VectorIconView(context, "arrow_left", palette.subText, 2f), LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)).apply {
                rightMargin = dp(context, 5)
            })
            addView(makeLabel(context, "Schedule", 13f, palette.text, bold = true))
        }
        topBar.addView(backChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 40)))

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 10), 0, dp(context, 8), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(VectorIconView(context, "calendar", palette.tealText, 2f), LinearLayout.LayoutParams(dp(context, 17), dp(context, 17)).apply {
            rightMargin = dp(context, 6)
        })
        titleRow.addView(makeLabel(context, "Holidays & Festivals", 16f, palette.text, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        titleCol.addView(titleRow)
        titleCol.addView(makeLabel(
            context,
            NativeHolidays.countryLabel(cc) + " (" + cc + ") · " + place,
            12f,
            palette.subText
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(context, 2), 0, 0)
        })
        topBar.addView(titleCol)

        val todayBtn = Button(context).apply {
            text = "Today"
            isAllCaps = false
            textSize = 13f
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
            setTextColor(Color.WHITE)
            setPadding(dp(context, 14), 0, dp(context, 14), 0)
            background = roundBox(context, palette.teal, 12)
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
        topBar.addView(todayBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 40)))
        card.addView(topBar)
        card.addView(dividerLine(context, palette.borderLight, 14, 14))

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
            addView(VectorIconView(context, "chevron_left", palette.text, 2.2f), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)))
        }
        val mCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sHijri = NativeHolidays.hijriPartsForYmd(viewYear, viewMonth + 1, 1)
        val calTemp = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(viewYear, viewMonth, 1)
        }
        val daysInMonth = calTemp.getActualMaximum(Calendar.DAY_OF_MONTH)
        val firstDow = calTemp.get(Calendar.DAY_OF_WEEK) - 1
        val eHijri = NativeHolidays.hijriPartsForYmd(viewYear, viewMonth + 1, daysInMonth)
        val hijriRange = if (sHijri.monthName == eHijri.monthName) {
            sHijri.monthName + " " + sHijri.year + " AH"
        } else {
            sHijri.monthName + " – " + eHijri.monthName + " " + eHijri.year + " AH"
        }
        mCol.addView(makeLabel(context, monthNames[viewMonth] + " " + viewYear, 18f, palette.text, bold = true).apply { gravity = Gravity.CENTER })
        mCol.addView(makeLabel(context, hijriRange, 12f, palette.tealText, medium = true).apply { gravity = Gravity.CENTER })

        val nextBox = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = roundBox(context, palette.cardAlt, 12, palette.border, 1)
            setOnClickListener {
                viewMonth += 1
                if (viewMonth > 11) { viewMonth = 0; viewYear += 1 }
                renderContent(root, palette, place, tzId, todayKey)
            }
            addView(VectorIconView(context, "chevron_right", palette.text, 2.2f), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)))
        }
        navRow.addView(prevBox, LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)))
        navRow.addView(mCol)
        navRow.addView(nextBox, LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)))
        card.addView(navRow)

        // Segmented Filter Strip (All Events | Official Vacations | Festivals)
        val segTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4))
            background = roundBox(context, palette.cardAlt, 12, palette.border, 1)
        }
        val filterOpts = listOf(
            "all" to "All Events",
            "vacations" to "Official Vacations",
            "festivals" to "Festivals"
        )
        for ((fKey, fLabel) in filterOpts) {
            val active = (categoryFilter == fKey)
            val tabBtn = TextView(context).apply {
                text = fLabel
                textSize = 12f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(if (active) palette.tealHeading else palette.mutedText)
                setPadding(dp(context, 6), dp(context, 8), dp(context, 6), dp(context, 8))
                background = if (active) roundBox(context, palette.card, 9) else null
                setOnClickListener {
                    categoryFilter = fKey
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }
            segTrack.addView(tabBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        card.addView(segTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 12)
        })

        // Legend Row
        val legendRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 12), 0, dp(context, 10))
        }
        fun addLegendDot(dotFill: Int, dotStroke: Int, label: String) {
            legendRow.addView(View(context).apply {
                background = roundBox(context, dotFill, 3, dotStroke, if (dotStroke != 0) 2 else 0)
            }, LinearLayout.LayoutParams(dp(context, 10), dp(context, 10)).apply { rightMargin = dp(context, 5) })
            legendRow.addView(makeLabel(context, label, 11.5f, palette.mutedText, medium = true).apply {
                setPadding(0, 0, dp(context, 12), 0)
            })
        }
        addLegendDot(Color.parseColor("#059669"), 0, "Official Vacation")
        addLegendDot(Color.parseColor("#F59E0B"), 0, "Festival")
        addLegendDot(Color.TRANSPARENT, palette.teal, "Today")
        card.addView(legendRow)

        // Connected 7-Column Month Grid inside 16dp bordered box
        val gridShell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBox(context, palette.border, 16, palette.border, 1)
            setPadding(dp(context, 1), dp(context, 1), dp(context, 1), dp(context, 1))
        }
        val hdrRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.cardAlt)
        }
        for (idx in 0 until 7) {
            hdrRow.addView(makeLabel(
                context,
                dayNames[idx],
                10.5f,
                if (idx == 5) palette.tealText else palette.mutedText,
                bold = true
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(context, 8), 0, dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        gridShell.addView(hdrRow)

        var cellIdx = 0
        var weekRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun pushGridCell(v: View) {
            weekRow.addView(v, LinearLayout.LayoutParams(0, dp(context, 64), 1f).apply {
                setMargins(0, dp(context, 1), if (cellIdx % 7 < 6) dp(context, 1) else 0, 0)
            })
            cellIdx++
            if (cellIdx % 7 == 0) {
                gridShell.addView(weekRow)
                weekRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            }
        }

        val vacCellBg = if (palette.dark) Color.parseColor("#092A22") else Color.parseColor("#ECFDF5")
        val festCellBg = if (palette.dark) Color.parseColor("#2A1D09") else Color.parseColor("#FFFBEB")
        val friCellBg = if (palette.dark) Color.parseColor("#0D1526") else Color.parseColor("#FAFAF8")
        val emptyCellBg = if (palette.dark) Color.parseColor("#060B17") else Color.parseColor("#F8FAFC")

        for (b in 0 until firstDow) {
            pushGridCell(View(context).apply { setBackgroundColor(emptyCellBg) })
        }
        for (day in 1..daysInMonth) {
            val dk = String.format(Locale.US, "%04d-%02d-%02d", viewYear, viewMonth + 1, day)
            val events = filteredMap[dk].orEmpty()
            val hasVac = events.any { it.isVacation }
            val hasFest = events.any { !it.isVacation }
            val isToday = dk == todayKey
            val isSelected = dk == selectedDateKey
            val isFri = ((firstDow + day - 1) % 7) == 5
            val h = NativeHolidays.hijriPartsForYmd(viewYear, viewMonth + 1, day)

            val cellBg = when {
                isSelected -> palette.tealSoft
                hasVac -> vacCellBg
                hasFest -> festCellBg
                isFri -> friCellBg
                else -> palette.card
            }
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 3))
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
            val dayBadge = makeLabel(
                context,
                day.toString(),
                12f,
                when {
                    isToday -> Color.WHITE
                    hasVac -> if (palette.dark) Color.parseColor("#6EE7B7") else Color.parseColor("#065F46")
                    else -> palette.text
                },
                bold = true,
                mono = true
            ).apply {
                gravity = Gravity.CENTER
                if (isToday) {
                    background = roundBox(context, palette.teal, 6)
                }
            }
            topLine.addView(dayBadge, LinearLayout.LayoutParams(dp(context, 22), dp(context, 22)))
            topLine.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            topLine.addView(makeLabel(context, h.day.toString(), 9.5f, palette.mutedText, medium = true))
            cell.addView(topLine)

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
                val tag = makeLabel(context, firstEv.name, 9f, pillFg, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(context, 3), dp(context, 1), dp(context, 3), dp(context, 1))
                    background = roundBox(context, pillFill, 4)
                }
                cell.addView(tag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 4)
                })
            }
            pushGridCell(cell)
        }
        while (cellIdx % 7 != 0) {
            pushGridCell(View(context).apply { setBackgroundColor(emptyCellBg) })
        }
        card.addView(gridShell)

        // Selected Day Details Box (rounded-2xl 16dp)
        val selBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
            background = roundBox(context, palette.cardAlt, 16, palette.border, 1)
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
                SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(calS.time)
            }.getOrDefault(selectedDateKey)
        } else selectedDateKey
        val selHijri = if (sp.size == 3) NativeHolidays.hijriPartsForYmd(sp[0].toInt(), sp[1].toInt(), sp[2].toInt()).label else ""

        val selLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        selLeft.addView(makeLabel(context, "SELECTED DAY DETAILS", 11f, palette.tealText, bold = true).apply {
            letterSpacing = 0.08f
        })
        selLeft.addView(makeLabel(context, prettySel, 15.5f, palette.text, bold = true).apply {
            setPadding(0, dp(context, 2), 0, 0)
        })
        selHdr.addView(selLeft)

        if (selHijri.isNotEmpty()) {
            selHdr.addView(makeLabel(context, selHijri, 11.5f, palette.subText, bold = true).apply {
                setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6))
                background = roundBox(context, palette.card, 10, palette.border, 1)
            })
        }
        selBox.addView(selHdr)

        val selEvents = filteredMap[selectedDateKey].orEmpty()
        if (selEvents.isEmpty()) {
            selBox.addView(makeLabel(
                context,
                "No official vacation or major festival recorded on this date in " + NativeHolidays.countryLabel(cc) + ".",
                13f,
                palette.mutedText
            ).apply { setPadding(0, dp(context, 8), 0, 0) })
        } else {
            for (ev in selEvents) {
                val evCard = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
                    background = roundBox(context, palette.card, 12, palette.border, 1)
                }
                evCard.addView(makeLabel(context, ev.name, 14f, palette.text, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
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
                evCard.addView(makeLabel(context, ev.category, 11f, badgeFg, bold = true).apply {
                    setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
                    background = roundBox(context, badgeBg, 8)
                })
                selBox.addView(evCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 8)
                })
            }
        }
        card.addView(selBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, 14)
        })
        root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(context, 14)
        })

        // Card 2: Holidays Directory Card (rounded-3xl 24dp)
        val dirCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 18), dp(context, 16), dp(context, 18))
            background = roundBox(context, palette.card, 24, palette.border, 1)
        }
        val prefix = String.format(Locale.US, "%04d-%02d-", viewYear, viewMonth + 1)
        val monthList = filteredList.filter { it.dateKey.startsWith(prefix) }
        val shownList = if (listScope == "year") filteredList else monthList

        val dirHdrText = if (listScope == "year") {
            "All " + viewYear + " Holidays in " + NativeHolidays.countryLabel(cc) + " (" + filteredList.size + ")"
        } else {
            monthNames[viewMonth] + " " + viewYear + " Holidays (" + monthList.size + ")"
        }
        dirCard.addView(makeLabel(context, dirHdrText, 16f, palette.text, bold = true))
        dirCard.addView(makeLabel(context, "Includes official public vacations, national days, and Hijri festivals", 12f, palette.mutedText).apply {
            setPadding(0, dp(context, 2), 0, dp(context, 10))
        })

        val scopeTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4))
            background = roundBox(context, palette.cardAlt, 12, palette.border, 1)
        }
        fun addScopeTab(key: String, label: String) {
            val act = (listScope == key)
            scopeTrack.addView(TextView(context).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(if (act) palette.tealHeading else palette.mutedText)
                setPadding(dp(context, 8), dp(context, 7), dp(context, 8), dp(context, 7))
                background = if (act) roundBox(context, palette.card, 9) else null
                setOnClickListener {
                    listScope = key
                    renderContent(root, palette, place, tzId, todayKey)
                }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addScopeTab("month", "This Month (" + monthList.size + ")")
        addScopeTab("year", "Full Year (" + filteredList.size + ")")
        dirCard.addView(scopeTrack)
        dirCard.addView(dividerLine(context, palette.borderLight, 12, 6))

        if (shownList.isEmpty()) {
            dirCard.addView(makeLabel(
                context,
                "No official holidays or festivals in " + monthNames[viewMonth] + " " + viewYear + ". Switch to Full Year above.",
                13f,
                palette.mutedText
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(context, 14), 0, dp(context, 10))
            })
        } else {
            shownList.forEachIndexed { idx, ev ->
                val ep = ev.dateKey.split("-")
                val mIdx = (ep.getOrNull(1)?.toIntOrNull() ?: 1) - 1
                val dNum = ep.getOrNull(2)?.toIntOrNull() ?: 1
                val yNum = ep.getOrNull(0)?.toIntOrNull() ?: viewYear
                val hijri = NativeHolidays.hijriPartsForYmd(yNum, mIdx + 1, dNum)

                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 4), dp(context, 10), dp(context, 4), dp(context, 10))
                    setOnClickListener {
                        viewYear = yNum
                        viewMonth = mIdx
                        selectedDateKey = ev.dateKey
                        renderContent(root, palette, place, tzId, todayKey)
                    }
                }
                val dateBadgeBg = if (ev.isVacation) vacCellBg else festCellBg
                val dateBadgeBorder = if (ev.isVacation) {
                    if (palette.dark) Color.parseColor("#065F46") else Color.parseColor("#A7F3D0")
                } else {
                    palette.goldBorder
                }
                val dateBadgeFg = if (ev.isVacation) {
                    if (palette.dark) Color.parseColor("#A7F3D0") else Color.parseColor("#065F46")
                } else {
                    palette.goldText
                }
                val dateSquare = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = roundBox(context, dateBadgeBg, 12, dateBadgeBorder, 1)
                    addView(makeLabel(context, monthShort[mIdx.coerceIn(0, 11)], 9.5f, dateBadgeFg, bold = true).apply { gravity = Gravity.CENTER })
                    addView(makeLabel(context, dNum.toString(), 15f, dateBadgeFg, bold = true).apply { gravity = Gravity.CENTER })
                }
                row.addView(dateSquare, LinearLayout.LayoutParams(dp(context, 46), dp(context, 46)).apply { rightMargin = dp(context, 12) })

                val midCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                midCol.addView(makeLabel(context, ev.name, 14f, palette.text, bold = true))
                midCol.addView(makeLabel(context, ev.dateKey + " · " + hijri.label, 11.5f, palette.mutedText))
                row.addView(midCol)

                val catBg = if (ev.isVacation) {
                    if (palette.dark) Color.argb(60, 16, 185, 129) else Color.argb(34, 5, 150, 105)
                } else {
                    if (palette.dark) Color.argb(60, 245, 158, 11) else Color.argb(38, 245, 158, 11)
                }
                row.addView(makeLabel(context, if (ev.isVacation) "Vacation" else "Festival", 11f, dateBadgeFg, bold = true).apply {
                    setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
                    background = roundBox(context, catBg, 8)
                })
                dirCard.addView(row)
                if (idx < shownList.lastIndex) {
                    dirCard.addView(dividerLine(context, palette.borderLight))
                }
            }
        }
        root.addView(dirCard)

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

class QuranReaderController(
    private val activity: Activity,
    private val onClose: () -> Unit = {}
) {
    private val arDigits = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
    private var surahArray: JSONArray? = null
    private var juzArray: JSONArray? = null
    private var pagesArray: JSONArray? = null

    private val prefs = activity.getSharedPreferences("alex_quran_prefs", Context.MODE_PRIVATE)
    private var currentPage = prefs.getInt("last_page", 1).coerceIn(1, 604)
    private var zoomScale = prefs.getFloat("zoom_scale", 1.0f).coerceIn(0.75f, 2.2f)
    private var paperTheme = prefs.getString("paper_theme", "cream") ?: "cream" // cream | sepia | night
    private var isLandscape = false

    private var surahTitleHeaderTv: TextView? = null
    private var subtitleHeaderTv: TextView? = null
    private var mushafCard: LinearLayout? = null
    private var metaJuzTv: TextView? = null
    private var metaSurahTv: TextView? = null
    private var metaPageTv: TextView? = null
    private var metaDividerView: View? = null
    private var metaBmIcon: VectorIconView? = null
    private var surahsContainer: LinearLayout? = null
    private var footerPageTv: TextView? = null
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

        val darkHeader = Color.parseColor("#0F172A")
        val darkStage = Color.parseColor("#020617")
        val darkBtn = Color.parseColor("#1E293B")
        val darkBorder = Color.parseColor("#334155")
        val slateBorder = Color.parseColor("#1E293B")
        val tealSolid = Color.parseColor("#0F766E")
        val tealAccent = Color.parseColor("#2DD4BF")

        val studioRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(darkStage)
        }

        // Top Bar matching QuranReaderPanel.tsx header
        val topHeader = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(darkHeader)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }

        val brandLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bookBox = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            background = roundBox(activity, Color.parseColor("#113438"), 10, Color.parseColor("#115E59"), 1)
            addView(VectorIconView(activity, "book", tealAccent, 2f), LinearLayout.LayoutParams(dp(activity, 17), dp(activity, 17)))
        }
        brandLine.addView(bookBox, LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 34)).apply { rightMargin = dp(activity, 10) })

        val hCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hTitleRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hTitleRow.addView(makeLabel(activity, "القرآن الكريم", 15f, Color.WHITE, bold = true).apply { rightPaddingCompat(dp(activity, 8)) })
        val sBadge = makeLabel(activity, "Al-Fatihah", 11.5f, Color.parseColor("#5EEAD4"), bold = true).apply {
            setPadding(dp(activity, 8), dp(activity, 2), dp(activity, 8), dp(activity, 2))
            background = roundBox(activity, Color.parseColor("#0B2E2B"), 8, Color.parseColor("#115E59"), 1)
        }.also { surahTitleHeaderTv = it }
        hTitleRow.addView(sBadge)
        hCol.addView(hTitleRow)
        val subTv = makeLabel(activity, "Offline · Page 1/604 · Juz 1", 11f, Color.parseColor("#94A3B8")).also { subtitleHeaderTv = it }
        hCol.addView(subTv)
        brandLine.addView(hCol)

        val closePill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6))
            background = roundBox(activity, tealSolid, 10)
            setOnClickListener {
                if (isLandscape) {
                    isLandscape = false
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                onClose()
            }
            addView(VectorIconView(activity, "close", Color.WHITE, 2.2f), LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { rightMargin = dp(activity, 4) })
            addView(makeLabel(activity, "Close", 12f, Color.WHITE, bold = true))
        }
        brandLine.addView(closePill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)))
        topHeader.addView(brandLine)

        // Compact Scrollable Toolbar Row
        val ctrlScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(activity, 8), 0, 0)
        }
        val ctrlRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val indexBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnClickListener { openIndexDialog(palette) }
            addView(VectorIconView(activity, "list", tealAccent, 2f), LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { rightMargin = dp(activity, 5) })
            addView(makeLabel(activity, "Index", 12f, Color.WHITE, bold = true))
        }
        ctrlRow.addView(indexBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { rightMargin = dp(activity, 6) })

        val sIcon = VectorIconView(activity, "bookmark", Color.parseColor("#FBBF24"), 2f).also { stopToolbarIcon = it }
        val sLbl = makeLabel(activity, "Stop Sign", 12f, Color.WHITE, bold = true).also { stopToolbarLabel = it }
        val stopBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6))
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
                } else {
                    saveStopSign(currentPage, sNum, aNum)
                }
            }
            addView(sIcon, LinearLayout.LayoutParams(dp(activity, 14), dp(activity, 14)).apply { rightMargin = dp(activity, 5) })
            addView(sLbl)
        }.also { stopToolbarBtn = it }
        ctrlRow.addView(stopBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { rightMargin = dp(activity, 6) })

        val gsLbl = makeLabel(activity, "Go p.1", 11.5f, Color.parseColor("#FDE68A"), bold = true).also { goStopLabel = it }
        val gsBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(activity, 9), dp(activity, 6), dp(activity, 9), dp(activity, 6))
            background = roundBox(activity, Color.parseColor("#2A1D09"), 10, Color.parseColor("#D97706"), 1)
            setOnClickListener { readStopSign()?.let { goToPage(it.first) } }
            addView(VectorIconView(activity, "bookmark_filled", Color.parseColor("#FBBF24"), 2f), LinearLayout.LayoutParams(dp(activity, 13), dp(activity, 13)).apply { rightMargin = dp(activity, 4) })
            addView(gsLbl)
        }.also { goStopBtn = it }
        ctrlRow.addView(gsBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { rightMargin = dp(activity, 6) })

        // Theme segmented pill: Cream | Sepia | Night
        val themeTrack = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 3), dp(activity, 3), dp(activity, 3), dp(activity, 3))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
        }
        themeBtns.clear()
        for ((tKey, tName) in listOf("cream" to "Cream", "sepia" to "Sepia", "night" to "Night")) {
            val tb = makeLabel(activity, tName, 11.5f, Color.WHITE, bold = true).apply {
                setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
                setOnClickListener {
                    paperTheme = tKey
                    prefs.edit().putString("paper_theme", paperTheme).apply()
                    renderPage(currentPage)
                }
            }
            themeBtns[tKey] = tb
            themeTrack.addView(tb)
        }
        ctrlRow.addView(themeTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { rightMargin = dp(activity, 6) })

        // Zoom Pill (A- | 100% | A+)
        val zoomPill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 4), dp(activity, 2), dp(activity, 4), dp(activity, 2))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
        }
        val zOut = makeLabel(activity, "A-", 12f, Color.parseColor("#CBD5E1"), bold = true).apply {
            setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
            setOnClickListener {
                zoomScale = (zoomScale - 0.15f).coerceAtLeast(0.75f)
                prefs.edit().putFloat("zoom_scale", zoomScale).apply()
                renderPage(currentPage)
            }
        }
        val zLbl = makeLabel(activity, "100%", 11.5f, tealAccent, bold = true, mono = true).apply {
            setPadding(dp(activity, 4), 0, dp(activity, 4), 0)
        }.also { zoomLabelTv = it }
        val zIn = makeLabel(activity, "A+", 12f, Color.parseColor("#CBD5E1"), bold = true).apply {
            setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4))
            setOnClickListener {
                zoomScale = (zoomScale + 0.15f).coerceAtMost(2.2f)
                prefs.edit().putFloat("zoom_scale", zoomScale).apply()
                renderPage(currentPage)
            }
        }
        zoomPill.addView(zOut)
        zoomPill.addView(zLbl)
        zoomPill.addView(zIn)
        ctrlRow.addView(zoomPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)).apply { rightMargin = dp(activity, 6) })

        val landBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 9), dp(activity, 6), dp(activity, 9), dp(activity, 6))
            background = roundBox(activity, Color.parseColor("#0B2E2B"), 10, Color.parseColor("#0F766E"), 1)
            setOnClickListener {
                isLandscape = !isLandscape
                activity.requestedOrientation = if (isLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            addView(VectorIconView(activity, "maximize", tealAccent, 2f), LinearLayout.LayoutParams(dp(activity, 13), dp(activity, 13)).apply { rightMargin = dp(activity, 4) })
            addView(makeLabel(activity, if (isLandscape) "Portrait" else "Landscape", 11.5f, Color.parseColor("#5EEAD4"), bold = true))
        }
        ctrlRow.addView(landBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 34)))

        ctrlScroll.addView(ctrlRow)
        topHeader.addView(ctrlScroll)
        studioRoot.addView(topHeader)
        studioRoot.addView(dividerLine(activity, slateBorder))

        // Mushaf Paper Stage
        val paperStage = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 12), dp(activity, 14), dp(activity, 12), dp(activity, 14))
        }
        val mCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 18))
        }.also { mushafCard = it }

        // RTL Metadata Top Row inside Paper Card
        val metaRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(activity, 10))
        }
        val mJuz = makeLabel(activity, "الجزء ١", 12.5f, Color.parseColor("#78350F"), bold = true).also { metaJuzTv = it }
        val mSurah = makeLabel(activity, "سورة الفاتحة", 16f, Color.parseColor("#78350F"), bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }.also { metaSurahTv = it }
        val mPage = makeLabel(activity, "صفحة ١ (1)", 12.5f, Color.parseColor("#78350F"), bold = true, mono = true).apply {
            setPadding(0, 0, dp(activity, 6), 0)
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
        metaRow.addView(mSurah)
        metaRow.addView(mPage)
        metaRow.addView(bmBtn, LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20)))
        mCard.addView(metaRow)

        val mDiv = View(activity).apply {
            setBackgroundColor(Color.parseColor("#FDE68A"))
        }.also { metaDividerView = it }
        mCard.addView(mDiv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 2)).apply {
            bottomMargin = dp(activity, 14)
        })

        val sContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }.also { surahsContainer = it }
        mCard.addView(sContainer)

        paperStage.addView(mCard)
        val paperScroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(paperStage)
        }
        studioRoot.addView(paperScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Khatmah Progress Bar
        val pBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 604
            progress = currentPage
            progressTintList = ColorStateList.valueOf(Color.parseColor("#14B8A6"))
            progressBackgroundTintList = ColorStateList.valueOf(slateBorder)
        }.also { progressBar = it }
        studioRoot.addView(pBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 4)))

        // Bottom Footer Bar matching QuranReaderPanel.tsx
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(darkHeader)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }
        val prevBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
            background = roundBox(activity, darkBtn, 12, darkBorder, 1)
            setOnClickListener { turnPage(-1) }
            addView(VectorIconView(activity, "arrow_left", Color.WHITE, 2f), LinearLayout.LayoutParams(dp(activity, 15), dp(activity, 15)).apply { rightMargin = dp(activity, 5) })
            addView(makeLabel(activity, "Prev Page", 12.5f, Color.WHITE, bold = true))
        }.also { prevFooterBtn = it }

        val centerPg = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val pgInputBox = makeLabel(activity, currentPage.toString(), 13.5f, Color.WHITE, bold = true, mono = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6))
            background = roundBox(activity, darkBtn, 10, darkBorder, 1)
            setOnClickListener { promptJumpPage() }
        }.also { footerPageTv = it }
        val pctLabel = makeLabel(activity, " / 604 (0%)", 12f, Color.parseColor("#94A3B8"), medium = true).also { footerPctTv = it }
        centerPg.addView(pgInputBox)
        centerPg.addView(pctLabel)

        val nextBtn = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
            background = roundBox(activity, darkBtn, 12, darkBorder, 1)
            setOnClickListener { turnPage(1) }
            addView(makeLabel(activity, "Next Page", 12.5f, Color.WHITE, bold = true))
            addView(VectorIconView(activity, "arrow_right", Color.WHITE, 2f), LinearLayout.LayoutParams(dp(activity, 15), dp(activity, 15)).apply { leftMargin = dp(activity, 5) })
        }.also { nextFooterBtn = it }

        footer.addView(prevBtn)
        footer.addView(centerPg)
        footer.addView(nextBtn)
        studioRoot.addView(footer)

        renderPage(currentPage)
        return studioRoot
    }

    private fun TextView.rightPaddingCompat(px: Int) {
        setPadding(paddingLeft, paddingTop, px, paddingBottom)
    }

    private fun turnPage(delta: Int) = goToPage(currentPage + delta)

    fun goToPage(p: Int) {
        currentPage = p.coerceIn(1, 604)
        prefs.edit().putInt("last_page", currentPage).apply()
        renderPage(currentPage)
    }

    private fun promptJumpPage() {
        val input = EditText(activity).apply {
            hint = "Enter page (1 - 604)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(currentPage.toString())
        }
        AlertDialog.Builder(activity)
            .setTitle("Jump to Mushaf Page")
            .setView(input)
            .setPositiveButton("Go") { _, _ ->
                input.text.toString().trim().toIntOrNull()?.let { goToPage(it) }
            }
            .setNegativeButton("Cancel", null)
            .show()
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

        // Update theme segmented tabs
        for ((k, btn) in themeBtns) {
            val active = (k == paperTheme)
            btn.setTextColor(if (active) Color.WHITE else Color.parseColor("#CBD5E1"))
            btn.background = if (active) roundBox(activity, Color.parseColor("#0F766E"), 7) else null
        }

        zoomLabelTv?.text = ((zoomScale * 100f).roundToInt()).toString() + "%"
        val ayahFontSp = 24f * zoomScale

        mushafCard?.background = roundBox(activity, cardFill, 24, cardBorder, 3)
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

        val firstRun = runs.optJSONArray(0)
        val firstSurahNum = firstRun?.optInt(0, 1) ?: 1
        val firstSurah = surahMap[firstSurahNum]
        val sArName = firstSurah?.optString(1, "") ?: ""
        val sEnName = firstSurah?.optString(2, "Surah " + firstSurahNum) ?: ""

        surahTitleHeaderTv?.text = sEnName + " (" + sArName + ")"
        subtitleHeaderTv?.text = "Offline · Page " + pageNum + "/604 · Juz " + juz + " · Tap ayah to place Stop Sign"
        metaJuzTv?.text = "الجزء " + toArabicNum(juz)
        metaSurahTv?.text = sArName
        metaPageTv?.text = "صفحة " + toArabicNum(pageNum) + " (" + pageNum + ")"

        val isBm = readBookmarks().contains(pageNum)
        metaBmIcon?.setIcon(
            if (isBm) "bookmark_filled" else "bookmark",
            if (isBm) Color.parseColor("#F59E0B") else Color.argb(150, Color.red(metaColor), Color.green(metaColor), Color.blue(metaColor))
        )

        val pct = ((pageNum * 100f) / 604f).roundToInt()
        progressBar?.progress = pageNum
        footerPageTv?.text = pageNum.toString()
        footerPctTv?.text = " / 604 (" + pct + "%)"
        prevFooterBtn?.alpha = if (pageNum <= 1) 0.45f else 1f
        nextFooterBtn?.alpha = if (pageNum >= 604) 0.45f else 1f

        val stopSign = readStopSign()
        val stopHere = (stopSign != null && stopSign.first == pageNum)
        if (stopHere) {
            stopToolbarLabel?.text = "Stop Sign Set"
            stopToolbarLabel?.setTextColor(Color.parseColor("#6EE7B7"))
            stopToolbarIcon?.setIcon("bookmark_filled", Color.parseColor("#34D399"))
            stopToolbarBtn?.background = roundBox(activity, Color.parseColor("#064E3B"), 10, Color.parseColor("#10B981"), 1)
        } else {
            stopToolbarLabel?.text = "Stop Sign"
            stopToolbarLabel?.setTextColor(Color.WHITE)
            stopToolbarIcon?.setIcon("bookmark", Color.parseColor("#FBBF24"))
            stopToolbarBtn?.background = roundBox(activity, Color.parseColor("#1E293B"), 10, Color.parseColor("#334155"), 1)
        }
        if (stopSign != null && stopSign.first != pageNum) {
            goStopBtn?.visibility = View.VISIBLE
            goStopLabel?.text = "Go p." + stopSign.first
        } else {
            goStopBtn?.visibility = View.GONE
        }

        // Render formatted Surah Banners, Bismillah, & Interactive Ayah Sections
        val container = surahsContainer ?: return
        container.removeAllViews()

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
                    val bismTv = makeLabel(activity, "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ", 21f, bismColor, bold = true).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, 0, 0, dp(activity, 10))
                    }
                    container.addView(bismTv)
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
                val isStopped = stopSign != null && stopSign.first == pageNum && stopSign.second == sNum && stopSign.third == aNum

                ssb.append(verseText).append(" ")
                val vStart = ssb.length
                ssb.append("﴿").append(toArabicNum(aNum)).append("﴾")
                val vEnd = ssb.length
                ssb.setSpan(ForegroundColorSpan(verseNumColor), vStart, vEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(StyleSpan(Typeface.BOLD), vStart, vEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                if (isStopped) {
                    val bStart = ssb.length
                    ssb.append(" 🔖 توقف هنا ")
                    val bEnd = ssb.length
                    ssb.setSpan(BackgroundColorSpan(Color.parseColor("#047857")), bStart, bEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(Color.WHITE), bStart, bEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(StyleSpan(Typeface.BOLD), bStart, bEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                ssb.append(" ")
                val endSpan = ssb.length

                ssb.setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        saveStopSign(pageNum, sNum, aNum)
                    }
                    override fun updateDrawState(ds: android.text.TextPaint) {
                        ds.isUnderlineText = false
                    }
                }, startSpan, endSpan, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

                if (isStopped) {
                    ssb.setSpan(BackgroundColorSpan(stopBgColor), startSpan, vEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }

            val aTv = TextView(activity).apply {
                textDirection = View.TEXT_DIRECTION_RTL
                gravity = Gravity.RIGHT
                textSize = ayahFontSp
                setTextColor(ayahColor)
                setLineSpacing(dp(activity, 8).toFloat(), 1.55f)
                movementMethod = LinkMovementMethod.getInstance()
                highlightColor = Color.TRANSPARENT
                text = ssb
                setPadding(0, 0, 0, dp(activity, 12))
            }
            container.addView(aTv)
        }
    }

    private fun openIndexDialog(palette: AppPalette) {
        ensureLoaded()
        var activeTab = "surahs"
        val darkModalBg = Color.parseColor("#0F172A")
        val darkRowBg = Color.parseColor("#1E293B")
        val darkBorder = Color.parseColor("#334155")
        val tealSolid = Color.parseColor("#0F766E")
        val tealBright = Color.parseColor("#5EEAD4")

        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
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
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        mCol.addView(makeLabel(activity, "Quran Index · فهرس القرآن الكريم", 16f, Color.WHITE, bold = true))
        mCol.addView(makeLabel(activity, "114 Surahs · 30 Juz · Stop Reading Sign", 11.5f, Color.parseColor("#94A3B8")))
        mHdr.addView(mCol)
        wrap.addView(mHdr)

        val tabsRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val btnSurahs = TextView(activity).apply { text = "Surahs (114)"; textSize = 12f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(0, dp(activity, 9), 0, dp(activity, 9)) }
        val btnJuz = TextView(activity).apply { text = "Juz (30)"; textSize = 12f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(0, dp(activity, 9), 0, dp(activity, 9)) }
        val btnBm = TextView(activity).apply { text = "Stop & Marks"; textSize = 12f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(0, dp(activity, 9), 0, dp(activity, 9)) }
        tabsRow.addView(btnSurahs, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) })
        tabsRow.addView(btnJuz, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) })
        tabsRow.addView(btnBm, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        wrap.addView(tabsRow)

        val searchInput = EditText(activity).apply {
            hint = "Search Surah name or #"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            textSize = 13f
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

        val dialog = AlertDialog.Builder(activity)
            .setView(wrap)
            .setNegativeButton("Close", null)
            .create()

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
                val q = searchInput.text.toString().trim().lowercase(Locale.US)
                val sa = surahArray ?: return
                for (i in 0 until sa.length()) {
                    val s = sa.optJSONArray(i) ?: continue
                    val num = s.optInt(0)
                    val ar = s.optString(1)
                    val en = s.optString(2)
                    val ac = s.optInt(3, 0)
                    val pg = s.optInt(5, 1)
                    if (q.isNotEmpty() && !num.toString().contains(q) && !ar.contains(q) && !en.lowercase(Locale.US).contains(q)) {
                        continue
                    }
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                        background = roundBox(activity, Color.parseColor("#162033"), 14, darkBorder, 1)
                        setOnClickListener {
                            goToPage(pg)
                            dialog.dismiss()
                        }
                    }
                    val numSq = makeLabel(activity, num.toString(), 12f, tealBright, bold = true, mono = true).apply {
                        gravity = Gravity.CENTER
                        background = roundBox(activity, Color.parseColor("#0F172A"), 10, darkBorder, 1)
                    }
                    row.addView(numSq, LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 34)).apply { rightMargin = dp(activity, 10) })
                    val mid = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    mid.addView(makeLabel(activity, en, 14f, Color.WHITE, bold = true))
                    mid.addView(makeLabel(activity, ac.toString() + " Ayahs · Page " + pg, 11.5f, Color.parseColor("#94A3B8")))
                    row.addView(mid)
                    row.addView(makeLabel(activity, ar, 15.5f, Color.parseColor("#FDE68A"), bold = true))
                    listBody.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(activity, 6)
                    })
                }
            } else if (activeTab == "juz") {
                val ja = juzArray ?: return
                var gridRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                for (i in 0 until ja.length()) {
                    val j = ja.optJSONArray(i) ?: continue
                    val jNum = j.optInt(0)
                    val pg = j.optInt(1, 1)
                    val cell = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10))
                        background = roundBox(activity, Color.parseColor("#162033"), 14, darkBorder, 1)
                        setOnClickListener {
                            goToPage(pg)
                            dialog.dismiss()
                        }
                        addView(makeLabel(activity, "Juz " + jNum, 12f, tealBright, bold = true))
                        addView(makeLabel(activity, "الجزء " + toArabicNum(jNum), 13.5f, Color.parseColor("#FDE68A"), bold = true))
                        addView(makeLabel(activity, "Page " + pg, 11f, Color.parseColor("#94A3B8")).apply {
                            setPadding(0, dp(activity, 2), 0, 0)
                        })
                    }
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
                val stopCard = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
                    background = roundBox(activity, Color.parseColor("#063329"), 14, Color.parseColor("#059669"), 1)
                    addView(makeLabel(activity, "STOP READING SIGN · علامة التوقف", 11f, Color.parseColor("#6EE7B7"), bold = true))
                    addView(makeLabel(
                        activity,
                        if (stop != null) "Page " + stop.first + " · Surah " + stop.second + " · Ayah " + stop.third
                        else "No Stop Sign saved yet (tap any verse on a page).",
                        13.5f,
                        Color.WHITE,
                        bold = true
                    ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 8)) })
                    if (stop != null) {
                        addView(Button(activity).apply {
                            text = "Resume Reading"
                            isAllCaps = false
                            textSize = 12.5f
                            setTextColor(Color.WHITE)
                            background = roundBox(activity, Color.parseColor("#047857"), 10)
                            setOnClickListener { goToPage(stop.first); dialog.dismiss() }
                        })
                    }
                }
                listBody.addView(stopCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 12)
                })

                val bms = readBookmarks()
                val bmAction = Button(activity).apply {
                    text = if (bms.contains(currentPage)) "Remove Page " + currentPage + " Bookmark" else "+ Bookmark Page " + currentPage
                    isAllCaps = false
                    textSize = 13f
                    setTextColor(Color.WHITE)
                    background = roundBox(activity, tealSolid, 10)
                    setOnClickListener {
                        if (bms.contains(currentPage)) bms.remove(currentPage) else bms.add(currentPage)
                        saveBookmarks(bms)
                        refreshIndex()
                        renderPage(currentPage)
                    }
                }
                listBody.addView(bmAction, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 42)).apply {
                    bottomMargin = dp(activity, 10)
                })

                for (pg in bms) {
                    val row = Button(activity).apply {
                        text = "Page " + pg
                        isAllCaps = false
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setTextColor(Color.WHITE)
                        setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
                        background = roundBox(activity, darkRowBg, 10, darkBorder, 1)
                        setOnClickListener { goToPage(pg); dialog.dismiss() }
                    }
                    listBody.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(activity, 6)
                    })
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
