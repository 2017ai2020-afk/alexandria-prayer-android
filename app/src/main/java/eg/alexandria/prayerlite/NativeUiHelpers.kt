package eg.alexandria.prayerlite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import java.util.Locale

data class AppPalette(
    val dark: Boolean,
    val bg: Int,
    val card: Int,
    val cardAlt: Int,
    val insetAlt: Int,
    val border: Int,
    val borderLight: Int,
    val text: Int,
    val subText: Int,
    val mutedText: Int,
    val teal: Int,
    val tealDark: Int,
    val tealSoft: Int,
    val tealBorder: Int,
    val tealText: Int,
    val tealHeading: Int,
    val goldBg: Int,
    val goldBorder: Int,
    val goldText: Int,
    val dangerBg: Int,
    val dangerBorder: Int,
    val dangerText: Int,
    val navBg: Int
)

fun appPalette(dark: Boolean): AppPalette = if (dark) {
    AppPalette(
        dark = true,
        bg = Color.parseColor("#12161A"),
        card = Color.parseColor("#1A2026"),
        cardAlt = Color.parseColor("#222930"),
        insetAlt = Color.parseColor("#29323B"),
        border = Color.parseColor("#2E3842"),
        borderLight = Color.parseColor("#252D36"),
        text = Color.parseColor("#EDF0F3"),
        subText = Color.parseColor("#C3CCD6"),
        mutedText = Color.parseColor("#98A4B3"),
        teal = Color.parseColor("#0F766E"),
        tealDark = Color.parseColor("#0D5F56"),
        tealSoft = Color.parseColor("#132E2B"),
        tealBorder = Color.parseColor("#1D4F49"),
        tealText = Color.parseColor("#4FD1C5"),
        tealHeading = Color.parseColor("#76E4DA"),
        goldBg = Color.parseColor("#2A2010"),
        goldBorder = Color.parseColor("#92400E"),
        goldText = Color.parseColor("#FCD34D"),
        dangerBg = Color.parseColor("#2F161D"),
        dangerBorder = Color.parseColor("#881337"),
        dangerText = Color.parseColor("#FDA4AF"),
        navBg = Color.parseColor("#181E24")
    )
} else {
    AppPalette(
        dark = false,
        bg = Color.parseColor("#F4F5F0"),
        card = Color.parseColor("#FAFBF8"),
        cardAlt = Color.parseColor("#ECEFE9"),
        insetAlt = Color.parseColor("#E3E7DF"),
        border = Color.parseColor("#D6DCD1"),
        borderLight = Color.parseColor("#E6EAE2"),
        text = Color.parseColor("#1E2421"),
        subText = Color.parseColor("#424D47"),
        mutedText = Color.parseColor("#58655E"),
        teal = Color.parseColor("#0F766E"),
        tealDark = Color.parseColor("#0D5F56"),
        tealSoft = Color.parseColor("#E5F2EE"),
        tealBorder = Color.parseColor("#AED4CA"),
        tealText = Color.parseColor("#0F766E"),
        tealHeading = Color.parseColor("#0D5F56"),
        goldBg = Color.parseColor("#FDF6E3"),
        goldBorder = Color.parseColor("#EAB308"),
        goldText = Color.parseColor("#92400E"),
        dangerBg = Color.parseColor("#FDF2F2"),
        dangerBorder = Color.parseColor("#FECDD3"),
        dangerText = Color.parseColor("#BE123C"),
        navBg = Color.parseColor("#FAFBF8")
    )
}

object AppLocale {
    const val PREF_KEY = "app_lang"

    val SUPPORTED_LANGS: List<Pair<String, String>> = listOf(
        "en" to "English",
        "ar" to "العربية",
        "id" to "Indonesia",
        "ms" to "Melayu",
        "tr" to "Türkçe",
        "ur" to "اردو",
        "fr" to "Français",
        "ru" to "Русский"
    )

    val SUPPORTED_LANG_SUBTITLES: Map<String, String> = mapOf(
        "en" to "English (US)",
        "ar" to "العربية (Arabic)",
        "id" to "Bahasa Indonesia",
        "ms" to "Bahasa Melayu",
        "tr" to "Türkçe (Turkish)",
        "ur" to "اردو (Urdu)",
        "fr" to "Français (French)",
        "ru" to "Русский (Russian)"
    )

    @Volatile
    var activeLang: String = "en"

    @Volatile
    var skipNextSplash: Boolean = false

    fun nativeLabelFor(lang: String = activeLang): String =
        SUPPORTED_LANGS.firstOrNull { it.first == lang }?.second ?: "English"

    fun normalizeLang(raw: String?): String = when (raw) {
        "en", "ar", "id", "ms", "tr", "ur", "fr", "ru" -> raw
        else -> "en"
    }

    fun getLang(ctx: Context): String =
        normalizeLang(
            ctx.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
                .getString(PREF_KEY, "en")
        )

    fun syncLang(ctx: Context): String {
        val l = getLang(ctx)
        activeLang = l
        return l
    }

    fun isAr(ctx: Context): Boolean = syncLang(ctx) == "ar"

    fun isRtlLang(lang: String = activeLang): Boolean = lang == "ar" || lang == "ur"

    fun isArScript(lang: String = activeLang): Boolean = lang == "ar" || lang == "ur"

    fun localeFor(lang: String = activeLang): Locale = when (lang) {
        "ar" -> Locale("ar")
        "id" -> Locale("in")
        "ms" -> Locale("ms")
        "tr" -> Locale("tr")
        "ur" -> Locale("ur")
        "fr" -> Locale.FRENCH
        "ru" -> Locale("ru")
        else -> Locale.US
    }

    fun setLang(ctx: Context, lang: String) {
        val norm = normalizeLang(lang)
        activeLang = norm
        ctx.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY, norm)
            .apply()
    }

    fun setLangCommit(ctx: Context, lang: String) {
        val norm = normalizeLang(lang)
        activeLang = norm
        ctx.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY, norm)
            .commit()
    }

    fun wrapBaseContext(base: Context): Context {
        val lang = getLang(base)
        activeLang = lang
        val loc = localeFor(lang)
        Locale.setDefault(loc)
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(loc)
        return base.createConfigurationContext(config)
    }

    fun tr(ar: Boolean, enStr: String, arStr: String): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "ar") return arStr
        if (lang == "en") return enStr
        return trDynamic(lang, enStr) ?: LANG_MAP[lang]?.get(enStr) ?: enStr
    }

    private fun trDynamic(lang: String, s: String): String? {
        if (s.startsWith("Next · ") && s.contains(" (−")) {
            val mid = s.removePrefix("Next · ")
            val p = mid.substringBefore(" (−")
            val mins = mid.substringAfter(" (−").substringBefore("m)")
            return when (lang) {
                "id" -> "Berikut · $p (−${mins}m)"
                "ms" -> "Seterusnya · $p (−${mins}m)"
                "tr" -> "Sonraki · $p (−${mins} dk)"
                "ur" -> "اگلا · $p (−$mins منٹ)"
                "fr" -> "Prochain · $p (−${mins}m)"
                "ru" -> "След. · $p (−${mins} мин)"
                else -> null
            }
        }
        if (s.startsWith("Rings ") && s.endsWith("m max with stop code")) {
            val d = s.removePrefix("Rings ").removeSuffix("m max with stop code")
            return when (lang) {
                "id" -> "Berbunyi maks $d mnt dengan kode henti"
                "ms" -> "Berbunyi maks $d m dengan kod henti"
                "tr" -> "Durdurma koduyla en fazla $d dk çalar"
                "ur" -> "اسٹاپ کوڈ کے ساتھ زیادہ سے زیادہ $d منٹ بجے گا"
                "fr" -> "Sonne $d min max avec code d'arrêt"
                "ru" -> "Звонит макс. $d мин с кодом остановки"
                else -> null
            }
        }
        if (s.startsWith("Rings ") && s.contains(" minutes max.")) {
            val d = s.removePrefix("Rings ").substringBefore(" minutes max.")
            return when (lang) {
                "id" -> "Berbunyi maks $d menit. Hentikan lebih awal dengan kode henti."
                "ms" -> "Berbunyi maks $d minit. Hentikan awal dengan kod henti."
                "tr" -> "En fazla $d dakika çalar. Durdurma kodunuzla erken susturun."
                "ur" -> "زیادہ سے زیادہ $d منٹ بجتا ہے۔ اپنے اسٹاپ کوڈ سے جلدی بند کریں۔"
                "fr" -> "Sonne $d minutes max. Arrêtez plus tôt avec votre code d'arrêt."
                "ru" -> "Звонит макс. $d мин. Отключите раньше кодом остановки."
                else -> null
            }
        }
        if (s.endsWith(" days saved")) {
            val n = s.removeSuffix(" days saved").trim()
            return when (lang) {
                "id" -> "$n hari tersimpan"
                "ms" -> "$n hari disimpan"
                "tr" -> "$n gün kaydedildi"
                "ur" -> "$n دن محفوظ"
                "fr" -> "$n jours enregistrés"
                "ru" -> "$n дн. сохранено"
                else -> null
            }
        }
        if (s.startsWith("Synced · ") && s.endsWith("s drift fixed")) {
            val d = s.removePrefix("Synced · ").removeSuffix("s drift fixed")
            return when (lang) {
                "id" -> "Tersinkron · selisih ${d}d diperbaiki"
                "ms" -> "Disegerakkan · ${d}s diselaraskan"
                "tr" -> "Eşitlendi · ${d}sn fark düzeltildi"
                "ur" -> "ہم آہنگ · ${d} سیکنڈ فرق درست"
                "fr" -> "Synchro · écart ${d}s corrigé"
                "ru" -> "Синхр. · сдвиг ${d}с исправлен"
                else -> null
            }
        }
        if (s.startsWith("Atomic NTP · ")) {
            val rtt = s.removePrefix("Atomic NTP · ")
            return when (lang) {
                "id" -> "NTP Atom · $rtt"
                "ms" -> "NTP Atom · $rtt"
                "tr" -> "Atomik NTP · $rtt"
                "ur" -> "ایٹمی NTP · $rtt"
                "fr" -> "NTP Atomique · $rtt"
                "ru" -> "Атомный NTP · $rtt"
                else -> null
            }
        }
        if (s.startsWith("Stop Sign: Ayah ")) {
            val a = s.removePrefix("Stop Sign: Ayah ")
            return when (lang) {
                "id" -> "Tanda Henti: Ayat $a"
                "ms" -> "Tanda Berhenti: Ayat $a"
                "tr" -> "Durma İşareti: Ayet $a"
                "ur" -> "توقف کی علامت: آیت $a"
                "fr" -> "Marque d'arrêt : Verset $a"
                "ru" -> "Закладка: Аят $a"
                else -> null
            }
        }
        if (s.startsWith("Remove Page ") && s.endsWith(" Bookmark")) {
            val p = s.removePrefix("Remove Page ").removeSuffix(" Bookmark")
            return when (lang) {
                "id" -> "Hapus Penanda Hal. $p"
                "ms" -> "Buang Penanda Hal. $p"
                "tr" -> "Sayfa $p Yer İmini Kaldır"
                "ur" -> "صفحہ $p کا نشان ہٹائیں"
                "fr" -> "Retirer signet Page $p"
                "ru" -> "Удалить закладку стр. $p"
                else -> null
            }
        }
        if (s.startsWith("+ Bookmark Page ")) {
            val p = s.removePrefix("+ Bookmark Page ")
            return when (lang) {
                "id" -> "+ Tandai Hal. $p"
                "ms" -> "+ Tanda Hal. $p"
                "tr" -> "+ Sayfa $p Ekle"
                "ur" -> "+ صفحہ $p نشان زد کریں"
                "fr" -> "+ Marquer Page $p"
                "ru" -> "+ В закладки стр. $p"
                else -> null
            }
        }
        if (s.startsWith("Page ")) {
            val p = s.removePrefix("Page ")
            return when (lang) {
                "id" -> "Hal. $p"
                "ms" -> "Hal. $p"
                "tr" -> "Sayfa $p"
                "ur" -> "صفحہ $p"
                "fr" -> "Page $p"
                "ru" -> "Стр. $p"
                else -> null
            }
        }
        if (s.startsWith("Juz ")) {
            val j = s.removePrefix("Juz ")
            return when (lang) {
                "id" -> "Juz $j"
                "ms" -> "Juzuk $j"
                "tr" -> "Cüz $j"
                "ur" -> "پارہ $j"
                "fr" -> "Juz $j"
                "ru" -> "Джуз $j"
                else -> null
            }
        }
        if (s.startsWith("Go p.")) {
            val p = s.removePrefix("Go p.")
            return when (lang) {
                "id" -> "Ke hal. $p"
                "ms" -> "Ke hal. $p"
                "tr" -> "Sayfa $p"
                "ur" -> "صفحہ $p"
                "fr" -> "Page $p"
                "ru" -> "Стр. $p"
                else -> null
            }
        }
        if (s.startsWith("Enable GPS once to lock Qibla for ")) {
            val c = s.removePrefix("Enable GPS once to lock Qibla for ").removeSuffix(".")
            return when (lang) {
                "id" -> "Aktifkan GPS sekali untuk mengunci Kiblat di $c."
                "ms" -> "Hidupkan GPS sekali untuk mengunci Kiblat di $c."
                "tr" -> "$c için Kıbleyi kilitlemek üzere GPS'i bir kez açın."
                "ur" -> "$c کے لیے قبلہ مقرر کرنے کو ایک بار GPS آن کریں۔"
                "fr" -> "Activez le GPS une fois pour verrouiller la Qibla à $c."
                "ru" -> "Включите GPS один раз для фиксации Киблы в $c."
                else -> null
            }
        }
        if (s.startsWith("Update Qibla GPS for ")) {
            val c = s.removePrefix("Update Qibla GPS for ").removeSuffix("?")
            return when (lang) {
                "id" -> "Perbarui GPS Kiblat untuk $c?"
                "ms" -> "Kemas kini GPS Kiblat untuk $c?"
                "tr" -> "$c için Kıble GPS'i güncellensin mi?"
                "ur" -> "$c کے لیے قبلہ GPS اپ ڈیٹ کریں؟"
                "fr" -> "Mettre à jour le GPS Qibla pour $c ?"
                "ru" -> "Обновить GPS Киблы для $c?"
                else -> null
            }
        }
        if (s.endsWith(" upcoming")) {
            val n = s.removeSuffix(" upcoming").trim()
            return when (lang) {
                "ar" -> "$n مناسبة قادمة"
                "id" -> "$n mendatang"
                "ms" -> "$n akan datang"
                "tr" -> "$n yaklaşan"
                "ur" -> "$n آنے والے"
                "fr" -> "$n à venir"
                "ru" -> "$n ожидается"
                else -> null
            }
        }
        return null
    }

    fun formatPrayerInMinutes(displayPrayer: String, mins: Int, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "$displayPrayer بعد $mins دقيقة"
        "id" -> "$displayPrayer dalam $mins menit"
        "ms" -> "$displayPrayer dalam $mins minit"
        "tr" -> "$displayPrayer $mins dakika sonra"
        "ur" -> "$displayPrayer $mins منٹ بعد"
        "fr" -> "$displayPrayer dans $mins minutes"
        "ru" -> "$displayPrayer через $mins мин"
        else -> "$displayPrayer in $mins minutes"
    }

    fun formatPrayerNow(displayPrayer: String, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "$displayPrayer · حان وقت الصلاة"
        "id" -> "$displayPrayer · Waktunya Sholat"
        "ms" -> "$displayPrayer · Masuk Waktu Solat"
        "tr" -> "$displayPrayer · Namaz Vakti"
        "ur" -> "$displayPrayer · نماز کا وقت ہو گیا"
        "fr" -> "$displayPrayer · Heure de la prière"
        "ru" -> "$displayPrayer · Время молитвы"
        else -> "$displayPrayer · Time for Prayer"
    }

    fun formatNextBefore(displayPrayer: String, leadMin: Int, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "التالي · ⁦$leadMin⁩ د قبل $displayPrayer"
        "id" -> "Berikut · $leadMin mnt sebelum $displayPrayer"
        "ms" -> "Seterusnya · $leadMin min sebelum $displayPrayer"
        "tr" -> "Sonraki · $displayPrayer vaktine $leadMin dk"
        "ur" -> "اگلا · $displayPrayer سے ⁦$leadMin⁩ منٹ پہلے"
        "fr" -> "Prochain · $leadMin min avant $displayPrayer"
        "ru" -> "След. · за $leadMin мин до $displayPrayer"
        else -> "Next · $leadMin min before $displayPrayer"
    }

    fun formatPrayerIn(displayPrayer: String, durationStr: String, ar: Boolean): String {
        val iso = "⁦$durationStr⁩"
        return when (if (ar) "ar" else activeLang) {
            "ar" -> "$displayPrayer بعد $iso"
            "id" -> "$displayPrayer dalam $iso"
            "ms" -> "$displayPrayer dalam $iso"
            "tr" -> "$displayPrayer vaktine $iso"
            "ur" -> "$displayPrayer میں $iso"
            "fr" -> "$displayPrayer dans $iso"
            "ru" -> "$displayPrayer через $iso"
            else -> "$displayPrayer in $iso"
        }
    }

    fun formatMinutesBeforePrayer(leadMin: Int, prayerName: String, prayerTimeStr: String, ar: Boolean): String {
        val timePart = if (prayerTimeStr.isNotEmpty()) " (⁦$prayerTimeStr⁩)" else ""
        return when (if (ar) "ar" else activeLang) {
            "ar" -> "باقي $leadMin دقيقة على $prayerName$timePart"
            "id" -> "$leadMin menit sebelum $prayerName$timePart"
            "ms" -> "$leadMin minit sebelum $prayerName$timePart"
            "tr" -> "$prayerName vaktine $leadMin dakika kaldı$timePart"
            "ur" -> "$prayerName سے $leadMin منٹ پہلے$timePart"
            "fr" -> "$leadMin min avant $prayerName$timePart"
            "ru" -> "За $leadMin мин до $prayerName$timePart"
            else -> "$leadMin min before $prayerName$timePart"
        }
    }

    fun formatTurnGuidance(right: Boolean, deg: Float, ar: Boolean): String {
        val d = deg.roundToInt()
        return when (if (ar) "ar" else activeLang) {
            "ar" -> if (right) "استدر $d° يميناً" else "استدر $d° يساراً"
            "id" -> if (right) "Putar $d° kanan" else "Putar $d° kiri"
            "ms" -> if (right) "Pusing $d° kanan" else "Pusing $d° kiri"
            "tr" -> if (right) "$d° sağa dönün" else "$d° sola dönün"
            "ur" -> if (right) "$d° دائیں مڑیں" else "$d° بائیں مڑیں"
            "fr" -> if (right) "Tourner $d° droite" else "Tourner $d° gauche"
            "ru" -> if (right) "Поверните $d° вправо" else "Поверните $d° влево"
            else -> if (right) "Turn $d° right" else "Turn $d° left"
        }
    }

    fun formatTomorrowReminder(title: String, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "غداً: $title"
        "id" -> "Besok: $title"
        "ms" -> "Esok: $title"
        "tr" -> "Yarın: $title"
        "ur" -> "کل: $title"
        "fr" -> "Demain : $title"
        "ru" -> "Завтра: $title"
        else -> "Tomorrow: $title"
    }

    fun formatTodayReminder(title: String, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "اليوم: $title"
        "id" -> "Hari ini: $title"
        "ms" -> "Hari ini: $title"
        "tr" -> "Bugün: $title"
        "ur" -> "آج: $title"
        "fr" -> "Aujourd'hui : $title"
        "ru" -> "Сегодня: $title"
        else -> "Today: $title"
    }

    fun formatReminderSub(catLabel: String, slotLabel: String, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "$catLabel · تنبيه $slotLabel قبل الموعد"
        "id" -> "$catLabel · Pengingat $slotLabel sehari sebelumnya"
        "ms" -> "$catLabel · Peringatan $slotLabel sehari sebelum"
        "tr" -> "$catLabel · Bir gün önce $slotLabel hatırlatması"
        "ur" -> "$catLabel · ایک دن پہلے $slotLabel کی یاددہانی"
        "fr" -> "$catLabel · Rappel $slotLabel la veille"
        "ru" -> "$catLabel · Напоминание в $slotLabel накануне"
        else -> "$catLabel · $slotLabel reminder before event"
    }

    fun formatReminderScheduleLine(catLabel: String, isSameDay: Boolean, timesCsv: String, ar: Boolean): String {
        val dayStr = if (isSameDay) tr(ar, "Same Day", "في نفس اليوم") else tr(ar, "Day Before", "قبل الموعد بيوم")
        return if (timesCsv.isNotEmpty()) "$catLabel · $dayStr · $timesCsv" else "$catLabel · $dayStr"
    }

    fun formatReminderDialogInfo(isSameDay: Boolean, timesCsv: String, ar: Boolean): String {
        val dayStr = if (isSameDay) tr(ar, "Same Day", "في نفس اليوم") else tr(ar, "Day Before", "قبل الموعد بيوم")
        return when (if (ar) "ar" else activeLang) {
            "ar" -> "منبه التقويم: $dayStr ($timesCsv)"
            "id" -> "Alarm kalender: $dayStr ($timesCsv)"
            "ms" -> "Penggera kalendar: $dayStr ($timesCsv)"
            "tr" -> "Takvim alarmı: $dayStr ($timesCsv)"
            "ur" -> "کیلنڈر الارم: $dayStr ($timesCsv)"
            "fr" -> "Alarme calendrier : $dayStr ($timesCsv)"
            "ru" -> "Будильник календаря: $dayStr ($timesCsv)"
            else -> "Calendar alarm: $dayStr ($timesCsv)"
        }
    }

    fun trFastingSubName(key: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        return when (lang) {
            "ar" -> when (key) { "suhoor" -> "السحور"; "night" -> "قيام الليل"; else -> "تذكير الصيام" }
            "id" -> when (key) { "suhoor" -> "Sahur"; "night" -> "Sholat Malam"; else -> "Pengingat Puasa" }
            "ms" -> when (key) { "suhoor" -> "Sahur"; "night" -> "Solat Malam"; else -> "Peringatan Puasa" }
            "tr" -> when (key) { "suhoor" -> "Sahur"; "night" -> "Gece Namazı"; else -> "Oruç Hatırlatıcı" }
            "ur" -> when (key) { "suhoor" -> "سحری"; "night" -> "تہجد / نمازِ شب"; else -> "روزہ یاددہانی" }
            "fr" -> when (key) { "suhoor" -> "Souhour"; "night" -> "Prière de nuit"; else -> "Rappel Jeûne" }
            "ru" -> when (key) { "suhoor" -> "Сухур"; "night" -> "Ночная молитва"; else -> "Напоминание о посте" }
            else -> when (key) { "suhoor" -> "Suhoor"; "night" -> "Night Prayer"; else -> "Fasting Reminder" }
        }
    }

    fun formatFastingLead(mins: Int, ar: Boolean): String = when (mins) {
        120 -> tr(ar, "-2 hr", "-٢ س")
        90 -> tr(ar, "-1.5 hr", "-١.٥ س")
        else -> tr(ar, "-1 hr", "-١ س")
    }

    fun formatQuranSub(pageNum: Int, juz: Int, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "ص $pageNum/604 · جزء $juz"
        "id" -> "Hal. $pageNum/604 · Juz $juz"
        "ms" -> "Hal. $pageNum/604 · Juzuk $juz"
        "tr" -> "S. $pageNum/604 · Cüz $juz"
        "ur" -> "صفحہ $pageNum/604 · پارہ $juz"
        "fr" -> "Page $pageNum/604 · Juz $juz"
        "ru" -> "Стр. $pageNum/604 · Джуз $juz"
        else -> "p.$pageNum/604 · Juz $juz"
    }

    fun trPrayersHeading(shortCity: String, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "$shortCity · المواقيت"
        "id" -> "$shortCity · Waktu Salat"
        "ms" -> "$shortCity · Waktu Solat"
        "tr" -> "$shortCity · Vakitler"
        "ur" -> "$shortCity · اوقاتِ نماز"
        "fr" -> "$shortCity · Prières"
        "ru" -> "$shortCity · Намазы"
        else -> "$shortCity Prayers"
    }

    fun formatDaysCountdown(diffDays: Int, ar: Boolean): String {
        val lang = if (ar) "ar" else activeLang
        if (diffDays <= 0) return tr(ar, "Today", "اليوم")
        if (diffDays == 1) {
            return when (lang) {
                "ar" -> "غداً"
                "ur" -> "کل"
                "id", "ms" -> "1h"
                "tr" -> "1g"
                "fr" -> "1j"
                "ru" -> "1д"
                else -> "1d"
            }
        }
        return when (lang) {
            "ar" -> "$diffDays يوم"
            "ur" -> "$diffDays دن"
            "id", "ms" -> "${diffDays}h"
            "tr" -> "${diffDays}g"
            "fr" -> "${diffDays}j"
            "ru" -> "${diffDays}д"
            else -> "${diffDays}d"
        }
    }

    fun formatMonthShort(mIdx: Int, ar: Boolean): String {
        val safeIdx = mIdx.coerceIn(0, 11)
        val lang = if (ar) "ar" else activeLang
        return when (lang) {
            "ar" -> arrayOf("ينا", "فبر", "مار", "أبر", "ماي", "يون", "يول", "أغس", "سبت", "أكت", "نوف", "ديس")[safeIdx]
            "id" -> arrayOf("JAN", "FEB", "MAR", "APR", "MEI", "JUN", "JUL", "AGU", "SEP", "OKT", "NOV", "DES")[safeIdx]
            "ms" -> arrayOf("JAN", "FEB", "MAC", "APR", "MEI", "JUN", "JUL", "OGO", "SEP", "OKT", "NOV", "DIS")[safeIdx]
            "tr" -> arrayOf("OCA", "ŞUB", "MAR", "NİS", "MAY", "HAZ", "TEM", "AĞU", "EYL", "EKİ", "KAS", "ARA")[safeIdx]
            "ur" -> arrayOf("جنو", "فرور", "مارچ", "اپر", "مئی", "جون", "جول", "اگس", "ستم", "اکتو", "نوم", "دسم")[safeIdx]
            "fr" -> arrayOf("JAN", "FÉV", "MAR", "AVR", "MAI", "JUIN", "JUIL", "AOÛ", "SEP", "OCT", "NOV", "DÉC")[safeIdx]
            "ru" -> arrayOf("ЯНВ", "ФЕВ", "МАР", "АПР", "МАЙ", "ИЮН", "ИЮЛ", "АВГ", "СЕН", "ОКТ", "НОЯ", "ДЕК")[safeIdx]
            else -> arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")[safeIdx]
        }
    }

    fun formatStopMarkSummary(page: Int, surahLabel: String, ayah: Int, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "صفحة $page · $surahLabel · الآية $ayah"
        "id" -> "Hal. $page · $surahLabel · Ayat $ayah"
        "ms" -> "Hal. $page · $surahLabel · Ayat $ayah"
        "tr" -> "Sayfa $page · $surahLabel · Ayet $ayah"
        "ur" -> "صفحہ $page · $surahLabel · آیت $ayah"
        "fr" -> "Page $page · $surahLabel · Verset $ayah"
        "ru" -> "Стр. $page · $surahLabel · Аят $ayah"
        else -> "Page $page · $surahLabel · Ayah $ayah"
    }

    fun formatStopMarkSummary(page: Int, surah: Int, ayah: Int, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "صفحة $page · سورة $surah · آية $ayah"
        "id" -> "Halaman $page · Surah $surah · Ayat $ayah"
        "ms" -> "Halaman $page · Surah $surah · Ayah $ayah"
        "tr" -> "Sayfa $page · Sure $surah · Ayet $ayah"
        "ur" -> "صفحہ $page · سورہ $surah · آیت $ayah"
        "fr" -> "Page $page · Sourate $surah · Verset $ayah"
        "ru" -> "Стр. $page · Сура $surah · Аят $ayah"
        else -> "Page $page · Surah $surah · Ayah $ayah"
    }

    fun trStopHere(ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> "توقف هنا"
        "id" -> "Berhenti di sini"
        "ms" -> "Berhenti di sini"
        "tr" -> "Burada dur"
        "ur" -> "یہاں رکیں"
        "fr" -> "Arrêt ici"
        "ru" -> "Остановка здесь"
        else -> "Stop here"
    }

    fun formatPhoneDrift(fast: Boolean, mins: Int, secs: Int, ar: Boolean): String {
        val lang = if (ar) "ar" else activeLang
        return when (lang) {
            "ar" -> {
                val lbl = if (mins > 0) "${mins}د ${secs}ث" else "${secs}ث"
                if (fast) "ساعة الهاتف متقدمة $lbl" else "ساعة الهاتف متأخرة $lbl"
            }
            "id" -> {
                val lbl = if (mins > 0) "${mins}m ${secs}d" else "${secs}d"
                if (fast) "Jam HP lebih cepat $lbl (diabaikan)" else "Jam HP lebih lambat $lbl (diabaikan)"
            }
            "ms" -> {
                val lbl = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                if (fast) "Jam telefon cepat $lbl (diabaikan)" else "Jam telefon lambat $lbl (diabaikan)"
            }
            "tr" -> {
                val lbl = if (mins > 0) "${mins}dk ${secs}sn" else "${secs}sn"
                if (fast) "Telefon saati $lbl ileri (yok sayıldı)" else "Telefon saati $lbl geri (yok sayıldı)"
            }
            "ur" -> {
                val lbl = if (mins > 0) "$mins منٹ $secs سیکنڈ" else "$secs سیکنڈ"
                if (fast) "فون کی گھڑی $lbl آگے ہے" else "فون کی گھڑی $lbl پیچھے ہے"
            }
            "fr" -> {
                val lbl = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                if (fast) "Téléphone en avance de $lbl (ignoré)" else "Téléphone en retard de $lbl (ignoré)"
            }
            "ru" -> {
                val lbl = if (mins > 0) "$mins м $secs с" else "$secs с"
                if (fast) "Часы телефона спешат на $lbl" else "Часы телефона отстают на $lbl"
            }
            else -> {
                val lbl = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                if (fast) "Phone clock is $lbl fast (ignored)" else "Phone clock is $lbl slow (ignored)"
            }
        }
    }

    fun trPrayerName(pid: String, isFri: Boolean, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        return when (lang) {
            "ar" -> when (pid) {
                "Fajr" -> "الفجر"
                "Sunrise" -> "الشروق"
                "Dhuhr" -> if (isFri) "الجمعة" else "الظهر"
                "Asr" -> "العصر"
                "Maghrib" -> "المغرب"
                "Isha" -> "العشاء"
                else -> pid
            }
            "id" -> when (pid) {
                "Fajr" -> "Subuh"
                "Sunrise" -> "Syuruq"
                "Dhuhr" -> if (isFri) "Jumat" else "Zuhur"
                "Asr" -> "Asar"
                "Maghrib" -> "Maghrib"
                "Isha" -> "Isya"
                else -> pid
            }
            "ms" -> when (pid) {
                "Fajr" -> "Subuh"
                "Sunrise" -> "Syuruk"
                "Dhuhr" -> if (isFri) "Jumaat" else "Zuhur"
                "Asr" -> "Asar"
                "Maghrib" -> "Maghrib"
                "Isha" -> "Isyak"
                else -> pid
            }
            "tr" -> when (pid) {
                "Fajr" -> "Sabah"
                "Sunrise" -> "Güneş"
                "Dhuhr" -> if (isFri) "Cuma" else "Öğle"
                "Asr" -> "İkindi"
                "Maghrib" -> "Akşam"
                "Isha" -> "Yatsı"
                else -> pid
            }
            "ur" -> when (pid) {
                "Fajr" -> "فجر"
                "Sunrise" -> "طلوعِ آفتاب"
                "Dhuhr" -> if (isFri) "جمعہ" else "ظہر"
                "Asr" -> "عصر"
                "Maghrib" -> "مغرب"
                "Isha" -> "عشاء"
                else -> pid
            }
            "fr" -> when (pid) {
                "Fajr" -> "Fajr"
                "Sunrise" -> "Chourouq"
                "Dhuhr" -> if (isFri) "Jumu'ah" else "Dhuhr"
                "Asr" -> "Asr"
                "Maghrib" -> "Maghrib"
                "Isha" -> "Isha"
                else -> pid
            }
            "ru" -> when (pid) {
                "Fajr" -> "Фаджр"
                "Sunrise" -> "Восход"
                "Dhuhr" -> if (isFri) "Джума" else "Зухр"
                "Asr" -> "Аср"
                "Maghrib" -> "Магриб"
                "Isha" -> "Иша"
                else -> pid
            }
            else -> if (isFri && pid == "Dhuhr") "Al-Jumu'ah" else pid
        }
    }

    fun trPrayerAlt(pid: String, isFri: Boolean, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "ar") return ""
        if (lang == "ur") {
            return if (isFri && pid == "Dhuhr") "Al-Jumu'ah" else pid
        }
        return when (pid) {
            "Fajr" -> "الفجر"
            "Sunrise" -> "الشروق"
            "Dhuhr" -> if (isFri) "الجمعة" else "الظهر"
            "Asr" -> "العصر"
            "Maghrib" -> "المغرب"
            "Isha" -> "العشاء"
            else -> ""
        }
    }

    fun trMethodName(method: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "en") return method
        val low = method.lowercase(Locale.US)
        return when (lang) {
            "ar" -> when {
                low.contains("egypt") -> "الهيئة المصرية العامة للمساحة"
                low.contains("muslim world") -> "رابطة العالم الإسلامي"
                low.contains("umm al-qura") -> "جامعة أم القرى"
                low.contains("north america") || low.contains("isna") -> "الجمعية الإسلامية بأمريكا الشمالية"
                low.contains("karachi") -> "جامعة العلوم الإسلامية بكراتشي"
                low.contains("diyanet") -> "رئاسة الشؤون الدينية التركية"
                low.contains("islamic prayer authority") -> "هيئة المواقيت الإسلامية"
                else -> method
            }
            "id" -> when {
                low.contains("egypt") -> "Otoritas Survei Mesir"
                low.contains("muslim world") -> "Liga Muslim Dunia"
                low.contains("umm al-qura") -> "Umm al-Qura"
                low.contains("north america") || low.contains("isna") -> "ISNA Amerika Utara"
                low.contains("karachi") -> "Universitas Karachi"
                low.contains("diyanet") -> "Diyanet Turki"
                else -> "Otoritas Jadwal Sholat"
            }
            "ms" -> when {
                low.contains("egypt") -> "Pihak Berkuasa Ukur Mesir"
                low.contains("muslim world") -> "Liga Muslim Sedunia"
                low.contains("umm al-qura") -> "Umm al-Qura"
                low.contains("north america") || low.contains("isna") -> "ISNA Amerika Utara"
                low.contains("karachi") -> "Universiti Karachi"
                low.contains("diyanet") -> "Diyanet Turki"
                else -> "Pihak Berkuasa Waktu Solat"
            }
            "tr" -> when {
                low.contains("egypt") -> "Mısır Genel Kadastro Kurumu"
                low.contains("muslim world") -> "İslam Dünyası Birliği (MWL)"
                low.contains("umm al-qura") -> "Ümmü'l-Kura"
                low.contains("north america") || low.contains("isna") -> "ISNA Kuzey Amerika"
                low.contains("karachi") -> "Karaçi Üniversitesi"
                low.contains("diyanet") -> "T.C. Diyanet İşleri Başkanlığı"
                else -> "Namaz Vakitleri Kurumu"
            }
            "ur" -> when {
                low.contains("egypt") -> "مصری جنرل اتھارٹی آف سروے"
                low.contains("muslim world") -> "رابطہ عالمِ اسلامی"
                low.contains("umm al-qura") -> "جامعہ ام القریٰ"
                low.contains("north america") || low.contains("isna") -> "اسنا شمالی امریکہ"
                low.contains("karachi") -> "جامعہ العلوم الاسلامیہ کراچی"
                low.contains("diyanet") -> "ترک دیانت اتھارٹی"
                else -> "اسلامی اوقاتِ نماز اتھارٹی"
            }
            "fr" -> when {
                low.contains("egypt") -> "Autorité générale égyptienne"
                low.contains("muslim world") -> "Ligue islamique mondiale"
                low.contains("umm al-qura") -> "Umm al-Qura"
                low.contains("north america") || low.contains("isna") -> "ISNA Amérique du Nord"
                low.contains("karachi") -> "Université de Karachi"
                low.contains("diyanet") -> "Diyanet (Turquie)"
                else -> "Autorité des horaires de prière"
            }
            "ru" -> when {
                low.contains("egypt") -> "Египетское управление"
                low.contains("muslim world") -> "Всемирная исламская лига"
                low.contains("umm al-qura") -> "Умм аль-Кура"
                low.contains("north america") || low.contains("isna") -> "ISNA (Северная Америка)"
                low.contains("karachi") -> "Университет Карачи"
                low.contains("diyanet") -> "Управление по делам религии Турции"
                else -> "Исламское управление расписания"
            }
            else -> method
        }
    }

    fun trCityName(place: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "en") return place
        val low = place.lowercase(Locale.US).trim()
        if (lang == "ur") {
            return when {
                low.startsWith("alexandria") -> if (low.contains(",")) "اسکندریہ، مصر" else "اسکندریہ"
                low.startsWith("cairo") -> if (low.contains(",")) "قاہرہ، مصر" else "قاہرہ"
                low.startsWith("giza") -> "گیزہ، مصر"
                low.startsWith("makkah") || low.startsWith("mecca") -> "مکہ مکرمہ، سعودی عرب"
                low.startsWith("madinah") || low.startsWith("medina") -> "مدینہ منورہ، سعودی عرب"
                low.startsWith("riyadh") -> "ریاض، سعودی عرب"
                low.startsWith("jeddah") -> "جدہ، سعودی عرب"
                low.startsWith("dubai") -> "دبئی، امارات"
                low.startsWith("istanbul") -> "استنبول، ترکی"
                low.startsWith("london") -> "لندن، برطانیہ"
                else -> place
            }
        }
        if (lang != "ar") return place
        return when {
            low.startsWith("alexandria") -> if (low.contains(",")) "الإسكندرية، مصر" else "الإسكندرية"
            low.startsWith("cairo") -> if (low.contains(",")) "القاهرة، مصر" else "القاهرة"
            low.startsWith("giza") -> if (low.contains(",")) "الجيزة، مصر" else "الجيزة"
            low.startsWith("makkah") || low.startsWith("mecca") -> "مكة المكرمة، السعودية"
            low.startsWith("madinah") || low.startsWith("medina") -> "المدينة المنورة، السعودية"
            low.startsWith("riyadh") -> "الرياض، السعودية"
            low.startsWith("jeddah") -> "جدة، السعودية"
            low.startsWith("dubai") -> "دبي، الإمارات"
            low.startsWith("abu dhabi") -> "أبوظبي، الإمارات"
            low.startsWith("istanbul") -> "إسطنبول، تركيا"
            low.startsWith("london") -> "لندن، المملكة المتحدة"
            low.startsWith("new york") -> "نيويورك، الولايات المتحدة"
            low.startsWith("paris") -> "باريس، فرنسا"
            low.startsWith("tokyo") -> "طوكيو، اليابان"
            else -> place
        }
    }

    fun trCountryName(cc: String, enFallback: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "en") return enFallback
        val up = cc.uppercase(Locale.US)
        if (lang == "ar") {
            return when (up) {
                "EG" -> "مصر"; "SA" -> "السعودية"; "AE" -> "الإمارات"; "TR" -> "تركيا"
                "GB" -> "المملكة المتحدة"; "US" -> "الولايات المتحدة"; "FR" -> "فرنسا"; "JP" -> "اليابان"
                "KW" -> "الكويت"; "QA" -> "قطر"; "BH" -> "البحرين"; "OM" -> "عُمان"
                "JO" -> "الأردن"; "LB" -> "لبنان"; "MA" -> "المغرب"; "DZ" -> "الجزائر"; "TN" -> "تونس"
                "IQ" -> "العراق"; "PS" -> "فلسطين"; "SD" -> "السودان"; "LY" -> "ليبيا"
                "PK" -> "باكستان"; "ID" -> "إندونيسيا"; "MY" -> "ماليزيا"; "IN" -> "الهند"; "BD" -> "بنغلاديش"
                "CA" -> "كندا"; "DE" -> "ألمانيا"; "ES" -> "إسبانيا"; "IT" -> "إيطاليا"; "NL" -> "هولندا"
                "AU" -> "أستراليا"; "CN" -> "الصين"; "KR" -> "كوريا الجنوبية"; "BR" -> "البرازيل"
                else -> enFallback
            }
        }
        return when (lang) {
            "id" -> when (up) {
                "EG" -> "Mesir"; "SA" -> "Arab Saudi"; "AE" -> "UEA"; "TR" -> "Turki"; "PK" -> "Pakistan"
                "ID" -> "Indonesia"; "MY" -> "Malaysia"; "IN" -> "India"; "GB" -> "Inggris"
                "US" -> "Amerika Serikat"; "FR" -> "Prancis"; "DE" -> "Jerman"; "AU" -> "Australia"; "JP" -> "Jepang"
                else -> enFallback
            }
            "ms" -> when (up) {
                "EG" -> "Mesir"; "SA" -> "Arab Saudi"; "AE" -> "UAE"; "TR" -> "Turki"; "PK" -> "Pakistan"
                "ID" -> "Indonesia"; "MY" -> "Malaysia"; "IN" -> "India"; "GB" -> "United Kingdom"
                "US" -> "Amerika Syarikat"; "FR" -> "Perancis"; "DE" -> "Jerman"; "AU" -> "Australia"; "JP" -> "Jepun"
                else -> enFallback
            }
            "tr" -> when (up) {
                "EG" -> "Mısır"; "SA" -> "Suudi Arabistan"; "AE" -> "BAE"; "KW" -> "Kuveyt"; "QA" -> "Katar"
                "JO" -> "Ürdün"; "MA" -> "Fas"; "TR" -> "Türkiye"; "PK" -> "Pakistan"
                "ID" -> "Endonezya"; "MY" -> "Malezya"; "GB" -> "Birleşik Krallık"
                "US" -> "ABD"; "FR" -> "Fransa"; "DE" -> "Almanya"; "JP" -> "Japonya"
                else -> enFallback
            }
            "ur" -> when (up) {
                "EG" -> "مصر"; "SA" -> "سعودی عرب"; "AE" -> "متحدہ عرب امارات"; "KW" -> "کویت"; "QA" -> "قطر"
                "TR" -> "ترکی"; "PK" -> "پاکستان"; "ID" -> "انڈونیشیا"; "MY" -> "ملائیشیا"
                "IN" -> "بھارت"; "BD" -> "بنگلہ دیش"; "GB" -> "برطانیہ"; "US" -> "امریکہ"; "FR" -> "فرانس"; "JP" -> "جاپان"
                else -> enFallback
            }
            "fr" -> when (up) {
                "EG" -> "Égypte"; "SA" -> "Arabie saoudite"; "AE" -> "Émirats arabes unis"
                "KW" -> "Koweït"; "QA" -> "Qatar"; "MA" -> "Maroc"; "DZ" -> "Algérie"; "TN" -> "Tunisie"
                "TR" -> "Turquie"; "PK" -> "Pakistan"; "ID" -> "Indonésie"; "MY" -> "Malaisie"
                "GB" -> "Royaume-Uni"; "US" -> "États-Unis"; "CA" -> "Canada"; "FR" -> "France"; "DE" -> "Allemagne"; "JP" -> "Japon"
                else -> enFallback
            }
            "ru" -> when (up) {
                "EG" -> "Египет"; "SA" -> "Саудовская Аравия"; "AE" -> "ОАЭ"; "KW" -> "Кувейт"; "QA" -> "Катар"
                "TR" -> "Турция"; "PK" -> "Пакистан"; "ID" -> "Индонезия"; "MY" -> "Малайзия"; "IN" -> "Индия"
                "GB" -> "Великобритания"; "US" -> "США"; "FR" -> "Франция"; "DE" -> "Германия"; "JP" -> "Япония"
                else -> enFallback
            }
            else -> enFallback
        }
    }

    fun trCardinal(dir: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "ar") {
            return when (dir) {
                "N" -> "ش"; "NE" -> "ش.ق"; "E" -> "ق"; "SE" -> "ج.ق"
                "S" -> "ج"; "SW" -> "ج.غ"; "W" -> "غ"; "NW" -> "ش.غ"
                else -> dir
            }
        }
        return when (lang) {
            "id" -> when (dir) { "N" -> "U"; "NE" -> "TL"; "E" -> "T"; "SE" -> "TG"; "S" -> "S"; "SW" -> "BD"; "W" -> "B"; "NW" -> "BL"; else -> dir }
            "ms" -> when (dir) { "N" -> "U"; "NE" -> "TL"; "E" -> "T"; "SE" -> "TG"; "S" -> "S"; "SW" -> "BD"; "W" -> "B"; "NW" -> "BL"; else -> dir }
            "tr" -> when (dir) { "N" -> "K"; "NE" -> "KD"; "E" -> "D"; "SE" -> "GD"; "S" -> "G"; "SW" -> "GB"; "W" -> "B"; "NW" -> "KB"; else -> dir }
            "ur" -> when (dir) { "N" -> "ش"; "NE" -> "ش.م"; "E" -> "م"; "SE" -> "ج.م"; "S" -> "ج"; "SW" -> "ج.غ"; "W" -> "غ"; "NW" -> "ش.غ"; else -> dir }
            "fr" -> when (dir) { "N" -> "N"; "NE" -> "NE"; "E" -> "E"; "SE" -> "SE"; "S" -> "S"; "SW" -> "SO"; "W" -> "O"; "NW" -> "NO"; else -> dir }
            "ru" -> when (dir) { "N" -> "С"; "NE" -> "СВ"; "E" -> "В"; "SE" -> "ЮВ"; "S" -> "Ю"; "SW" -> "ЮЗ"; "W" -> "З"; "NW" -> "СЗ"; else -> dir }
            else -> dir
        }
    }

    fun trToneName(key: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        return when (lang) {
            "ar" -> when (key) { "bell" -> "جرس الصباح"; "ascending" -> "نداء متصاعد"; else -> "نغمة المدينة الهادئة" }
            "id" -> when (key) { "bell" -> "Lonceng Pagi"; "ascending" -> "Nada Bertingkat"; else -> "Madinah Lembut" }
            "ms" -> when (key) { "bell" -> "Loceng Pagi"; "ascending" -> "Panggilan Menaik"; else -> "Madinah Lembut" }
            "tr" -> when (key) { "bell" -> "Sabah Zili"; "ascending" -> "Yükselen Çağrı"; else -> "Yumuşak Medine" }
            "ur" -> when (key) { "bell" -> "صبح کی گھنٹی"; "ascending" -> "ابھرتی صدا"; else -> "نرم مدینہ" }
            "fr" -> when (key) { "bell" -> "Cloche du matin"; "ascending" -> "Appel ascendant"; else -> "Douce Médine" }
            "ru" -> when (key) { "bell" -> "Утренний звон"; "ascending" -> "Восходящий сигнал"; else -> "Мягкая Медина" }
            else -> when (key) { "bell" -> "Morning Bell"; "ascending" -> "Ascending Call"; else -> "Soft Medina" }
        }
    }

    fun trToneDesc(key: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        return when (lang) {
            "ar" -> when (key) { "bell" -> "رنين ثلاثي واضح للاستيقاظ"; "ascending" -> "نغمة ثلاثية متدرجة"; else -> "تنبيه فجر لطيف وهادئ" }
            "id" -> when (key) { "bell" -> "Bel tiga kali untuk bangun"; "ascending" -> "3 nada naik bertahap"; else -> "Nada lembut sebelum subuh" }
            "ms" -> when (key) { "bell" -> "Loceng tiga kali"; "ascending" -> "3 nada menaik"; else -> "Nada lembut sebelum subuh" }
            "tr" -> when (key) { "bell" -> "Üçlü uyanma zili"; "ascending" -> "Yükselen 3 notalı ses"; else -> "Nazik imsak öncesi zil" }
            "ur" -> when (key) { "bell" -> "تین بار بجنے والی گھنٹی"; "ascending" -> "بتدرج ابھرتا تین سُروں کا نغمہ"; else -> "فجر سے قبل پرسکون گھنٹی" }
            "fr" -> when (key) { "bell" -> "Triple sonnerie réveil"; "ascending" -> "Carillon 3 notes"; else -> "Douce sonnerie pré-aube" }
            "ru" -> when (key) { "bell" -> "Тройной сигнал пробуждения"; "ascending" -> "Восходящий 3-нотный звон"; else -> "Мягкий сигнал перед Фаджром" }
            else -> when (key) { "bell" -> "Triple wake-up bell"; "ascending" -> "Rising 3-note chime"; else -> "Gentle pre-dawn chime" }
        }
    }

    fun trReminderCategory(cat: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        return when (lang) {
            "ar" -> when (cat) { "vacation" -> "إجازة"; "festival" -> "عيد"; "fasting" -> "صيام"; else -> "تذكير" }
            "id" -> when (cat) { "vacation" -> "Libur"; "festival" -> "Hari Raya"; "fasting" -> "Puasa"; else -> "Pengingat" }
            "ms" -> when (cat) { "vacation" -> "Cuti"; "festival" -> "Perayaan"; "fasting" -> "Puasa"; else -> "Peringatan" }
            "tr" -> when (cat) { "vacation" -> "Tatil"; "festival" -> "Bayram"; "fasting" -> "Oruç"; else -> "Hatırlatma" }
            "ur" -> when (cat) { "vacation" -> "تعطیل"; "festival" -> "تہوار"; "fasting" -> "روزہ"; else -> "یاددہانی" }
            "fr" -> when (cat) { "vacation" -> "Congé"; "festival" -> "Fête"; "fasting" -> "Jeûne"; else -> "Rappel" }
            "ru" -> when (cat) { "vacation" -> "Отпуск"; "festival" -> "Праздник"; "fasting" -> "Пост"; else -> "Напоминание" }
            else -> when (cat) { "vacation" -> "Vacation"; "festival" -> "Festival"; "fasting" -> "Fasting"; else -> "Reminder" }
        }
    }

    fun trHolidayTitle(name: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "en") return name
        if (name.startsWith("Moon Sighting Observation (") && name.endsWith(" Crescent)")) {
            val monthPart = name.removePrefix("Moon Sighting Observation (").removeSuffix(" Crescent)")
            return when (lang) {
                "ar" -> "استطلاع هلال $monthPart"
                "id" -> "Rukyatul Hilal ($monthPart)"
                "ms" -> "Cerapan Hilal ($monthPart)"
                "tr" -> "Hilal Gözlemi ($monthPart)"
                "ur" -> "رویتِ ہلال ($monthPart)"
                "fr" -> "Observation du croissant ($monthPart)"
                "ru" -> "Наблюдение серпа ($monthPart)"
                else -> name
            }
        }
        if (name.startsWith("Eid Al-Fitr (Day ")) {
            val d = name.removePrefix("Eid Al-Fitr (Day ").removeSuffix(")")
            return when (lang) {
                "ar" -> "عيد الفطر المبارك (اليوم $d)"
                "id" -> "Idulfitri (Hari $d)"
                "ms" -> "Hari Raya Aidilfitri (Hari $d)"
                "tr" -> "Ramazan Bayramı ($d. Gün)"
                "ur" -> "عید الفطر (دن $d)"
                "fr" -> "Aïd el-Fitr (Jour $d)"
                "ru" -> "Ид аль-Фитр (День $d)"
                else -> name
            }
        }
        if (name.startsWith("Eid Al-Adha (Day ")) {
            val d = name.removePrefix("Eid Al-Adha (Day ").removeSuffix(")")
            return when (lang) {
                "ar" -> "عيد الأضحى المبارك (اليوم $d)"
                "id" -> "Iduladha (Hari $d)"
                "ms" -> "Hari Raya Aidiladha (Hari $d)"
                "tr" -> "Kurban Bayramı ($d. Gün)"
                "ur" -> "عید الاضحیٰ (دن $d)"
                "fr" -> "Aïd el-Adha (Jour $d)"
                "ru" -> "Ид аль-Адха (День $d)"
                else -> name
            }
        }
        if (lang == "ar") {
            return when (name) {
                "Coptic Christmas Day" -> "عيد الميلاد المجيد"
                "January 25 Revolution & Police Day" -> "ثورة ٢٥ يناير وعيد الشرطة"
                "Coptic Easter Sunday" -> "أحد القيامة المجيد"
                "Sham El-Nessim (Spring Festival)" -> "شم النسيم"
                "Sinai Liberation Day" -> "عيد تحرير سيناء"
                "Labour Day", "Labor Day" -> "عيد العمال"
                "June 30 Revolution Day" -> "ثورة ٣٠ يونيو"
                "July 23 Revolution Day" -> "ثورة ٢٣ يوليو"
                "Armed Forces Day" -> "عيد القوات المسلحة (٦ أكتوبر)"
                "Saudi Founding Day" -> "يوم التأسيس السعودي"
                "Saudi Flag Day" -> "يوم العلم السعودي"
                "Saudi National Day" -> "اليوم الوطني السعودي"
                "New Year's Day" -> "رأس السنة الميلادية"
                "Commemoration Day" -> "يوم الشهيد الإماراتي"
                "UAE National Day" -> "اليوم الوطني الإماراتي"
                "UAE National Day Holiday" -> "عطلة اليوم الوطني الإماراتي"
                "Good Friday" -> "الجمعة العظيمة"
                "Easter Monday" -> "إثنين الفصح"
                "Early May Bank Holiday" -> "عطلة أوائل مايو"
                "Spring Bank Holiday" -> "عطلة الربيع الرسمية"
                "Summer Bank Holiday" -> "عطلة الصيف الرسمية"
                "Martin Luther King Jr. Day" -> "يوم مارتن لوثر كينغ"
                "Presidents' Day" -> "يوم الرؤساء"
                "Memorial Day" -> "يوم الذكرى"
                "Juneteenth National Independence Day" -> "عيد التحرر الوطني"
                "Thanksgiving Day" -> "عيد الشكر"
                "Bastille Day" -> "العيد الوطني الفرنسي"
                "Armistice Day" -> "يوم الهدنة"
                "Victory in Europe Day" -> "يوم النصر في أوروبا"
                "Christmas Day" -> "عيد الميلاد"
                "Boxing Day" -> "يوم الصناديق"
                "Independence Day" -> "عيد الاستقلال"
                "Veterans Day" -> "يوم المحاربين القدامى"
                "International Workers' Day" -> "عيد العمال العالمي"
                "Islamic New Year (1 Muharram)" -> "رأس السنة الهجرية (١ محرم)"
                "Day of Ashura (10 Muharram)" -> "يوم عاشوراء (١٠ محرم)"
                "Mawlid al-Nabi" -> "المولد النبوي الشريف"
                "Al-Isra' wal-Mi'raj" -> "الإسراء والمعراج"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "ليلة النصف من شعبان"
                "Start of Ramadan" -> "بداية شهر رمضان"
                "Laylat al-Qadr (27 Ramadan)" -> "ليلة القدر (٢٧ رمضان)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "وقفة عرفات (٩ ذو الحجة)"
                "Bank Holiday" -> "عطلة بنكية"
                "Federal Holiday" -> "عطلة فيدرالية"
                "Official Holiday" -> "عطلة رسمية"
                "National Holiday" -> "عيد وطني"
                "Public Holiday" -> "عطلة عامة"
                "Official Vacation" -> "إجازة رسمية"
                "Official Vacation & Festival" -> "إجازة ومناسبة رسمية"
                "Islamic Festival" -> "مناسبة إسلامية"
                "Islamic Observance" -> "تحري الهلال / مناسبة إسلامية"
                "Ramadan Festival" -> "مناسبة رمضانية"
                "Religious Festival" -> "عيد ديني"
                "National Observance" -> "مناسبة وطنية"
                else -> name
            }
        }
        return when (lang) {
            "id" -> when (name) {
                "New Year's Day" -> "Tahun Baru Masehi"
                "Good Friday" -> "Wafat Yesus Kristus"
                "Easter Monday" -> "Senin Paskah"
                "Christmas Day" -> "Hari Raya Natal"
                "Independence Day" -> "Hari Kemerdekaan"
                "Labor Day", "Labour Day" -> "Hari Buruh"
                "Islamic New Year (1 Muharram)" -> "Tahun Baru Islam (1 Muharram)"
                "Day of Ashura (10 Muharram)" -> "Hari Asyura (10 Muharram)"
                "Mawlid al-Nabi" -> "Maulid Nabi Muhammad"
                "Al-Isra' wal-Mi'raj" -> "Isra Mikraj"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "Nisfu Syaban"
                "Start of Ramadan" -> "Awal Ramadan"
                "Laylat al-Qadr (27 Ramadan)" -> "Lailatul Qadar (27 Ramadan)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "Hari Arafah (9 Zulhijah)"
                "Official Vacation" -> "Cuti Resmi"
                "Official Vacation & Festival" -> "Libur & Perayaan Resmi"
                "Islamic Festival" -> "Hari Besar Islam"
                "Islamic Observance" -> "Peringatan Islam"
                "Ramadan Festival" -> "Perayaan Ramadan"
                "Religious Festival" -> "Hari Raya Keagamaan"
                "National Observance" -> "Peringatan Nasional"
                "Official Holiday" -> "Hari Libur Resmi"
                "National Holiday" -> "Hari Libur Nasional"
                "Public Holiday" -> "Hari Libur Umum"
                "Bank Holiday" -> "Libur Bank"
                "Federal Holiday" -> "Libur Federal"
                else -> name
            }
            "ms" -> when (name) {
                "New Year's Day" -> "Hari Tahun Baru"
                "Good Friday" -> "Jumaat Agung"
                "Easter Monday" -> "Isnin Paskah"
                "Christmas Day" -> "Hari Krismas"
                "Independence Day" -> "Hari Kebangsaan"
                "Labor Day", "Labour Day" -> "Hari Pekerja"
                "Islamic New Year (1 Muharram)" -> "Awal Muharam (1 Muharam)"
                "Day of Ashura (10 Muharram)" -> "Hari Asyura (10 Muharam)"
                "Mawlid al-Nabi" -> "Maulidur Rasul"
                "Al-Isra' wal-Mi'raj" -> "Israk dan Mikraj"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "Nisfu Syaaban"
                "Start of Ramadan" -> "Awal Ramadan"
                "Laylat al-Qadr (27 Ramadan)" -> "Lailatulqadar (27 Ramadan)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "Hari Arafah (9 Zulhijah)"
                "Official Vacation" -> "Cuti Rasmi"
                "Official Vacation & Festival" -> "Cuti & Perayaan Rasmi"
                "Islamic Festival" -> "Perayaan Islam"
                "Islamic Observance" -> "Cerapan & Hari Islam"
                "Ramadan Festival" -> "Perayaan Ramadan"
                "Religious Festival" -> "Perayaan Agama"
                "National Observance" -> "Sambutan Kebangsaan"
                "Official Holiday" -> "Cuti Rasmi"
                "National Holiday" -> "Hari Kebangsaan"
                "Public Holiday" -> "Cuti Umum"
                "Bank Holiday" -> "Cuti Bank"
                "Federal Holiday" -> "Cuti Persekutuan"
                else -> name
            }
            "tr" -> when (name) {
                "New Year's Day" -> "Yılbaşı"
                "Good Friday" -> "Kutsal Cuma"
                "Easter Monday" -> "Paskalya Pazartesisi"
                "Christmas Day" -> "Noel"
                "Independence Day" -> "Bağımsızlık Günü"
                "Labor Day" -> "Emek ve Dayanışma Günü"
                "Labour Day" -> "İşçi Bayramı"
                "Islamic New Year (1 Muharram)" -> "Hicri Yılbaşı (1 Muharrem)"
                "Day of Ashura (10 Muharram)" -> "Aşure Günü (10 Muharrem)"
                "Mawlid al-Nabi" -> "Mevlid Kandili"
                "Al-Isra' wal-Mi'raj" -> "Miraç Kandili"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "Berat Kandili"
                "Start of Ramadan" -> "Ramazan Başlangıcı"
                "Laylat al-Qadr (27 Ramadan)" -> "Kadir Gecesi (27 Ramazan)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "Arefe Günü (9 Zilhicce)"
                "Official Vacation" -> "Resmî Tatil"
                "Official Vacation & Festival" -> "Resmî Tatil ve Bayram"
                "Islamic Festival" -> "Dinî Gün / Bayram"
                "Islamic Observance" -> "İslami Gözlem"
                "Ramadan Festival" -> "Ramazan Etkinliği"
                "Religious Festival" -> "Dinî Bayram"
                "National Observance" -> "Millî Anma Günü"
                "Official Holiday" -> "Resmî Tatil"
                "National Holiday" -> "Millî Bayram"
                "Public Holiday" -> "Resmî Tatil"
                "Bank Holiday" -> "Banka Tatili"
                "Federal Holiday" -> "Federal Tatil"
                else -> name
            }
            "ur" -> when (name) {
                "New Year's Day" -> "نئے سال کا دن"
                "Good Friday" -> "گڈ فرائیڈے"
                "Easter Monday" -> "ایسٹر پیر"
                "Christmas Day" -> "کرسمس"
                "Independence Day" -> "یومِ آزادی"
                "Labor Day", "Labour Day" -> "یومِ مزدور"
                "Islamic New Year (1 Muharram)" -> "نیا اسلامی سال (١ محرم)"
                "Day of Ashura (10 Muharram)" -> "یومِ عاشورہ (١٠ محرم)"
                "Mawlid al-Nabi" -> "عید میلاد النبی ﷺ"
                "Al-Isra' wal-Mi'raj" -> "شبِ معراج"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "شبِ برات"
                "Start of Ramadan" -> "آغازِ رمضان"
                "Laylat al-Qadr (27 Ramadan)" -> "شبِ قدر (٢٧ رمضان)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "یومِ عرفہ (٩ ذوالحجہ)"
                "Official Vacation" -> "سرکاری چھٹی"
                "Official Vacation & Festival" -> "سرکاری تعطیل اور تہوار"
                "Islamic Festival" -> "اسلامی تہوار"
                "Islamic Observance" -> "اسلامی دن / رویتِ ہلال"
                "Ramadan Festival" -> "رمضان کی مناسبت"
                "Religious Festival" -> "مذہبی تہوار"
                "National Observance" -> "قومی دن"
                "Official Holiday" -> "سرکاری تعطیل"
                "National Holiday" -> "قومی تعطیل"
                "Public Holiday" -> "عام تعطیل"
                "Bank Holiday" -> "بینک تعطیل"
                "Federal Holiday" -> "وفاقی تعطیل"
                else -> name
            }
            "fr" -> when (name) {
                "New Year's Day" -> "Jour de l'An"
                "Good Friday" -> "Vendredi saint"
                "Easter Monday" -> "Lundi de Pâques"
                "Christmas Day" -> "Noël"
                "Boxing Day" -> "Lendemain de Noël"
                "Independence Day" -> "Fête de l’Indépendance"
                "Labor Day", "Labour Day" -> "Fête du Travail"
                "Thanksgiving Day" -> "Action de grâce"
                "Islamic New Year (1 Muharram)" -> "Nouvel An hégirien (1 Muharram)"
                "Day of Ashura (10 Muharram)" -> "Achoura (10 Muharram)"
                "Mawlid al-Nabi" -> "Mawlid al-Nabi"
                "Al-Isra' wal-Mi'raj" -> "Al-Isra wal-Mi'raj"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "Mi-Chaabane (Laylat al-Bara'ah)"
                "Start of Ramadan" -> "Début du Ramadan"
                "Laylat al-Qadr (27 Ramadan)" -> "Laylat al-Qadr (27 Ramadan)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "Jour d'Arafah (9 Dhu al-Hijjah)"
                "Official Vacation" -> "Congé officiel"
                "Official Vacation & Festival" -> "Congé et fête officielle"
                "Islamic Festival" -> "Fête islamique"
                "Islamic Observance" -> "Observation islamique"
                "Ramadan Festival" -> "Fête du Ramadan"
                "Religious Festival" -> "Fête religieuse"
                "National Observance" -> "Commémoration nationale"
                "Official Holiday" -> "Jour férié officiel"
                "National Holiday" -> "Fête nationale"
                "Public Holiday" -> "Jour férié"
                "Bank Holiday" -> "Jour férié bancaire"
                "Federal Holiday" -> "Jour férié fédéral"
                else -> name
            }
            "ru" -> when (name) {
                "New Year's Day" -> "Новый год"
                "Good Friday" -> "Страстная пятница"
                "Easter Monday" -> "Пасхальный понедельник"
                "Christmas Day" -> "Рождество"
                "Independence Day" -> "День независимости"
                "Labor Day", "Labour Day" -> "День труда"
                "Islamic New Year (1 Muharram)" -> "Исламский Новый год (1 Мухаррам)"
                "Day of Ashura (10 Muharram)" -> "День Ашура (10 Мухаррам)"
                "Mawlid al-Nabi" -> "Мавлид ан-Наби"
                "Al-Isra' wal-Mi'raj" -> "Ночь Исра и Мирадж"
                "Mid-Sha'ban (Laylat al-Bara'ah)" -> "Ночь Бараат (15 Шаабан)"
                "Start of Ramadan" -> "Начало Рамадана"
                "Laylat al-Qadr (27 Ramadan)" -> "Ночь аль-Кадр (27 Рамадан)"
                "Day of Arafah (9 Dhu al-Hijjah)" -> "День Арафа (9 Зуль-хиджа)"
                "Official Vacation" -> "Официальный отпуск"
                "Official Vacation & Festival" -> "Официальный праздник"
                "Islamic Festival" -> "Исламский праздник"
                "Islamic Observance" -> "Исламская дата / Хиджра"
                "Ramadan Festival" -> "Праздник Рамадана"
                "Religious Festival" -> "Религиозный праздник"
                "National Observance" -> "Памятная дата"
                "Official Holiday" -> "Официальный выходной"
                "National Holiday" -> "Национальный праздник"
                "Public Holiday" -> "Государственный праздник"
                "Bank Holiday" -> "Банковский выходной"
                "Federal Holiday" -> "Федеральный праздник"
                else -> name
            }
            else -> name
        }
    }

    fun trHolidaySubtitle(name: String, localName: String, ar: Boolean): String {
        val lang = if (ar && activeLang == "en") "ar" else activeLang
        if (lang == "en") return localName
        if (lang == "ar") {
            val hasArabic = localName.any { it in '\u0600'..'\u06FF' }
            return if (hasArabic) "" else name
        }
        return if (localName.isNotEmpty() && localName != name) localName else ""
    }

    fun compactAmPm(isPm: Boolean, ar: Boolean): String = when (if (ar) "ar" else activeLang) {
        "ar" -> if (isPm) "م" else "ص"
        "ur" -> if (isPm) "ش" else "ص"
        "id" -> if (isPm) "PM" else "AM"
        "ms" -> if (isPm) "PTG" else "PG"
        "tr" -> if (isPm) "ÖS" else "ÖÖ"
        "fr" -> if (isPm) "PM" else "AM"
        "ru" -> if (isPm) "пп" else "дп"
        else -> if (isPm) "PM" else "AM"
    }

    fun format24To12(t24: String, ar: Boolean): String {
        val p = t24.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return t24
        val m = p.getOrNull(1)?.toIntOrNull() ?: return t24
        val period = compactAmPm(h >= 12, ar)
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "⁦" + String.format(Locale.US, "%d:%02d %s", h12, m, period) + "⁩"
    }

    private val LANG_MAP: Map<String, Map<String, String>> = mapOf(
        "id" to mapOf(
            "Prayer Times" to "Waktu Sholat",
            "Get ready to pray" to "Bersiap untuk sholat",
            "Schedule" to "Jadwal",
            "Quran" to "Al-Qur'an",
            "Qibla" to "Kiblat",
            "Noble Quran" to "Al-Qur'an Mulia",
            "Options" to "Opsi",
            "Language" to "Bahasa",
            "Switch between 8 app languages" to "Ganti di antara 8 bahasa",
            "Got it" to "Mengerti",
            "Alarm & Tone" to "Alarm & Nada",
            "Timing, stop code, chimes" to "Waktu, kode henti, nada",
            "Holidays" to "Hari Libur",
            "Holiday and Festival" to "Hari Libur & Festival",
            "Next 3 months holidays, vacations & AI updates" to "Hari libur, festival & kalender Hijriah",
            "Holiday and Festival (Next 3 Months)" to "Hari Libur & Festival (3 Bulan Ke Depan)",
            "Check Updates Now" to "Periksa Pembaruan",
            "No upcoming holidays or festivals in the next 3 months." to "Tidak ada hari libur atau festival dalam 3 bulan ke depan.",
            "National Vacation Shifted" to "Libur Nasional Digeser",
            "Highlight" to "Sorot",
            "Remove highlight" to "Hapus sorotan",
            "Public dates & Hijri calendar" to "Tanggal resmi & kalender Hijriah",
            "Sync Clock" to "Sinkron Jam",
            "Update exact internet time" to "Perbarui waktu akurat internet",
            "City or place" to "Kota atau tempat",
            "Get Times" to "Ambil Jadwal",
            "Loading..." to "Memuat...",
            "Internet Clock" to "Jam Internet",
            "Next alarm" to "Alarm berikutnya",
            "Today" to "Hari Ini",
            "7-Day" to "7 Hari",
            "7-Day Cache" to "Cache 7 Hari",
            "Offline schedule synced on Wi-Fi." to "Jadwal offline disinkronkan lewat Wi-Fi.",
            "Refresh Cache" to "Perbarui Cache",
            "Date" to "Tanggal",
            "Armed" to "Aktif",
            "Sunrise Backup" to "Cadangan Syuruq",
            "Arms automatically if you miss stopping the Fajr alarm." to "Aktif otomatis jika Anda terlewat menghentikan alarm Subuh.",
            "Next" to "Berikutnya",
            "Alarm " to "Alarm ",
            "Auto if Fajr missed" to "Otomatis jika Subuh terlewat",
            "Alarm off" to "Alarm mati",
            "All alarms off" to "Semua alarm mati",
            "Enable prayer below ↓" to "Aktifkan sholat di bawah ↓",
            "Backup Sunrise" to "Cadangan Syuruq",
            "Adhan" to "Azan",
            "Adhan " to "Azan ",
            "Sunrise " to "Syuruq ",
            "Offline local clock" to "Jam lokal offline",
            "Local offline clock (weekly sync) · Device clock" to "Jam lokal offline (sinkron mingguan)",
            "Device clock matches internet" to "Jam perangkat sesuai internet",
            "Clock Synced ✓" to "Jam Tersinkron ✓",
            "City Not Found" to "Kota Tidak Ditemukan",
            "Could not find " to "Tidak ditemukan ",
            "Back" to "Kembali",
            "Alarm Rules" to "Aturan Alarm",
            "Pre-Prayer Lead" to "Peringatan Sebelum",
            "15 min before prayer default" to "Default 15 mnt sebelum sholat",
            "min" to "mnt",
            "Ring Limit" to "Durasi Dering",
            "Auto-stop duration" to "Berhenti otomatis setelah",
            "Test Alarm" to "Uji Alarm",
            "Stop Code" to "Kode Henti",
            "Digits show a one-hand keypad to silence the alarm early." to "Angka menampilkan keypad satu tangan untuk menghentikan alarm.",
            "Save Code" to "Simpan Kode",
            "Keypad unlock" to "Buka kunci keypad",
            "Keyboard unlock" to "Buka kunci keyboard",
            "Unsaved" to "Belum disimpan",
            "Stop code saved: " to "Kode henti tersimpan: ",
            "Choose File" to "Pilih File",
            "Pre-Prayer Tone" to "Nada Sebelum Sholat",
            "Alert chime or audio" to "Nada peringatan atau file audio",
            "Saved offline" to "Tersimpan offline",
            "12s fade-in" to "Meningkat halus 12d",
            "Volume" to "Volume",
            "Wi-Fi sync only" to "Sinkron Wi-Fi saja",
            "Wi-Fi Policy" to "Kebijakan Wi-Fi",
            "Background clock and 7-day sync wait for Wi-Fi to save cellular data." to "Sinkron menunggu Wi-Fi untuk menghemat kuota.",
            "Default Adhan" to "Azan Bawaan",
            "Plays at prayer time" to "Diputar saat waktu sholat",
            "Plays in full" to "Diputar penuh",
            "Per-Prayer Tone" to "Nada Per Sholat",
            "Adhan Tone" to "Nada Azan",
            "Notifications" to "Notifikasi",
            "Reminder scheduled" to "Pengingat dijadwalkan",
            "Enable notifications for calendar reminders" to "Aktifkan notifikasi untuk pengingat kalender",
            "No upcoming prayer slots before this date" to "Tidak ada waktu sholat tersisa sebelum tanggal ini",
            "Per-Prayer Adhan" to "Azan Per Sholat",
            "Set a custom Adhan or chime for each daily prayer." to "Atur Azan khusus untuk setiap sholat harian.",
            "Override per prayer" to "Atur khusus per sholat",
            "Default" to "Bawaan",
            "File: " to "File: ",
            "Stop Adhan" to "Hentikan Azan",
            "Wake up before sunrise" to "Bangun sebelum terbit matahari",
            "AUTO-STOPS IN" to "BERHENTI OTOMATIS DALAM",
            "Enter stop code" to "Masukkan kode henti",
            "Incorrect code — try again" to "Kode salah — coba lagi",
            "Clear" to "Hapus",
            "Stop Alarm" to "Hentikan Alarm",
            "Test" to "Uji",
            "Qibla Compass" to "Kompas Kiblat",
            "Offline Qibla GPS" to "GPS Kiblat Offline",
            "GPS locks your Qibla angle once and turns off immediately with zero mobile data." to "GPS mengunci arah Kiblat sekali lalu mati tanpa kuota data.",
            "Locating..." to "Mencari lokasi...",
            "Update GPS" to "Perbarui GPS",
            "City changed" to "Kota berubah",
            "GPS lock needed" to "Perlu kunci GPS",
            "Tap once for offline Qibla" to "Ketuk sekali untuk Kiblat offline",
            "Use GPS" to "Gunakan GPS",
            "Lock GPS first" to "Kunci GPS dulu",
            "Facing Qibla" to "Menghadap Kiblat",
            "Qibla Angle" to "Sudut Kiblat",
            "Facing" to "Arah Anda",
            "Distance" to "Jarak",
            "km" to "km",
            "No compass sensor" to "Tidak ada sensor kompas",
            "Move phone in figure-8" to "Gerakkan HP pola angka 8",
            "Turn On GPS" to "Aktifkan GPS",
            "Open GPS" to "Buka GPS",
            "Cancel" to "Batal",
            "GPS off. Turn GPS on to set Qibla." to "GPS mati. Nyalakan GPS untuk Kiblat.",
            "Location unavailable" to "Lokasi tidak tersedia",
            "GPS unavailable" to "GPS tidak tersedia",
            "GPS timeout. Try outdoors." to "Waktu GPS habis. Coba di luar ruangan.",
            "Allow location to lock Qibla" to "Izinkan lokasi untuk Kiblat",
            "City Changed" to "Kota Berubah",
            "Later" to "Nanti",
            "Audio File" to "File Audio",
            "System Alarm" to "Nada Sistem",
            "Select Audio" to "Pilih Audio",
            "Saved offline ✓ · " to "Tersimpan offline ✓ · ",
            "Custom Ringtone" to "Nada Khusus",
            "Wi-Fi Off" to "Wi-Fi Mati",
            "Use mobile data for one sync?" to "Gunakan data seluler untuk sekali sinkron?",
            "Use Data" to "Gunakan Data",
            "All" to "Semua",
            "Vacations" to "Libur",
            "Festivals" to "Hari Raya",
            "Vacation" to "Libur",
            "Festival" to "Hari Raya",
            "Note" to "Catatan",
            "Pinned" to "Disematkan",
            "Pin" to "Sematkan",
            "Remove" to "Hapus",
            "Month" to "Bulan",
            "Year" to "Tahun",
            "% Reset" to "% Reset",
            "Pinch to zoom" to "Cubit untuk zoom",
            "+ Reminder" to "+ Pengingat",
            "Day-before Fajr & Maghrib" to "Sehari sebelumnya saat Subuh & Maghrib",
            "No holidays · Tap + Reminder to pin" to "Tidak ada hari libur · Ketuk + Pengingat",
            "Public dates & Hijri days" to "Tanggal resmi & hari Hijriah",
            "No holidays this month" to "Tidak ada hari libur bulan ini",
            "Show All" to "Tampilkan Semua",
            "Written reminder..." to "Tulis pengingat...",
            "Sends notification day before at Fajr & Maghrib" to "Mengirim notifikasi sehari sebelumnya saat Subuh & Maghrib",
            "Pin Reminder · " to "Sematkan Pengingat · ",
            "Tap page for controls · Swipe to turn" to "Ketuk halaman untuk kontrol · Geser untuk membalik",
            "Close" to "Tutup",
            "Index" to "Indeks",
            "Stop Sign" to "Tanda Henti",
            "Stop Sign Set" to "Tanda Disimpan",
            "Cream" to "Krem",
            "Sepia" to "Sepia",
            "Night" to "Malam",
            "Portrait" to "Potret",
            "Rotate" to "Putar",
            "Prev" to "Sblm",
            "Enter page (1 - 604)" to "Masukkan halaman (1 - 604)",
            "Jump to Mushaf Page" to "Lompat ke Halaman Mushaf",
            "Go" to "Buka",
            "Quran Index · فهرس القرآن الكريم" to "Indeks Al-Qur'an",
            "114 Surahs · 30 Juz · Stop Reading Sign" to "114 Surah · 30 Juz · Tanda Henti",
            "Surahs (114)" to "Surah (114)",
            "Juz (30)" to "Juz (30)",
            "Stop & Marks" to "Penanda",
            "Search Surah name or #" to "Cari nama Surah atau #",
            " Ayahs · Page " to " Ayat · Hal. ",
            "No matching Surah found" to "Surah tidak ditemukan",
            "Clear search" to "Hapus pencarian",
            "STOP READING SIGN · علامة التوقف" to "TANDA HENTI BACAAN",
            "No Stop Sign saved yet (tap any verse on a page)." to "Belum ada Tanda Henti (ketuk ayat di halaman).",
            "Resume Reading" to "Lanjutkan Membaca",
            "Prayer Alarm (High Priority)" to "Alarm Sholat (Prioritas Tinggi)",
            "Wake Up Before Sunrise" to "Bangun Sebelum Syuruq",
            "Fajr pre-alarm was missed · Enter stop code before sunrise" to "Alarm Subuh terlewat · Masukkan kode sebelum Syuruq",
            "Adhan is playing" to "Azan sedang berkumandang",
            "Adhan Playing" to "Azan Berkumandang",
            "Get ready to pray · Enter stop code to dismiss" to "Bersiap sholat · Masukkan kode untuk menghentikan",
            "Holiday & Event Reminders" to "Pengingat Hari Libur & Acara",
            "Day-before Fajr and Maghrib notifications for pinned calendar events" to "Notifikasi Subuh & Maghrib sehari sebelum acara",
            "days saved" to "hari tersimpan",
            "Go p." to "Ke hal. ",
            "Go p.1" to "Ke hal. 1",
            "Language / اللغة" to "Bahasa / Language",
            "Choose Language" to "Pilih Bahasa",
            "Apply" to "Terapkan",
            "The app will restart in the selected language" to "Aplikasi akan dimuat ulang dalam bahasa yang dipilih",
            "Use 3 to 10 characters" to "Gunakan 3 hingga 10 karakter",
            "Bookmarks" to "Penanda Halaman",
            "No bookmarks saved" to "Belum ada halaman tersimpan",
            "Mark Page" to "Tandai Halaman",
            "Green" to "Hijau",
            "Yellow" to "Kuning",
            "Blue" to "Biru",
            "Pink" to "Merah Muda",
            "Purple" to "Ungu",
            "Highlight removed" to "Sorotan dihapus",
            "Stop Sign cleared" to "Tanda berhenti dihapus",
            "Enable Alarm Popup Over Apps" to "Aktifkan Tampilan Alarm di Atas Aplikasi",
            "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen." to "Izinkan Tampil di Atas Aplikasi, Alarm Tepat Waktu & Baterai agar alarm dan azan selalu berbunyi otomatis.",
            "Allow Now" to "Izinkan Sekarang",
            "Display Over Apps" to "Tampil di Atas Aplikasi",
            "Full-Screen Alarms" to "Alarm Layar Penuh",
            "Exact Alarms" to "Alarm Tepat Waktu",
            "Unrestricted Battery" to "Baterai Tanpa Batasan",
            "Synced: " to "Disinkronkan: ",
            "Not synced" to "Belum disinkronkan",
            "Verified week data" to "Data mingguan terverifikasi",
            "Offline math backup" to "Perhitungan lokal offline",
            "Updating..." to "Memperbarui...",
            "Page" to "Hal.",
            "Ayah" to "Ayat",
            "Calendar Reminder" to "Pengingat Kalender",
            "Reminder Alarm Settings" to "Pengaturan Alarm Pengingat",
            "Reminder Alarm Tone" to "Nada Alarm Pengingat",
            "Reminder Day" to "Hari Pengingat",
            "Day Before" to "Sehari Sebelumnya",
            "Same Day" to "Hari yang Sama",
            "Ring Duration" to "Durasi Dering",
            "Daily Alarm Times" to "Waktu Alarm Harian",
            "+ Add Time" to "+ Tambah Waktu",
            "Reminder alarm scheduled" to "Alarm pengingat dijadwalkan",
            "No upcoming reminder alarm slots" to "Tidak ada jadwal alarm mendatang",
            "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine." to "Menjadwalkan alarm untuk hari libur & pengingat yang disematkan menggunakan mesin alarm Pra-Sholat.",
            "Default (Pre-Prayer Tone)" to "Bawaan (Nada Sebelum Sholat)",
            "Customize Alarm" to "Sesuaikan Alarm",
            "Custom Time(s)" to "Waktu Khusus",
            "Custom Tone" to "Nada Khusus",
            "Using global times" to "Menggunakan waktu global",
            "Default (Global)" to "Bawaan (Global)",
            "Pin All" to "Sematkan Semua",
            "Unpin All" to "Lepas Semua",
            "Pinned all items" to "Semua item disematkan",
            "Unpinned all items" to "Semua item dilepas",
            "Custom" to "Khusus",
            "Tomorrow" to "Besok",
            "2m" to "2m",
            "4m" to "4m",
            "6m" to "6m",
            "Calendar" to "Kalender",
            "Fasting" to "Puasa",
            "+ Fasting" to "+ Puasa",
            "Edit" to "Ubah",
            "SAVE" to "SIMPAN",
            "Save" to "Simpan",
            "Edit Reminder" to "Ubah Pengingat",
            "Edit Fasting" to "Ubah Puasa",
            "Edit Ramadan Fast" to "Ubah Puasa Ramadan",
            "Pin Fasting" to "Sematkan Puasa",
            "Ramadan" to "Ramadan",
            "Auto · Ramadan" to "Otomatis · Ramadan",
            "Optional note (max 5 words)" to "Catatan opsional (maks. 5 kata)",
            "Add note" to "Tambah catatan",
            "Edit Time & Note" to "Ubah Waktu & Catatan",
            "Add Time & Note" to "Tambah Waktu & Catatan",
            "Note (max 5 words)" to "Catatan (maks. 5 kata)",
            "Fasting Alarm Settings" to "Pengaturan Alarm Puasa",
            "Fasting Alarm Tone" to "Nada Alarm Puasa",
            "Suhoor" to "Sahur",
            "Night Prayer" to "Sholat Malam",
            "Fasting Reminder" to "Pengingat Puasa",
            "Before Fajr" to "Sebelum Subuh",
            "On fasting day" to "Pada hari puasa",
            "Day before (skipped in Ramadan)" to "Sehari sebelum (nonaktif saat Ramadan)",
            "-1 hr" to "-1 jam",
            "-1.5 hr" to "-1,5 jam",
            "-2 hr" to "-2 jam",
            "Cannot pin past dates" to "Tidak bisa menyematkan tanggal lalu",
            "No active alarms" to "Tidak ada alarm aktif",
            "Fasting day pinned" to "Hari puasa disematkan",
            "Reminder updated" to "Pengingat diperbarui",
            "Fasting alarm scheduled" to "Alarm puasa dijadwalkan",
            "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine." to "Menjadwalkan alarm Sahur, Sholat Malam, dan Pengingat Puasa sehari sebelumnya.",
            "Ramadan days are automatically pinned and cannot be removed." to "Hari Ramadan disematkan otomatis dan tidak dapat dihapus.",
            "Day-Before Fasting Reminder is disabled and hidden during Ramadan." to "Pengingat Puasa sehari sebelumnya dinonaktifkan saat Ramadan.",
            "Tap chip to edit time or 5-word note" to "Ketuk chip untuk ubah waktu atau catatan 5 kata",
            "Time" to "Waktu",
            "No events or fasting pinned" to "Belum ada acara atau puasa"
        ),
        "ms" to mapOf(
            "Prayer Times" to "Waktu Solat",
            "Get ready to pray" to "Bersedia untuk solat",
            "Schedule" to "Jadual",
            "Quran" to "Al-Quran",
            "Qibla" to "Kiblat",
            "Noble Quran" to "Al-Quran Al-Karim",
            "Options" to "Pilihan",
            "Language" to "Bahasa",
            "Switch between 8 app languages" to "Tukar antara 8 bahasa aplikasi",
            "Got it" to "Faham",
            "Alarm & Tone" to "Penggera & Nada",
            "Timing, stop code, chimes" to "Masa, kod henti, nada",
            "Holidays" to "Cuti Umum",
            "Holiday and Festival" to "Cuti Umum & Festival",
            "Next 3 months holidays, vacations & AI updates" to "Cuti, festival & kalendar Hijrah",
            "Holiday and Festival (Next 3 Months)" to "Cuti Umum & Festival (3 Bulan Hadapan)",
            "Check Updates Now" to "Semak Kemas Kini",
            "No upcoming holidays or festivals in the next 3 months." to "Tiada cuti atau festival dalam 3 bulan akan datang.",
            "National Vacation Shifted" to "Cuti Kebangsaan Dialihkan",
            "Highlight" to "Sorot",
            "Remove highlight" to "Padamkan sorotan",
            "Public dates & Hijri calendar" to "Tarikh rasmi & kalendar Hijrah",
            "Sync Clock" to "Selaras Jam",
            "Update exact internet time" to "Kemas kini masa internet tepat",
            "City or place" to "Bandar atau tempat",
            "Get Times" to "Dapatkan Waktu",
            "Loading..." to "Memuatkan...",
            "Internet Clock" to "Jam Internet",
            "Next alarm" to "Penggera seterusnya",
            "Today" to "Hari Ini",
            "7-Day" to "7 Hari",
            "7-Day Cache" to "Cache 7 Hari",
            "Offline schedule synced on Wi-Fi." to "Jadual luar talian disegerakkan melalui Wi-Fi.",
            "Refresh Cache" to "Segar Cache",
            "Date" to "Tarikh",
            "Armed" to "Aktif",
            "Sunrise Backup" to "Sandaran Syuruk",
            "Arms automatically if you miss stopping the Fajr alarm." to "Aktif automatik jika terlepas penggera Subuh.",
            "Next" to "Seterusnya",
            "Alarm " to "Penggera ",
            "Auto if Fajr missed" to "Auto jika Subuh terlepas",
            "Alarm off" to "Penggera dimatikan",
            "All alarms off" to "Semua penggera dimatikan",
            "Enable prayer below ↓" to "Aktifkan solat di bawah ↓",
            "Backup Sunrise" to "Sandaran Syuruk",
            "Adhan" to "Azan",
            "Adhan " to "Azan ",
            "Sunrise " to "Syuruk ",
            "Offline local clock" to "Jam tempatan luar talian",
            "Local offline clock (weekly sync) · Device clock" to "Jam luar talian (mingguan)",
            "Device clock matches internet" to "Jam peranti sepadan internet",
            "Clock Synced ✓" to "Jam Diselaras ✓",
            "City Not Found" to "Bandar Tidak Ditemui",
            "Could not find " to "Tidak ditemui ",
            "Back" to "Kembali",
            "Alarm Rules" to "Peraturan Penggera",
            "Pre-Prayer Lead" to "Peringatan Awal",
            "15 min before prayer default" to "Lalai 15 min sebelum solat",
            "min" to "min",
            "Ring Limit" to "Had Deringan",
            "Auto-stop duration" to "Berhenti automatik selepas",
            "Test Alarm" to "Uji Penggera",
            "Stop Code" to "Kod Henti",
            "Digits show a one-hand keypad to silence the alarm early." to "Digit memaparkan pad kekunci untuk henti awal.",
            "Save Code" to "Simpan Kod",
            "Keypad unlock" to "Buka kunci pad kekunci",
            "Keyboard unlock" to "Buka kunci papan kekunci",
            "Unsaved" to "Belum disimpan",
            "Stop code saved: " to "Kod henti disimpan: ",
            "Choose File" to "Pilih Fail",
            "Pre-Prayer Tone" to "Nada Sebelum Solat",
            "Alert chime or audio" to "Nada amaran atau audio",
            "Saved offline" to "Disimpan luar talian",
            "12s fade-in" to "Meningkat perlahan 12s",
            "Volume" to "Kelantangan",
            "Wi-Fi sync only" to "Segerak Wi-Fi sahaja",
            "Wi-Fi Policy" to "Dasar Wi-Fi",
            "Background clock and 7-day sync wait for Wi-Fi to save cellular data." to "Segerak menunggu Wi-Fi untuk jimat data.",
            "Default Adhan" to "Azan Lalai",
            "Plays at prayer time" to "Dimainkan pada waktu solat",
            "Plays in full" to "Dimainkan penuh",
            "Per-Prayer Tone" to "Nada Setiap Solat",
            "Adhan Tone" to "Nada Azan",
            "Notifications" to "Pemberitahuan",
            "Reminder scheduled" to "Peringatan dijadwalkan",
            "Enable notifications for calendar reminders" to "Aktifkan pemberitahuan untuk peringatan kalendar",
            "No upcoming prayer slots before this date" to "Tiada waktu solat akan datang sebelum tarikh ini",
            "Per-Prayer Adhan" to "Azan Setiap Solat",
            "Set a custom Adhan or chime for each daily prayer." to "Tetapkan Azan khas untuk setiap solat.",
            "Override per prayer" to "Tetapkan ikut solat",
            "Default" to "Lalai",
            "File: " to "Fail: ",
            "Stop Adhan" to "Hentikan Azan",
            "Wake up before sunrise" to "Bangun sebelum matahari terbit",
            "AUTO-STOPS IN" to "BERHENTI AUTOMATIK DALAM",
            "Enter stop code" to "Masukkan kod henti",
            "Incorrect code — try again" to "Kod salah — cuba lagi",
            "Clear" to "Padam",
            "Stop Alarm" to "Hentikan Penggera",
            "Test" to "Uji",
            "Qibla Compass" to "Kompas Kiblat",
            "Offline Qibla GPS" to "GPS Kiblat Luar Talian",
            "GPS locks your Qibla angle once and turns off immediately with zero mobile data." to "GPS mengunci sudut Kiblat sekali tanpa data mudah alih.",
            "Locating..." to "Mengesan...",
            "Update GPS" to "Kemas kini GPS",
            "City changed" to "Bandar bertukar",
            "GPS lock needed" to "Kunci GPS diperlukan",
            "Tap once for offline Qibla" to "Ketik sekali untuk Kiblat luar talian",
            "Use GPS" to "Guna GPS",
            "Lock GPS first" to "Kunci GPS dahulu",
            "Facing Qibla" to "Menghadap Kiblat",
            "Qibla Angle" to "Sudut Kiblat",
            "Facing" to "Arah Anda",
            "Distance" to "Jarak",
            "km" to "km",
            "No compass sensor" to "Tiada pengesan kompas",
            "Move phone in figure-8" to "Gerakkan telefon angka 8",
            "Turn On GPS" to "Hidupkan GPS",
            "Open GPS" to "Buka GPS",
            "Cancel" to "Batal",
            "GPS off. Turn GPS on to set Qibla." to "GPS mati. Hidupkan GPS untuk Kiblat.",
            "Location unavailable" to "Lokasi tidak tersedia",
            "GPS unavailable" to "GPS tidak tersedia",
            "GPS timeout. Try outdoors." to "Masa GPS tamat. Cuba di luar.",
            "Allow location to lock Qibla" to "Benarkan lokasi untuk Kiblat",
            "City Changed" to "Bandar Bertukar",
            "Later" to "Kemudian",
            "Audio File" to "Fail Audio",
            "System Alarm" to "Penggera Sistem",
            "Select Audio" to "Pilih Audio",
            "Saved offline ✓ · " to "Disimpan luar talian ✓ · ",
            "Custom Ringtone" to "Nada Dering Khas",
            "Wi-Fi Off" to "Wi-Fi Mati",
            "Use mobile data for one sync?" to "Guna data mudah alih untuk satu segerak?",
            "Use Data" to "Guna Data",
            "All" to "Semua",
            "Vacations" to "Cuti",
            "Festivals" to "Perayaan",
            "Vacation" to "Cuti",
            "Festival" to "Perayaan",
            "Note" to "Nota",
            "Pinned" to "Disemat",
            "Pin" to "Semat",
            "Remove" to "Buang",
            "Month" to "Bulan",
            "Year" to "Tahun",
            "% Reset" to "% Set Semula",
            "Pinch to zoom" to "Cubit untuk zum",
            "+ Reminder" to "+ Peringatan",
            "Day-before Fajr & Maghrib" to "Sehari sebelum pada Subuh & Maghrib",
            "No holidays · Tap + Reminder to pin" to "Tiada cuti · Ketik + Peringatan",
            "Public dates & Hijri days" to "Tarikh rasmi & hari Hijrah",
            "No holidays this month" to "Tiada cuti bulan ini",
            "Show All" to "Papar Semua",
            "Written reminder..." to "Tulis peringatan...",
            "Sends notification day before at Fajr & Maghrib" to "Hantar notifikasi sehari sebelum Subuh & Maghrib",
            "Pin Reminder · " to "Semat Peringatan · ",
            "Tap page for controls · Swipe to turn" to "Ketik halaman untuk kawalan · Leret untuk tukar",
            "Close" to "Tutup",
            "Index" to "Indeks",
            "Stop Sign" to "Tanda Henti",
            "Stop Sign Set" to "Tanda Disimpan",
            "Cream" to "Krim",
            "Sepia" to "Sepia",
            "Night" to "Malam",
            "Portrait" to "Potret",
            "Rotate" to "Putar",
            "Prev" to "Sblm",
            "Enter page (1 - 604)" to "Masukkan halaman (1 - 604)",
            "Jump to Mushaf Page" to "Pergi ke Halaman Mushaf",
            "Go" to "Pergi",
            "Quran Index · فهرس القرآن الكريم" to "Indeks Al-Quran",
            "114 Surahs · 30 Juz · Stop Reading Sign" to "114 Surah · 30 Juzuk · Tanda Berhenti",
            "Surahs (114)" to "Surah (114)",
            "Juz (30)" to "Juzuk (30)",
            "Stop & Marks" to "Penanda",
            "Search Surah name or #" to "Cari nama Surah atau #",
            " Ayahs · Page " to " Ayat · Hal. ",
            "No matching Surah found" to "Tiada Surah sepadan",
            "Clear search" to "Padam carian",
            "STOP READING SIGN · علامة التوقف" to "TANDA BERHENTI BACAAN",
            "No Stop Sign saved yet (tap any verse on a page)." to "Tiada tanda henti lagi (ketik ayat di halaman).",
            "Resume Reading" to "Sambung Bacaan",
            "Prayer Alarm (High Priority)" to "Penggera Solat (Keutamaan Tinggi)",
            "Wake Up Before Sunrise" to "Bangun Sebelum Syuruk",
            "Fajr pre-alarm was missed · Enter stop code before sunrise" to "Penggera Subuh terlepas · Masukkan kod sebelum Syuruk",
            "Adhan is playing" to "Azan sedang berkumandang",
            "Adhan Playing" to "Azan Berkumandang",
            "Get ready to pray · Enter stop code to dismiss" to "Bersedia untuk solat · Masukkan kod untuk berhenti",
            "Holiday & Event Reminders" to "Peringatan Cuti & Acara",
            "Day-before Fajr and Maghrib notifications for pinned calendar events" to "Notifikasi Subuh & Maghrib sehari sebelum acara",
            "days saved" to "hari disimpan",
            "Go p." to "Ke hal. ",
            "Go p.1" to "Ke hal. 1",
            "Language / اللغة" to "Bahasa / Language",
            "Choose Language" to "Pilih Bahasa",
            "Apply" to "Gunakan",
            "The app will restart in the selected language" to "Aplikasi akan dimuat semula dalam bahasa yang dipilih",
            "Use 3 to 10 characters" to "Gunakan 3 hingga 10 aksara",
            "Bookmarks" to "Penanda Buku",
            "No bookmarks saved" to "Tiada penanda disimpan",
            "Mark Page" to "Tanda Halaman",
            "Green" to "Hijau",
            "Yellow" to "Kuning",
            "Blue" to "Biru",
            "Pink" to "Merah Jambu",
            "Purple" to "Ungu",
            "Highlight removed" to "Sorotan dipadam",
            "Stop Sign cleared" to "Tanda berhenti dipadam",
            "Enable Alarm Popup Over Apps" to "Aktifkan Paparan Penggera Atas Aplikasi",
            "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen." to "Benarkan Papar Atas Aplikasi, Penggera Tepat & Bateri supaya azan dan penggera berbunyi automatik.",
            "Allow Now" to "Benarkan Sekarang",
            "Display Over Apps" to "Papar Atas Aplikasi",
            "Full-Screen Alarms" to "Penggera Skrin Penuh",
            "Exact Alarms" to "Penggera Tepat",
            "Unrestricted Battery" to "Bateri Tanpa Sekatan",
            "Synced: " to "Diselaraskan: ",
            "Not synced" to "Belum diselaraskan",
            "Verified week data" to "Data mingguan disahkan",
            "Offline math backup" to "Sandaran kiraan luar talian",
            "Updating..." to "Mengemas kini...",
            "Page" to "Hal.",
            "Ayah" to "Ayat",
            "Calendar Reminder" to "Peringatan Kalendar",
            "Reminder Alarm Settings" to "Tetapan Penggera Peringatan",
            "Reminder Alarm Tone" to "Nada Penggera Peringatan",
            "Reminder Day" to "Hari Peringatan",
            "Day Before" to "Sehari Sebelum",
            "Same Day" to "Hari Sama",
            "Ring Duration" to "Tempoh Deringan",
            "Daily Alarm Times" to "Masa Penggera Harian",
            "+ Add Time" to "+ Tambah Masa",
            "Reminder alarm scheduled" to "Penggera peringatan dijadualkan",
            "No upcoming reminder alarm slots" to "Tiada slot penggera akan datang",
            "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine." to "Menjadualkan penggera untuk cuti & peringatan yang disemat menggunakan enjin penggera Pra-Solat.",
            "Default (Pre-Prayer Tone)" to "Lalai (Nada Sebelum Solat)",
            "Customize Alarm" to "Sesuaikan Penggera",
            "Custom Time(s)" to "Masa Khas",
            "Custom Tone" to "Nada Khas",
            "Using global times" to "Mengguna masa global",
            "Default (Global)" to "Lalai (Global)",
            "Pin All" to "Semat Semua",
            "Unpin All" to "Nyahsemat Semua",
            "Pinned all items" to "Semua item disemat",
            "Unpinned all items" to "Semua item dinyahsemat",
            "Custom" to "Khas",
            "Tomorrow" to "Esok",
            "2m" to "2m",
            "4m" to "4m",
            "6m" to "6m",
            "Calendar" to "Kalendar",
            "Fasting" to "Puasa",
            "+ Fasting" to "+ Puasa",
            "Edit" to "Sunting",
            "SAVE" to "SIMPAN",
            "Save" to "Simpan",
            "Edit Reminder" to "Sunting Peringatan",
            "Edit Fasting" to "Sunting Puasa",
            "Edit Ramadan Fast" to "Sunting Puasa Ramadan",
            "Pin Fasting" to "Semat Puasa",
            "Ramadan" to "Ramadan",
            "Auto · Ramadan" to "Auto · Ramadan",
            "Optional note (max 5 words)" to "Nota pilihan (maks 5 patah kata)",
            "Add note" to "Tambah nota",
            "Edit Time & Note" to "Sunting Masa & Nota",
            "Add Time & Note" to "Tambah Masa & Nota",
            "Note (max 5 words)" to "Nota (maks 5 patah kata)",
            "Fasting Alarm Settings" to "Tetapan Penggera Puasa",
            "Fasting Alarm Tone" to "Nada Penggera Puasa",
            "Suhoor" to "Sahur",
            "Night Prayer" to "Solat Malam",
            "Fasting Reminder" to "Peringatan Puasa",
            "Before Fajr" to "Sebelum Subuh",
            "On fasting day" to "Pada hari puasa",
            "Day before (skipped in Ramadan)" to "Sehari sebelum (langkau di Ramadan)",
            "-1 hr" to "-1 jam",
            "-1.5 hr" to "-1.5 jam",
            "-2 hr" to "-2 jam",
            "Cannot pin past dates" to "Tidak boleh semat tarikh lepas",
            "No active alarms" to "Tiada penggera aktif",
            "Fasting day pinned" to "Hari puasa disemat",
            "Reminder updated" to "Peringatan dikemas kini",
            "Fasting alarm scheduled" to "Penggera puasa dijadualkan",
            "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine." to "Menjadualkan penggera Sahur, Solat Malam, dan Peringatan Puasa sehari sebelum.",
            "Ramadan days are automatically pinned and cannot be removed." to "Hari Ramadan disemat secara automatik dan tidak boleh dipadam.",
            "Day-Before Fasting Reminder is disabled and hidden during Ramadan." to "Peringatan Puasa sehari sebelum dinyahaktif dan disembunyikan semasa Ramadan.",
            "Tap chip to edit time or 5-word note" to "Ketik cip untuk sunting masa atau nota",
            "Time" to "Masa",
            "No events or fasting pinned" to "Tiada acara atau puasa disemat"
        ),
        "tr" to mapOf(
            "Prayer Times" to "Namaz Vakitleri",
            "Get ready to pray" to "Namaza hazırlan",
            "Schedule" to "Vakitler",
            "Quran" to "Kur'an",
            "Qibla" to "Kıble",
            "Noble Quran" to "Kur'an-ı Kerim",
            "Options" to "Seçenekler",
            "Language" to "Dil",
            "Switch between 8 app languages" to "8 uygulama dili arasında geçiş yapın",
            "Got it" to "Anladım",
            "Alarm & Tone" to "Alarm ve Ses",
            "Timing, stop code, chimes" to "Süre, durdurma kodu, zil",
            "Holidays" to "Tatiller",
            "Holiday and Festival" to "Tatiller ve Festivaller",
            "Next 3 months holidays, vacations & AI updates" to "Resmi tatiller, festivaller ve Hicri takvim",
            "Holiday and Festival (Next 3 Months)" to "Tatil ve Festival (Gelecek 3 Ay)",
            "Check Updates Now" to "Şimdi Güncelle",
            "No upcoming holidays or festivals in the next 3 months." to "Önümüzdeki 3 ayda tatil veya festival yok.",
            "National Vacation Shifted" to "Resmî Tatil Kaydırıldı",
            "Highlight" to "Vurgu",
            "Remove highlight" to "Vurguyu kaldır",
            "Public dates & Hijri calendar" to "Resmî günler ve Hicri takvim",
            "Sync Clock" to "Saati Eşitle",
            "Update exact internet time" to "İnternet saatini güncelle",
            "City or place" to "Şehir veya konum",
            "Get Times" to "Vakitleri Al",
            "Loading..." to "Yükleniyor...",
            "Internet Clock" to "İnternet Saati",
            "Next alarm" to "Sonraki alarm",
            "Today" to "Bugün",
            "7-Day" to "7 Gün",
            "7-Day Cache" to "7 Günlük Önbellek",
            "Offline schedule synced on Wi-Fi." to "Çevrimdışı takvim Wi-Fi ile eşitlenir.",
            "Refresh Cache" to "Önbelleği Yenile",
            "Date" to "Tarih",
            "Armed" to "Kurulu",
            "Sunrise Backup" to "Güneş Yedek",
            "Arms automatically if you miss stopping the Fajr alarm." to "Sabah alarmını kaçırırsanız otomatik devreye girer.",
            "Next" to "Sonraki",
            "Alarm " to "Alarm ",
            "Auto if Fajr missed" to "Sabah kaçırılırsa otomatik",
            "Alarm off" to "Alarm kapalı",
            "All alarms off" to "Tüm alarmlar kapalı",
            "Enable prayer below ↓" to "Aşağıdan bir vakti açın ↓",
            "Backup Sunrise" to "Yedek Güneş",
            "Adhan" to "Ezan",
            "Adhan " to "Ezan ",
            "Sunrise " to "Güneş ",
            "Offline local clock" to "Çevrimdışı yerel saat",
            "Local offline clock (weekly sync) · Device clock" to "Yerel saat (haftalık eşitleme)",
            "Device clock matches internet" to "Cihaz saati internetle uyumlu",
            "Clock Synced ✓" to "Saat Eşitlendi ✓",
            "City Not Found" to "Şehir Bulunamadı",
            "Could not find " to "Bulunamadı: ",
            "Back" to "Geri",
            "Alarm Rules" to "Alarm Kuralları",
            "Pre-Prayer Lead" to "Namaz Öncesi Uyarı",
            "15 min before prayer default" to "Varsayılan vakitten 15 dk önce",
            "min" to "dk",
            "Ring Limit" to "Çalma Süresi",
            "Auto-stop duration" to "Otomatik durma süresi",
            "Test Alarm" to "Alarmı Test Et",
            "Stop Code" to "Durdurma Kodu",
            "Digits show a one-hand keypad to silence the alarm early." to "Rakamlar alarmı erken susturmak için tuş takımı açar.",
            "Save Code" to "Kodu Kaydet",
            "Keypad unlock" to "Tuş takımı kilidi",
            "Keyboard unlock" to "Klavye kilidi",
            "Unsaved" to "Kaydedilmedi",
            "Stop code saved: " to "Durdurma kodu kaydedildi: ",
            "Choose File" to "Dosya Seç",
            "Pre-Prayer Tone" to "Ön Uyarı Sesi",
            "Alert chime or audio" to "Uyarı zili veya ses dosyası",
            "Saved offline" to "Çevrimdışı kaydedildi",
            "12s fade-in" to "12sn yavaş artış",
            "Volume" to "Ses Düzeyi",
            "Wi-Fi sync only" to "Yalnızca Wi-Fi ile eşitle",
            "Wi-Fi Policy" to "Wi-Fi Politikası",
            "Background clock and 7-day sync wait for Wi-Fi to save cellular data." to "Veri tasarrufu için eşitleme Wi-Fi bekler.",
            "Default Adhan" to "Varsayılan Ezan",
            "Plays at prayer time" to "Namaz vaktinde çalar",
            "Plays in full" to "Tam çalar",
            "Per-Prayer Tone" to "Vakte Özel Ses",
            "Adhan Tone" to "Ezan Sesi",
            "Notifications" to "Bildirimler",
            "Reminder scheduled" to "Hatırlatıcı planlandı",
            "Enable notifications for calendar reminders" to "Takvim hatırlatıcıları için bildirimleri açın",
            "No upcoming prayer slots before this date" to "Bu tarihten önce kalan namaz vakti yok",
            "Per-Prayer Adhan" to "Her Vakit İçin Ezan",
            "Set a custom Adhan or chime for each daily prayer." to "Her günlük vakit için özel ezan veya zil seçin.",
            "Override per prayer" to "Vakte göre özelleştir",
            "Default" to "Varsayılan",
            "File: " to "Dosya: ",
            "Stop Adhan" to "Ezanı Durdur",
            "Wake up before sunrise" to "Güneş doğmadan uyan",
            "AUTO-STOPS IN" to "OTOMATİK DURUR:",
            "Enter stop code" to "Durdurma kodunu girin",
            "Incorrect code — try again" to "Yanlış kod — tekrar deneyin",
            "Clear" to "Temizle",
            "Stop Alarm" to "Alarmı Durdur",
            "Test" to "Test",
            "Qibla Compass" to "Kıble Pusulası",
            "Offline Qibla GPS" to "Çevrimdışı Kıble GPS",
            "GPS locks your Qibla angle once and turns off immediately with zero mobile data." to "GPS Kıble açısını bir kez kilitler ve veri harcamadan kapanır.",
            "Locating..." to "Konum alınıyor...",
            "Update GPS" to "GPS Güncelle",
            "City changed" to "Şehir değişti",
            "GPS lock needed" to "GPS kilidi gerekli",
            "Tap once for offline Qibla" to "Çevrimdışı Kıble için dokunun",
            "Use GPS" to "GPS Kullan",
            "Lock GPS first" to "Önce GPS'i kilitleyin",
            "Facing Qibla" to "Kıbleye Yöneldiniz",
            "Qibla Angle" to "Kıble Açısı",
            "Facing" to "Yönünüz",
            "Distance" to "Mesafe",
            "km" to "km",
            "No compass sensor" to "Pusula sensörü yok",
            "Move phone in figure-8" to "Telefonu 8 çizerek kalibre edin",
            "Turn On GPS" to "GPS'i Aç",
            "Open GPS" to "GPS Ayarları",
            "Cancel" to "İptal",
            "GPS off. Turn GPS on to set Qibla." to "GPS kapalı. Kıble için GPS'i açın.",
            "Location unavailable" to "Konum kullanılamıyor",
            "GPS unavailable" to "GPS kullanılamıyor",
            "GPS timeout. Try outdoors." to "GPS zaman aşımı. Açık alanda deneyin.",
            "Allow location to lock Qibla" to "Kıble için konum izni verin",
            "City Changed" to "Şehir Değişti",
            "Later" to "Sonra",
            "Audio File" to "Ses Dosyası",
            "System Alarm" to "Sistem Zili",
            "Select Audio" to "Ses Seç",
            "Saved offline ✓ · " to "Çevrimdışı kaydedildi ✓ · ",
            "Custom Ringtone" to "Özel Zil Sesi",
            "Wi-Fi Off" to "Wi-Fi Kapalı",
            "Use mobile data for one sync?" to "Tek eşitleme için mobil veri kullanılsın mı?",
            "Use Data" to "Veri Kullan",
            "All" to "Tümü",
            "Vacations" to "Tatiller",
            "Festivals" to "Bayramlar",
            "Vacation" to "Tatil",
            "Festival" to "Bayram",
            "Note" to "Not",
            "Pinned" to "Sabitlendi",
            "Pin" to "Sabitle",
            "Remove" to "Kaldır",
            "Month" to "Ay",
            "Year" to "Yıl",
            "% Reset" to "% Sıfırla",
            "Pinch to zoom" to "Yakınlaştır",
            "+ Reminder" to "+ Hatırlatıcı",
            "Day-before Fajr & Maghrib" to "Bir gün önce Sabah ve Akşam",
            "No holidays · Tap + Reminder to pin" to "Tatil yok · + Hatırlatıcı'ya dokunun",
            "Public dates & Hijri days" to "Resmî tarihler ve Hicri günler",
            "No holidays this month" to "Bu ay tatil yok",
            "Show All" to "Tümünü Göster",
            "Written reminder..." to "Hatırlatma yazın...",
            "Sends notification day before at Fajr & Maghrib" to "Bir gün önce Sabah ve Akşamda bildirim gönderir",
            "Pin Reminder · " to "Hatırlatıcı Sabitle · ",
            "Tap page for controls · Swipe to turn" to "Kontroller için dokunun · Çevirmek için kaydırın",
            "Close" to "Kapat",
            "Index" to "Fihrist",
            "Stop Sign" to "Durma İşareti",
            "Stop Sign Set" to "İşaret Konuldu",
            "Cream" to "Krem",
            "Sepia" to "Sepya",
            "Night" to "Gece",
            "Portrait" to "Dikey",
            "Rotate" to "Döndür",
            "Prev" to "Önceki",
            "Enter page (1 - 604)" to "Sayfa girin (1 - 604)",
            "Jump to Mushaf Page" to "Mushaf Sayfasına Git",
            "Go" to "Git",
            "Quran Index · فهرس القرآن الكريم" to "Kur'an Fihristi",
            "114 Surahs · 30 Juz · Stop Reading Sign" to "114 Sure · 30 Cüz · Durma İşareti",
            "Surahs (114)" to "Sureler (114)",
            "Juz (30)" to "Cüzler (30)",
            "Stop & Marks" to "İşaretler",
            "Search Surah name or #" to "Sure adı veya no ara",
            " Ayahs · Page " to " Ayet · Sayfa ",
            "No matching Surah found" to "Eşleşen sure bulunamadı",
            "Clear search" to "Aramayı temizle",
            "STOP READING SIGN · علامة التوقف" to "OKUMA DURMA İŞARETİ",
            "No Stop Sign saved yet (tap any verse on a page)." to "Kayıtlı işaret yok (bir ayete dokunun).",
            "Resume Reading" to "Okumaya Devam Et",
            "Prayer Alarm (High Priority)" to "Namaz Alarmı (Yüksek Öncelik)",
            "Wake Up Before Sunrise" to "Güneş Doğmadan Uyan",
            "Fajr pre-alarm was missed · Enter stop code before sunrise" to "Sabah uyarısı kaçırıldı · Güneşten önce kodu girin",
            "Adhan is playing" to "Ezan okunuyor",
            "Adhan Playing" to "Ezan Okunuyor",
            "Get ready to pray · Enter stop code to dismiss" to "Namaza hazırlanın · Durdurmak için kodu girin",
            "Holiday & Event Reminders" to "Tatil ve Etkinlik Hatırlatıcıları",
            "Day-before Fajr and Maghrib notifications for pinned calendar events" to "Sabitlenen günler için bir gün önce Sabah ve Akşam bildirimi",
            "days saved" to "gün kaydedildi",
            "Go p." to "Sayfa ",
            "Go p.1" to "Sayfa 1",
            "Language / اللغة" to "Dil / Language",
            "Choose Language" to "Dil Seçin",
            "Apply" to "Uygula",
            "The app will restart in the selected language" to "Uygulama seçilen dilde yeniden başlayacak",
            "Use 3 to 10 characters" to "3 ila 10 karakter kullanın",
            "Bookmarks" to "Yer İmleri",
            "No bookmarks saved" to "Kayıtlı yer imi yok",
            "Mark Page" to "Sayfayı İşaretle",
            "Green" to "Yeşil",
            "Yellow" to "Sarı",
            "Blue" to "Mavi",
            "Pink" to "Pembe",
            "Purple" to "Mor",
            "Highlight removed" to "Vurgu kaldırıldı",
            "Stop Sign cleared" to "Durma işareti temizlendi",
            "Enable Alarm Popup Over Apps" to "Uygulamalar Üstünde Alarmı Aç",
            "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen." to "Alarm ve ezanın her uygulamanın ve kilit ekranının üzerinde otomatik çalması için izin verin.",
            "Allow Now" to "Şimdi İzin Ver",
            "Display Over Apps" to "Diğer Uygulamaların Üstünde",
            "Full-Screen Alarms" to "Tam Ekran Alarmlar",
            "Exact Alarms" to "Tam Zamanlı Alarmlar",
            "Unrestricted Battery" to "Kısıtlamasız Pil",
            "Synced: " to "Eşitlendi: ",
            "Not synced" to "Eşitlenmedi",
            "Verified week data" to "Doğrulanmış haftalık veri",
            "Offline math backup" to "Çevrimdışı hesap yedeği",
            "Updating..." to "Güncelleniyor...",
            "Page" to "Sayfa",
            "Ayah" to "Ayet",
            "Calendar Reminder" to "Takvim Hatırlatıcısı",
            "Reminder Alarm Settings" to "Hatırlatıcı Alarm Ayarları",
            "Reminder Alarm Tone" to "Hatırlatıcı Alarm Sesi",
            "Reminder Day" to "Hatırlatma Günü",
            "Day Before" to "Bir Gün Önce",
            "Same Day" to "Aynı Gün",
            "Ring Duration" to "Çalma Süresi",
            "Daily Alarm Times" to "Günlük Alarm Saatleri",
            "+ Add Time" to "+ Saat Ekle",
            "Reminder alarm scheduled" to "Hatırlatıcı alarmı planlandı",
            "No upcoming reminder alarm slots" to "Yaklaşan hatırlatıcı alarmı yok",
            "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine." to "Sabitlenen tatil ve takvim hatırlatıcıları için Namaz Öncesi alarm motoruyla alarm kurar.",
            "Default (Pre-Prayer Tone)" to "Varsayılan (Ön Uyarı Sesi)",
            "Customize Alarm" to "Alarmı Özelleştir",
            "Custom Time(s)" to "Özel Saatler",
            "Custom Tone" to "Özel Ses",
            "Using global times" to "Genel saatler kullanılıyor",
            "Default (Global)" to "Varsayılan (Genel)",
            "Pin All" to "Tümünü Sabitle",
            "Unpin All" to "Tümünü Kaldır",
            "Pinned all items" to "Tümü sabitlendi",
            "Unpinned all items" to "Tümü kaldırıldı",
            "Custom" to "Özel",
            "Tomorrow" to "Yarın",
            "2m" to "2 dk",
            "4m" to "4 dk",
            "6m" to "6 dk",
            "Calendar" to "Takvim",
            "Fasting" to "Oruç",
            "+ Fasting" to "+ Oruç",
            "Edit" to "Düzenle",
            "SAVE" to "KAYDET",
            "Save" to "Kaydet",
            "Edit Reminder" to "Hatırlatıcıyı Düzenle",
            "Edit Fasting" to "Orucu Düzenle",
            "Edit Ramadan Fast" to "Ramazan Orucunu Düzenle",
            "Pin Fasting" to "Oruç Sabitle",
            "Ramadan" to "Ramazan",
            "Auto · Ramadan" to "Otomatik · Ramazan",
            "Optional note (max 5 words)" to "İsteğe bağlı not (en fazla 5 kelime)",
            "Add note" to "Not ekle",
            "Edit Time & Note" to "Saat ve Notu Düzenle",
            "Add Time & Note" to "Saat ve Not Ekle",
            "Note (max 5 words)" to "Not (en fazla 5 kelime)",
            "Fasting Alarm Settings" to "Oruç Alarm Ayarları",
            "Fasting Alarm Tone" to "Oruç Alarm Sesi",
            "Suhoor" to "Sahur",
            "Night Prayer" to "Gece Namazı",
            "Fasting Reminder" to "Oruç Hatırlatıcı",
            "Before Fajr" to "İmsaktan önce",
            "On fasting day" to "Oruç gününde",
            "Day before (skipped in Ramadan)" to "Bir gün önce (Ramazan'da kapalı)",
            "-1 hr" to "-1 sa",
            "-1.5 hr" to "-1.5 sa",
            "-2 hr" to "-2 sa",
            "Cannot pin past dates" to "Geçmiş tarihler sabitlenemez",
            "No active alarms" to "Etkin alarm yok",
            "Fasting day pinned" to "Oruç günü sabitlendi",
            "Reminder updated" to "Hatırlatıcı güncellendi",
            "Fasting alarm scheduled" to "Oruç alarmı planlandı",
            "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine." to "Oruç alarm motoruyla Sahur, Gece Namazı ve bir gün önceki Oruç hatırlatıcısını kurar.",
            "Ramadan days are automatically pinned and cannot be removed." to "Ramazan günleri otomatik sabitlenir ve silinemez.",
            "Day-Before Fasting Reminder is disabled and hidden during Ramadan." to "Bir gün önceki Oruç Hatırlatıcısı Ramazan boyunca devre dışı ve gizlidir.",
            "Tap chip to edit time or 5-word note" to "Saat veya 5 kelimelik not için dokunun",
            "Time" to "Saat",
            "No events or fasting pinned" to "Sabitlenmiş etkinlik veya oruç yok"
        ),
        "ur" to mapOf(
            "Prayer Times" to "اوقاتِ نماز",
            "Get ready to pray" to "نماز کے لیے تیار ہوں",
            "Schedule" to "اوقات",
            "Quran" to "قرآن",
            "Qibla" to "قبلہ",
            "Noble Quran" to "قرآنِ مجید",
            "Options" to "اختیارات",
            "Language" to "زبان",
            "Switch between 8 app languages" to "8 زبانوں میں تبدیل کریں",
            "Got it" to "سمجھ گیا",
            "Alarm & Tone" to "الارم اور نغمہ",
            "Timing, stop code, chimes" to "اوقات، اسٹاپ کوڈ، گھنٹی",
            "Holidays" to "تعطیلات",
            "Holiday and Festival" to "تعطیلات اور تہوار",
            "Next 3 months holidays, vacations & AI updates" to "عام تعطیلات، تہوار اور ہجری تقویم",
            "Holiday and Festival (Next 3 Months)" to "تعطیلات اور تہوار (آئندہ 3 ماہ)",
            "Check Updates Now" to "ابھی اپڈیٹ چیک کریں",
            "No upcoming holidays or festivals in the next 3 months." to "آئندہ 3 ماہ میں کوئی تعطیل یا تہوار نہیں ہے۔",
            "National Vacation Shifted" to "قومی تعطیل تبدیل ہوئی",
            "Highlight" to "نمایاں کریں",
            "Remove highlight" to "ہائی لائٹ ختم کریں",
            "Public dates & Hijri calendar" to "سرکاری ایام اور ہجری تقویم",
            "Sync Clock" to "گھڑی ہم آہنگ کریں",
            "Update exact internet time" to "انٹرنیٹ کا درست وقت اپ ڈیٹ کریں",
            "City or place" to "شہر یا مقام",
            "Get Times" to "اوقات حاصل کریں",
            "Loading..." to "لوڈ ہو رہا ہے...",
            "Internet Clock" to "انٹرنیٹ گھڑی",
            "Next alarm" to "اگلا الارم",
            "Today" to "آج",
            "7-Day" to "7 دن",
            "7-Day Cache" to "7 دن کا محفوظ جدول",
            "Offline schedule synced on Wi-Fi." to "آف لائن جدول وائی فائی سے اپ ڈیٹ ہوتا ہے۔",
            "Refresh Cache" to "تازہ کریں",
            "Date" to "تاریخ",
            "Armed" to "فعال",
            "Sunrise Backup" to "طلوع بیک اپ",
            "Arms automatically if you miss stopping the Fajr alarm." to "فجر کا الارم بند نہ کرنے پر خودکار فعال ہوتا ہے۔",
            "Next" to "اگلا",
            "Alarm " to "الارم ",
            "Auto if Fajr missed" to "فجر رہ جانے پر خودکار",
            "Alarm off" to "الارم بند ہے",
            "All alarms off" to "تمام الارم بند ہیں",
            "Enable prayer below ↓" to "ذیل میں کوئی نماز فعال کریں ↓",
            "Backup Sunrise" to "طلوع بیک اپ",
            "Adhan" to "اذان",
            "Adhan " to "اذان ",
            "Sunrise " to "طلوعِ آفتاب ",
            "Offline local clock" to "مقامی آف لائن گھڑی",
            "Local offline clock (weekly sync) · Device clock" to "مقامی گھڑی (ہفتہ وار)",
            "Device clock matches internet" to "فون کی گھڑی درست ہے",
            "Clock Synced ✓" to "گھڑی درست ہو گئی ✓",
            "City Not Found" to "شہر نہیں ملا",
            "Could not find " to "نہیں مل سکا: ",
            "Back" to "واپس",
            "Alarm Rules" to "الارم کے اصول",
            "Pre-Prayer Lead" to "نماز سے قبل اطلاع",
            "15 min before prayer default" to "پہلے از وقت 15 منٹ پہلے",
            "min" to "منٹ",
            "Ring Limit" to "بجنے کی مدت",
            "Auto-stop duration" to "خودکار بند ہونے کا وقت",
            "Test Alarm" to "الارم ٹیسٹ کریں",
            "Stop Code" to "اسٹاپ کوڈ",
            "Digits show a one-hand keypad to silence the alarm early." to "ہندسے جلدی الارم بند کرنے کے لیے کی پیڈ دکھاتے ہیں۔",
            "Save Code" to "کوڈ محفوظ کریں",
            "Keypad unlock" to "کی پیڈ سے بند کریں",
            "Keyboard unlock" to "کی بورڈ سے بند کریں",
            "Unsaved" to "غیر محفوظ",
            "Stop code saved: " to "اسٹاپ کوڈ محفوظ: ",
            "Choose File" to "فائل منتخب کریں",
            "Pre-Prayer Tone" to "نماز سے پہلے کی دھن",
            "Alert chime or audio" to "انتباہی گھنٹی یا آڈیو",
            "Saved offline" to "آف لائن محفوظ",
            "12s fade-in" to "12 سیکنڈ بتدریج آواز",
            "Volume" to "آواز",
            "Wi-Fi sync only" to "صرف وائی فائی سے ہم آہنگ",
            "Wi-Fi Policy" to "وائی فائی پالیسی",
            "Background clock and 7-day sync wait for Wi-Fi to save cellular data." to "موبائل ڈیٹا بچانے کے لیے وائی فائی کا انتظار رہتا ہے۔",
            "Default Adhan" to "بنیادی اذان",
            "Plays at prayer time" to "نماز کے وقت بجتی ہے",
            "Plays in full" to "مکمل بجتی ہے",
            "Per-Prayer Tone" to "ہر نماز کی الگ آواز",
            "Adhan Tone" to "اذان کی آواز",
            "Notifications" to "اطلاعات",
            "Reminder scheduled" to "یاددہانی مقرر ہوگئی",
            "Enable notifications for calendar reminders" to "کیلنڈر یاددہانیوں کے لیے اطلاعات فعال کریں",
            "No upcoming prayer slots before this date" to "اس تاریخ سے پہلے کوئی نماز کا وقت باقی نہیں",
            "Per-Prayer Adhan" to "ہر نماز کی اذان",
            "Set a custom Adhan or chime for each daily prayer." to "ہر نماز کے لیے اپنی پسند کی اذان مقرر کریں۔",
            "Override per prayer" to "نماز کے لحاظ سے منتخب کریں",
            "Default" to "بنیادی",
            "File: " to "فائل: ",
            "Stop Adhan" to "اذان بند کریں",
            "Wake up before sunrise" to "طلوعِ آفتاب سے پہلے جاگیں",
            "AUTO-STOPS IN" to "خودکار بند ہو گا",
            "Enter stop code" to "اسٹاپ کوڈ درج کریں",
            "Incorrect code — try again" to "غلط کوڈ — دوبارہ کوشش کریں",
            "Clear" to "صاف",
            "Stop Alarm" to "الارم بند کریں",
            "Test" to "ٹیسٹ",
            "Qibla Compass" to "قطب نما قبلہ",
            "Offline Qibla GPS" to "آف لائن قبلہ GPS",
            "GPS locks your Qibla angle once and turns off immediately with zero mobile data." to "GPS بغیر انٹرنیٹ ایک بار قبلہ رخ مقرر کر کے بند ہو جاتا ہے۔",
            "Locating..." to "تلاش جاری...",
            "Update GPS" to "GPS اپ ڈیٹ",
            "City changed" to "شہر بدل گیا",
            "GPS lock needed" to "GPS درکار ہے",
            "Tap once for offline Qibla" to "آف لائن قبلہ کے لیے ایک بار دبائیں",
            "Use GPS" to "GPS استعمال کریں",
            "Lock GPS first" to "پہلے GPS مقرر کریں",
            "Facing Qibla" to "آپ قبلہ رخ ہیں",
            "Qibla Angle" to "قبلہ زاویہ",
            "Facing" to "آپ کا رخ",
            "Distance" to "فاصلہ",
            "km" to "کلومیٹر",
            "No compass sensor" to "کمپاس سینسر نہیں ہے",
            "Move phone in figure-8" to "فون کو 8 کی شکل میں گھمائیں",
            "Turn On GPS" to "GPS آن کریں",
            "Open GPS" to "GPS کھولیں",
            "Cancel" to "منسوخ",
            "GPS off. Turn GPS on to set Qibla." to "GPS بند ہے۔ قبلہ کے لیے GPS آن کریں۔",
            "Location unavailable" to "مقام دستیاب نہیں",
            "GPS unavailable" to "GPS دستیاب نہیں",
            "GPS timeout. Try outdoors." to "GPS وقت ختم۔ باہر کوشش کریں۔",
            "Allow location to lock Qibla" to "قبلہ کے لیے مقام کی اجازت دیں",
            "City Changed" to "شہر تبدیل ہو گیا",
            "Later" to "بعد میں",
            "Audio File" to "آڈیو فائل",
            "System Alarm" to "سسٹم الارم",
            "Select Audio" to "آڈیو منتخب کریں",
            "Saved offline ✓ · " to "محفوظ ہو گیا ✓ · ",
            "Custom Ringtone" to "مخصوص رنگ ٹون",
            "Wi-Fi Off" to "وائی فائی بند ہے",
            "Use mobile data for one sync?" to "ایک بار کے لیے موبائل ڈیٹا استعمال کریں؟",
            "Use Data" to "ڈیٹا استعمال کریں",
            "All" to "سب",
            "Vacations" to "تعطیلات",
            "Festivals" to "تہوار",
            "Vacation" to "تعطیل",
            "Festival" to "تہوار",
            "Note" to "نوٹ",
            "Pinned" to "نشان زد",
            "Pin" to "محفوظ کریں",
            "Remove" to "حذف",
            "Month" to "مہینہ",
            "Year" to "سال",
            "% Reset" to "% ری سیٹ",
            "Pinch to zoom" to "زوم کریں",
            "+ Reminder" to "+ یاددہانی",
            "Day-before Fajr & Maghrib" to "ایک دن پہلے فجر و مغرب میں اطلاع",
            "No holidays · Tap + Reminder to pin" to "کوئی تعطیل نہیں · + یاددہانی دبائیں",
            "Public dates & Hijri days" to "سرکاری تواریخ اور ہجری ایام",
            "No holidays this month" to "اس ماہ کوئی تعطیل نہیں",
            "Show All" to "سب دکھائیں",
            "Written reminder..." to "یاددہانی لکھیں...",
            "Sends notification day before at Fajr & Maghrib" to "تقریب سے ایک دن پہلے فجر و مغرب پر اطلاع بھیجتا ہے",
            "Pin Reminder · " to "یاددہانی محفوظ · ",
            "Tap page for controls · Swipe to turn" to "اختیارات کے لیے دبائیں · صفحہ پلٹنے کو سوائپ کریں",
            "Close" to "بند کریں",
            "Index" to "فہرست",
            "Stop Sign" to "علامتِ توقف",
            "Stop Sign Set" to "نشان لگ گیا",
            "Cream" to "کریم",
            "Sepia" to "کاغذی",
            "Night" to "رات",
            "Portrait" to "عمودی",
            "Rotate" to "گھمائیں",
            "Prev" to "پچھلا",
            "Enter page (1 - 604)" to "صفحہ نمبر (1 - 604)",
            "Jump to Mushaf Page" to "مصحف کے صفحے پر جائیں",
            "Go" to "جائیں",
            "Quran Index · فهرس القرآن الكريم" to "قرآنِ مجید کی فہرست",
            "114 Surahs · 30 Juz · Stop Reading Sign" to "114 سورتیں · 30 پارے · علامتِ توقف",
            "Surahs (114)" to "سورتیں (114)",
            "Juz (30)" to "پارے (30)",
            "Stop & Marks" to "نشانیاں",
            "Search Surah name or #" to "سورہ کا نام یا نمبر تلاش کریں",
            " Ayahs · Page " to " آیات · صفحہ ",
            "No matching Surah found" to "کوئی سورہ نہیں ملی",
            "Clear search" to "تلاش صاف کریں",
            "STOP READING SIGN · علامة التوقف" to "تلاوت روکنے کی علامت",
            "No Stop Sign saved yet (tap any verse on a page)." to "ابھی کوئی علامت محفوظ نہیں (کسی آیت پر دبائیں)۔",
            "Resume Reading" to "تلاوت جاری رکھیں",
            "Prayer Alarm (High Priority)" to "نماز کا الارم",
            "Wake Up Before Sunrise" to "طلوعِ آفتاب سے پہلے جاگیں",
            "Fajr pre-alarm was missed · Enter stop code before sunrise" to "فجر کا الارم چھوٹ گیا · طلوع سے پہلے کوڈ درج کریں",
            "Adhan is playing" to "اذان جاری ہے",
            "Adhan Playing" to "اذان جاری ہے",
            "Get ready to pray · Enter stop code to dismiss" to "نماز کی تیاری کریں · بند کرنے کے لیے کوڈ درج کریں",
            "Holiday & Event Reminders" to "تعطیلات اور تقریب یاددہانی",
            "Day-before Fajr and Maghrib notifications for pinned calendar events" to "ایک دن پہلے فجر و مغرب پر اطلاع",
            "days saved" to "دن محفوظ",
            "Go p." to "صفحہ ",
            "Go p.1" to "صفحہ 1",
            "Language / اللغة" to "زبان / Language",
            "Choose Language" to "زبان منتخب کریں",
            "Apply" to "لاگو کریں",
            "The app will restart in the selected language" to "ایپ منتخب کردہ زبان میں دوبارہ شروع ہوگی",
            "Use 3 to 10 characters" to "3 سے 10 حروف استعمال کریں",
            "Bookmarks" to "محفوظ صفحات",
            "No bookmarks saved" to "کوئی نشانی محفوظ نہیں",
            "Mark Page" to "صفحہ محفوظ کریں",
            "Green" to "سبز",
            "Yellow" to "پیلا",
            "Blue" to "نیلا",
            "Pink" to "گلابی",
            "Purple" to "جامنی",
            "Highlight removed" to "ہائی لائٹ ختم کر دی گئی",
            "Stop Sign cleared" to "توقف کی نشانی ہٹا دی گئی",
            "Enable Alarm Popup Over Apps" to "ایپس کے اوپر الارم اسکرین فعال کریں",
            "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen." to "ہر ایپ اور لاک اسکرین پر اذان و الارم فوراً چلنے کے لیے یہ اجازتیں فعال کریں۔",
            "Allow Now" to "ابھی اجازت دیں",
            "Display Over Apps" to "ایپس کے اوپر دکھائیں",
            "Full-Screen Alarms" to "فل اسکرین الارم",
            "Exact Alarms" to "درست وقت کے الارم",
            "Unrestricted Battery" to "بغیر پابندی بیٹری",
            "Synced: " to "آخری اپ ڈیٹ: ",
            "Not synced" to "اپ ڈیٹ نہیں ہوا",
            "Verified week data" to "تصدیق شدہ ہفتہ وار جدول",
            "Offline math backup" to "آف لائن فلکی حساب",
            "Updating..." to "اپ ڈیٹ ہو رہا ہے...",
            "Page" to "صفحہ",
            "Ayah" to "آیت",
            "Calendar Reminder" to "کیلنڈر یاددہانی",
            "Reminder Alarm Settings" to "یاددہانی الارم کی ترتیبات",
            "Reminder Alarm Tone" to "یاددہانی الارم کی آواز",
            "Reminder Day" to "یاددہانی کا دن",
            "Day Before" to "ایک دن پہلے",
            "Same Day" to "اسی دن",
            "Ring Duration" to "بجنے کی مدت",
            "Daily Alarm Times" to "روزانہ الارم کے اوقات",
            "+ Add Time" to "+ وقت شامل کریں",
            "Reminder alarm scheduled" to "یاددہانی الارم مقرر ہو گیا",
            "No upcoming reminder alarm slots" to "آئندہ کوئی الارم وقت باقی نہیں",
            "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine." to "محفوظ تعطیلات اور کیلنڈر یاددہانیوں کے لیے نماز سے پہلے کے الارم انجن سے الارم مقرر کرتا ہے۔",
            "Default (Pre-Prayer Tone)" to "بنیادی (نماز سے پہلے کی دھن)",
            "Customize Alarm" to "الارم حسبِ منشا بنائیں",
            "Custom Time(s)" to "مخصوص اوقات",
            "Custom Tone" to "مخصوص آواز",
            "Using global times" to "عام اوقات استعمال ہو رہے ہیں",
            "Default (Global)" to "بنیادی (عام)",
            "Pin All" to "سب محفوظ کریں",
            "Unpin All" to "سب ہٹائیں",
            "Pinned all items" to "سب محفوظ ہو گئے",
            "Unpinned all items" to "سب ہٹا دیے گئے",
            "Custom" to "مخصوص",
            "Tomorrow" to "کل",
            "2m" to "2 منٹ",
            "4m" to "4 منٹ",
            "6m" to "6 منٹ",
            "Calendar" to "کیلنڈر",
            "Fasting" to "روزہ",
            "+ Fasting" to "+ روزہ",
            "Edit" to "ترمیم",
            "SAVE" to "محفوظ",
            "Save" to "محفوظ",
            "Edit Reminder" to "یاددہانی میں ترمیم",
            "Edit Fasting" to "روزہ میں ترمیم",
            "Edit Ramadan Fast" to "رمضان روزہ کی ترمیم",
            "Pin Fasting" to "روزہ محفوظ کریں",
            "Ramadan" to "رمضان",
            "Auto · Ramadan" to "خودکار · رمضان",
            "Optional note (max 5 words)" to "اختیاری نوٹ (زیادہ سے زیادہ 5 الفاظ)",
            "Add note" to "نوٹ شامل کریں",
            "Edit Time & Note" to "وقت اور نوٹ میں ترمیم",
            "Add Time & Note" to "وقت اور نوٹ شامل کریں",
            "Note (max 5 words)" to "نوٹ (زیادہ سے زیادہ 5 الفاظ)",
            "Fasting Alarm Settings" to "روزہ الارم کی ترتیبات",
            "Fasting Alarm Tone" to "روزہ الارم کی آواز",
            "Suhoor" to "سحری",
            "Night Prayer" to "تہجد / نمازِ شب",
            "Fasting Reminder" to "روزہ یاددہانی",
            "Before Fajr" to "فجر سے پہلے",
            "On fasting day" to "روزے کے دن",
            "Day before (skipped in Ramadan)" to "ایک دن پہلے (رمضان میں بند)",
            "-1 hr" to "-1 گھنٹہ",
            "-1.5 hr" to "-1.5 گھنٹہ",
            "-2 hr" to "-2 گھنٹے",
            "Cannot pin past dates" to "گزری ہوئی تاریخ محفوظ نہیں ہو سکتی",
            "No active alarms" to "کوئی فعال الارم نہیں",
            "Fasting day pinned" to "روزے کا دن محفوظ ہو گیا",
            "Reminder updated" to "یاددہانی اپ ڈیٹ ہو گئی",
            "Fasting alarm scheduled" to "روزہ الارم مقرر ہو گیا",
            "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine." to "سحری، تہجد اور ایک دن پہلے روزے کی یاددہانی کے الارم مقرر کرتا ہے۔",
            "Ramadan days are automatically pinned and cannot be removed." to "رمضان کے ایام خودکار محفوظ ہیں اور حذف نہیں ہو سکتے۔",
            "Day-Before Fasting Reminder is disabled and hidden during Ramadan." to "رمضان میں ایک دن پہلے روزے کی یاددہانی خودکار بند اور مخفی رہتی ہے۔",
            "Tap chip to edit time or 5-word note" to "وقت یا 5 الفاظ کا نوٹ بدلنے کے لیے دبائیں",
            "Time" to "وقت",
            "No events or fasting pinned" to "کوئی تقریب یا روزہ محفوظ نہیں"
        ),
        "fr" to mapOf(
            "Prayer Times" to "Heures de Prière",
            "Get ready to pray" to "Préparez-vous à prier",
            "Schedule" to "Horaires",
            "Quran" to "Coran",
            "Qibla" to "Qibla",
            "Noble Quran" to "Saint Coran",
            "Options" to "Options",
            "Language" to "Langue",
            "Switch between 8 app languages" to "Basculer entre 8 langues",
            "Got it" to "Compris",
            "Alarm & Tone" to "Alarme & Son",
            "Timing, stop code, chimes" to "Délai, code d'arrêt, sons",
            "Holidays" to "Jours fériés",
            "Holiday and Festival" to "Jours fériés et fêtes",
            "Next 3 months holidays, vacations & AI updates" to "Jours fériés, fêtes & calendrier",
            "Holiday and Festival (Next 3 Months)" to "Jours fériés et fêtes (3 prochains mois)",
            "Check Updates Now" to "Vérifier maintenant",
            "No upcoming holidays or festivals in the next 3 months." to "Aucun jour férié ou fête dans les 3 prochains mois.",
            "National Vacation Shifted" to "Congé national déplacé",
            "Highlight" to "Surligner",
            "Remove highlight" to "Supprimer le surlignage",
            "Public dates & Hijri calendar" to "Jours fériés et calendrier hégirien",
            "Sync Clock" to "Synchro Horloge",
            "Update exact internet time" to "Actualiser l'heure atomique",
            "City or place" to "Ville ou lieu",
            "Get Times" to "Horaires",
            "Loading..." to "Chargement...",
            "Internet Clock" to "Horloge Internet",
            "Next alarm" to "Prochaine alarme",
            "Today" to "Aujourd'hui",
            "7-Day" to "7 Jours",
            "7-Day Cache" to "Cache 7 jours",
            "Offline schedule synced on Wi-Fi." to "Horaires hors ligne synchronisés par Wi-Fi.",
            "Refresh Cache" to "Actualiser le cache",
            "Date" to "Date",
            "Armed" to "Activée",
            "Sunrise Backup" to "Secours Chourouq",
            "Arms automatically if you miss stopping the Fajr alarm." to "S'active si l'alarme du Fajr n'est pas arrêtée.",
            "Next" to "Suiv.",
            "Alarm " to "Alarme ",
            "Auto if Fajr missed" to "Auto si Fajr manqué",
            "Alarm off" to "Alarme désactivée",
            "All alarms off" to "Alarmes désactivées",
            "Enable prayer below ↓" to "Activez une prière ci-dessous ↓",
            "Backup Sunrise" to "Secours Chourouq",
            "Adhan" to "Adhan",
            "Adhan " to "Adhan ",
            "Sunrise " to "Chourouq ",
            "Offline local clock" to "Horloge locale hors ligne",
            "Local offline clock (weekly sync) · Device clock" to "Horloge locale (synchro hebdo)",
            "Device clock matches internet" to "L'horloge correspond à Internet",
            "Clock Synced ✓" to "Horloge synchro ✓",
            "City Not Found" to "Ville introuvable",
            "Could not find " to "Introuvable : ",
            "Back" to "Retour",
            "Alarm Rules" to "Règles d'alarme",
            "Pre-Prayer Lead" to "Rappel préalable",
            "15 min before prayer default" to "15 min avant par défaut",
            "min" to "min",
            "Ring Limit" to "Durée de sonnerie",
            "Auto-stop duration" to "Arrêt automatique après",
            "Test Alarm" to "Tester l'alarme",
            "Stop Code" to "Code d'arrêt",
            "Digits show a one-hand keypad to silence the alarm early." to "Les chiffres affichent un pavé numérique pour arrêter tôt.",
            "Save Code" to "Enregistrer",
            "Keypad unlock" to "Déverrouillage pavé",
            "Keyboard unlock" to "Déverrouillage clavier",
            "Unsaved" to "Non enregistré",
            "Stop code saved: " to "Code enregistré : ",
            "Choose File" to "Choisir fichier",
            "Pre-Prayer Tone" to "Son avant prière",
            "Alert chime or audio" to "Sonnerie ou fichier audio",
            "Saved offline" to "Enregistré hors ligne",
            "12s fade-in" to "Fondu progressif 12s",
            "Volume" to "Volume",
            "Wi-Fi sync only" to "Synchro Wi-Fi uniquement",
            "Wi-Fi Policy" to "Politique Wi-Fi",
            "Background clock and 7-day sync wait for Wi-Fi to save cellular data." to "La synchro attend le Wi-Fi pour économiser les données.",
            "Default Adhan" to "Adhan par défaut",
            "Plays at prayer time" to "Joue à l'heure de prière",
            "Plays in full" to "Joue en entier",
            "Per-Prayer Tone" to "Son par prière",
            "Adhan Tone" to "Son de l'Adhan",
            "Notifications" to "Notifications",
            "Reminder scheduled" to "Rappel programmé",
            "Enable notifications for calendar reminders" to "Activez les notifications pour les rappels du calendrier",
            "No upcoming prayer slots before this date" to "Aucun créneau de prière à venir avant cette date",
            "Per-Prayer Adhan" to "Adhan par prière",
            "Set a custom Adhan or chime for each daily prayer." to "Choisissez un Adhan pour chaque prière.",
            "Override per prayer" to "Personnaliser par prière",
            "Default" to "Par défaut",
            "File: " to "Fichier : ",
            "Stop Adhan" to "Arrêter l'Adhan",
            "Wake up before sunrise" to "Réveil avant le lever",
            "AUTO-STOPS IN" to "ARRÊT AUTO DANS",
            "Enter stop code" to "Saisir le code d'arrêt",
            "Incorrect code — try again" to "Code incorrect — réessayez",
            "Clear" to "Effacer",
            "Stop Alarm" to "Arrêter l'alarme",
            "Test" to "Test",
            "Qibla Compass" to "Boussole Qibla",
            "Offline Qibla GPS" to "GPS Qibla hors ligne",
            "GPS locks your Qibla angle once and turns off immediately with zero mobile data." to "Le GPS verrouille l'angle Qibla une fois sans données mobiles.",
            "Locating..." to "Localisation...",
            "Update GPS" to "MAJ GPS",
            "City changed" to "Ville modifiée",
            "GPS lock needed" to "Verrou GPS requis",
            "Tap once for offline Qibla" to "Appuyez pour Qibla hors ligne",
            "Use GPS" to "Utiliser GPS",
            "Lock GPS first" to "Verrouillez d'abord le GPS",
            "Facing Qibla" to "Face à la Qibla",
            "Qibla Angle" to "Angle Qibla",
            "Facing" to "Direction",
            "Distance" to "Distance",
            "km" to "km",
            "No compass sensor" to "Aucun capteur boussole",
            "Move phone in figure-8" to "Déplacez en huit (8)",
            "Turn On GPS" to "Activer le GPS",
            "Open GPS" to "Ouvrir GPS",
            "Cancel" to "Annuler",
            "GPS off. Turn GPS on to set Qibla." to "GPS désactivé. Activez-le pour la Qibla.",
            "Location unavailable" to "Position indisponible",
            "GPS unavailable" to "GPS indisponible",
            "GPS timeout. Try outdoors." to "Délai GPS dépassé. Essayez dehors.",
            "Allow location to lock Qibla" to "Autorisez la position pour la Qibla",
            "City Changed" to "Ville modifiée",
            "Later" to "Plus tard",
            "Audio File" to "Fichier audio",
            "System Alarm" to "Alarme système",
            "Select Audio" to "Choisir l'audio",
            "Saved offline ✓ · " to "Enregistré ✓ · ",
            "Custom Ringtone" to "Sonnerie personnalisée",
            "Wi-Fi Off" to "Wi-Fi désactivé",
            "Use mobile data for one sync?" to "Utiliser les données pour une synchro ?",
            "Use Data" to "Autoriser",
            "All" to "Tout",
            "Vacations" to "Congés",
            "Festivals" to "Fêtes",
            "Vacation" to "Congé",
            "Festival" to "Fête",
            "Note" to "Note",
            "Pinned" to "Épinglé",
            "Pin" to "Épingler",
            "Remove" to "Retirer",
            "Month" to "Mois",
            "Year" to "Année",
            "% Reset" to "% Réinit.",
            "Pinch to zoom" to "Pincer pour zoomer",
            "+ Reminder" to "+ Rappel",
            "Day-before Fajr & Maghrib" to "La veille au Fajr & Maghrib",
            "No holidays · Tap + Reminder to pin" to "Aucun événement · + Rappel",
            "Public dates & Hijri days" to "Jours fériés et dates hégiriennes",
            "No holidays this month" to "Aucun jour férié ce mois-ci",
            "Show All" to "Tout afficher",
            "Written reminder..." to "Écrire un rappel...",
            "Sends notification day before at Fajr & Maghrib" to "Notifie la veille au Fajr et au Maghrib",
            "Pin Reminder · " to "Épingler Rappel · ",
            "Tap page for controls · Swipe to turn" to "Appuyer pour options · Glisser pour tourner",
            "Close" to "Fermer",
            "Index" to "Index",
            "Stop Sign" to "Marque d'arrêt",
            "Stop Sign Set" to "Marqué",
            "Cream" to "Crème",
            "Sepia" to "Sépia",
            "Night" to "Nuit",
            "Portrait" to "Portrait",
            "Rotate" to "Pivoter",
            "Prev" to "Préc.",
            "Enter page (1 - 604)" to "Entrer la page (1 - 604)",
            "Jump to Mushaf Page" to "Aller à la page du Moushaf",
            "Go" to "Aller",
            "Quran Index · فهرس القرآن الكريم" to "Index du Saint Coran",
            "114 Surahs · 30 Juz · Stop Reading Sign" to "114 Sourates · 30 Juz · Signet d'arrêt",
            "Surahs (114)" to "Sourates (114)",
            "Juz (30)" to "Juz (30)",
            "Stop & Marks" to "Signets",
            "Search Surah name or #" to "Rechercher une sourate ou n°",
            " Ayahs · Page " to " Versets · Page ",
            "No matching Surah found" to "Aucune sourate trouvée",
            "Clear search" to "Effacer",
            "STOP READING SIGN · علامة التوقف" to "MARQUE D'ARRÊT DE LECTURE",
            "No Stop Sign saved yet (tap any verse on a page)." to "Aucune marque (appuyez sur un verset).",
            "Resume Reading" to "Reprendre la lecture",
            "Prayer Alarm (High Priority)" to "Alarme de Prière (Haute Priorité)",
            "Wake Up Before Sunrise" to "Réveil avant le lever",
            "Fajr pre-alarm was missed · Enter stop code before sunrise" to "Pré-alarme Fajr manquée · Entrez le code avant Chourouq",
            "Adhan is playing" to "L'Adhan est en cours",
            "Adhan Playing" to "Adhan en cours",
            "Get ready to pray · Enter stop code to dismiss" to "Préparez-vous · Entrez le code pour arrêter",
            "Holiday & Event Reminders" to "Rappels de Fêtes et Événements",
            "Day-before Fajr and Maghrib notifications for pinned calendar events" to "Notifications la veille au Fajr et au Maghrib",
            "days saved" to "jours enregistrés",
            "Go p." to "Page ",
            "Go p.1" to "Page 1",
            "Language / اللغة" to "Langue / Language",
            "Choose Language" to "Choisir la langue",
            "Apply" to "Appliquer",
            "The app will restart in the selected language" to "L'application redémarrera dans la langue sélectionnée",
            "Use 3 to 10 characters" to "Utilisez 3 à 10 caractères",
            "Bookmarks" to "Marque-pages",
            "No bookmarks saved" to "Aucun marque-page enregistré",
            "Mark Page" to "Marquer la page",
            "Green" to "Vert",
            "Yellow" to "Jaune",
            "Blue" to "Bleu",
            "Pink" to "Rose",
            "Purple" to "Violet",
            "Highlight removed" to "Surlignage supprimé",
            "Stop Sign cleared" to "Signet d'arrêt effacé",
            "Enable Alarm Popup Over Apps" to "Afficher l'alarme sur les autres applis",
            "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen." to "Autorisez l'affichage par-dessus, les alarmes exactes et la batterie pour que l'Adhan sonne automatiquement.",
            "Allow Now" to "Autoriser",
            "Display Over Apps" to "Superposition sur applis",
            "Full-Screen Alarms" to "Alarmes plein écran",
            "Exact Alarms" to "Alarmes exactes",
            "Unrestricted Battery" to "Batterie illimitée",
            "Synced: " to "Synchro : ",
            "Not synced" to "Non synchronisé",
            "Verified week data" to "Données vérifiées",
            "Offline math backup" to "Calcul astronomique hors ligne",
            "Updating..." to "Mise à jour...",
            "Page" to "Page",
            "Ayah" to "Verset",
            "Calendar Reminder" to "Rappel Calendrier",
            "Reminder Alarm Settings" to "Réglages Alarme Rappel",
            "Reminder Alarm Tone" to "Sonnerie Alarme Rappel",
            "Reminder Day" to "Jour du rappel",
            "Day Before" to "La veille",
            "Same Day" to "Le jour même",
            "Ring Duration" to "Durée de sonnerie",
            "Daily Alarm Times" to "Heures d'alarme",
            "+ Add Time" to "+ Ajouter heure",
            "Reminder alarm scheduled" to "Alarme de rappel programmée",
            "No upcoming reminder alarm slots" to "Aucun créneau d'alarme à venir",
            "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine." to "Programme les alarmes de rappels et jours fériés avec le moteur d'alarme pré-prière.",
            "Default (Pre-Prayer Tone)" to "Défaut (Son avant prière)",
            "Customize Alarm" to "Personnaliser l'alarme",
            "Custom Time(s)" to "Heures personnalisées",
            "Custom Tone" to "Son personnalisé",
            "Using global times" to "Utilise les heures globales",
            "Default (Global)" to "Par défaut (Global)",
            "Pin All" to "Tout épingler",
            "Unpin All" to "Tout désépingler",
            "Pinned all items" to "Tous les éléments épinglés",
            "Unpinned all items" to "Tous les éléments retirés",
            "Custom" to "Personnalisé",
            "Tomorrow" to "Demain",
            "2m" to "2m",
            "4m" to "4m",
            "6m" to "6m",
            "Calendar" to "Calendrier",
            "Fasting" to "Jeûne",
            "+ Fasting" to "+ Jeûne",
            "Edit" to "Modifier",
            "SAVE" to "ENREGISTRER",
            "Save" to "Enregistrer",
            "Edit Reminder" to "Modifier le rappel",
            "Edit Fasting" to "Modifier le jeûne",
            "Edit Ramadan Fast" to "Modifier le jeûne de Ramadan",
            "Pin Fasting" to "Épingler un jeûne",
            "Ramadan" to "Ramadan",
            "Auto · Ramadan" to "Auto · Ramadan",
            "Optional note (max 5 words)" to "Note optionnelle (5 mots max)",
            "Add note" to "Ajouter note",
            "Edit Time & Note" to "Modifier heure et note",
            "Add Time & Note" to "Ajouter heure et note",
            "Note (max 5 words)" to "Note (5 mots max)",
            "Fasting Alarm Settings" to "Réglages Alarme Jeûne",
            "Fasting Alarm Tone" to "Sonnerie Alarme Jeûne",
            "Suhoor" to "Souhour",
            "Night Prayer" to "Prière de nuit",
            "Fasting Reminder" to "Rappel Jeûne",
            "Before Fajr" to "Avant Fajr",
            "On fasting day" to "Le jour du jeûne",
            "Day before (skipped in Ramadan)" to "La veille (désactivé au Ramadan)",
            "-1 hr" to "-1 h",
            "-1.5 hr" to "-1,5 h",
            "-2 hr" to "-2 h",
            "Cannot pin past dates" to "Impossible d'épingler une date passée",
            "No active alarms" to "Aucune alarme active",
            "Fasting day pinned" to "Jour de jeûne épinglé",
            "Reminder updated" to "Rappel mis à jour",
            "Fasting alarm scheduled" to "Alarme de jeûne programmée",
            "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine." to "Programme les alarmes Souhour, Prière de nuit et Rappel la veille avec le moteur Jeûne.",
            "Ramadan days are automatically pinned and cannot be removed." to "Les jours de Ramadan sont épinglés automatiquement et ne peuvent pas être retirés.",
            "Day-Before Fasting Reminder is disabled and hidden during Ramadan." to "Le rappel la veille est désactivé et masqué pendant le Ramadan.",
            "Tap chip to edit time or 5-word note" to "Touchez une puce pour modifier l'heure ou la note",
            "Time" to "Heure",
            "No events or fasting pinned" to "Aucun événement ni jeûne épinglé"
        ),
        "ru" to mapOf(
            "Prayer Times" to "Время молитв",
            "Get ready to pray" to "Готовьтесь к молитве",
            "Schedule" to "Расписание",
            "Quran" to "Коран",
            "Qibla" to "Кибла",
            "Noble Quran" to "Священный Коран",
            "Options" to "Настройки",
            "Language" to "Язык",
            "Switch between 8 app languages" to "Выбор из 8 языков",
            "Got it" to "Понятно",
            "Alarm & Tone" to "Будильник и звук",
            "Timing, stop code, chimes" to "Время, код сброса, мелодии",
            "Holidays" to "Праздники",
            "Holiday and Festival" to "Праздники и фестивали",
            "Next 3 months holidays, vacations & AI updates" to "Праздники, фестивали и календарь Хиджры",
            "Holiday and Festival (Next 3 Months)" to "Праздники и фестивали (3 месяца)",
            "Check Updates Now" to "Проверить сейчас",
            "No upcoming holidays or festivals in the next 3 months." to "В ближайшие 3 месяца праздников нет.",
            "National Vacation Shifted" to "Выходной перенесён",
            "Highlight" to "Выделение",
            "Remove highlight" to "Удалить выделение",
            "Public dates & Hijri calendar" to "Даты и календарь Хиджры",
            "Sync Clock" to "Синхр. часов",
            "Update exact internet time" to "Обновить точное время",
            "City or place" to "Город или место",
            "Get Times" to "Получить",
            "Loading..." to "Загрузка...",
            "Internet Clock" to "Интернет-часы",
            "Next alarm" to "След. будильник",
            "Today" to "Сегодня",
            "7-Day" to "7 дней",
            "7-Day Cache" to "Кэш на 7 дней",
            "Offline schedule synced on Wi-Fi." to "Офлайн-расписание синхронизируется по Wi-Fi.",
            "Refresh Cache" to "Обновить кэш",
            "Date" to "Дата",
            "Armed" to "Вкл.",
            "Sunrise Backup" to "Резерв Восхода",
            "Arms automatically if you miss stopping the Fajr alarm." to "Включается, если пропущен будильник Фаджра.",
            "Next" to "След.",
            "Alarm " to "Сигнал ",
            "Auto if Fajr missed" to "Авто при пропуске Фаджра",
            "Alarm off" to "Будильник выкл.",
            "All alarms off" to "Все будильники выкл.",
            "Enable prayer below ↓" to "Включите молитву ниже ↓",
            "Backup Sunrise" to "Резерв Восхода",
            "Adhan" to "Азан",
            "Adhan " to "Азан ",
            "Sunrise " to "Восход ",
            "Offline local clock" to "Локальные часы (офлайн)",
            "Local offline clock (weekly sync) · Device clock" to "Локальные часы",
            "Device clock matches internet" to "Часы совпадают с интернетом",
            "Clock Synced ✓" to "Часы синхронизированы ✓",
            "City Not Found" to "Город не найден",
            "Could not find " to "Не найдено: ",
            "Back" to "Назад",
            "Alarm Rules" to "Правила будильника",
            "Pre-Prayer Lead" to "Напоминание до",
            "15 min before prayer default" to "По умолчанию 15 мин",
            "min" to "мин",
            "Ring Limit" to "Длительность",
            "Auto-stop duration" to "Автоотключение через",
            "Test Alarm" to "Тест будильника",
            "Stop Code" to "Код остановки",
            "Digits show a one-hand keypad to silence the alarm early." to "Цифры показывают удобную клавиатуру для сброса.",
            "Save Code" to "Сохранить",
            "Keypad unlock" to "Цифровая клавиатура",
            "Keyboard unlock" to "Текстовый ввод",
            "Unsaved" to "Не сохранено",
            "Stop code saved: " to "Код сохранён: ",
            "Choose File" to "Выбрать файл",
            "Pre-Prayer Tone" to "Сигнал до молитвы",
            "Alert chime or audio" to "Мелодия или аудиофайл",
            "Saved offline" to "Сохранено офлайн",
            "12s fade-in" to "Плавный старт 12с",
            "Volume" to "Громкость",
            "Wi-Fi sync only" to "Синхронизация только по Wi-Fi",
            "Wi-Fi Policy" to "Политика Wi-Fi",
            "Background clock and 7-day sync wait for Wi-Fi to save cellular data." to "Синхронизация ждёт Wi-Fi для экономии трафика.",
            "Default Adhan" to "Азан по умолчанию",
            "Plays at prayer time" to "Звучит в начале молитвы",
            "Plays in full" to "Звучит полностью",
            "Per-Prayer Tone" to "Звук для каждой молитвы",
            "Adhan Tone" to "Звук азана",
            "Notifications" to "Уведомления",
            "Reminder scheduled" to "Напоминание запланировано",
            "Enable notifications for calendar reminders" to "Включите уведомления для напоминаний календаря",
            "No upcoming prayer slots before this date" to "Нет оставшихся молитв до этой даты",
            "Per-Prayer Adhan" to "Азан для каждой молитвы",
            "Set a custom Adhan or chime for each daily prayer." to "Выберите свой Азан для каждой молитвы.",
            "Override per prayer" to "Настроить отдельно",
            "Default" to "По умолч.",
            "File: " to "Файл: ",
            "Stop Adhan" to "Остановить Азан",
            "Wake up before sunrise" to "Подъём до восхода",
            "AUTO-STOPS IN" to "АВТООТКЛЮЧЕНИЕ ЧЕРЕЗ",
            "Enter stop code" to "Введите код остановки",
            "Incorrect code — try again" to "Неверный код — повторите",
            "Clear" to "Сброс",
            "Stop Alarm" to "Выключить",
            "Test" to "Тест",
            "Qibla Compass" to "Компас Киблы",
            "Offline Qibla GPS" to "Офлайн GPS Киблы",
            "GPS locks your Qibla angle once and turns off immediately with zero mobile data." to "GPS фиксирует угол Киблы без мобильного трафика.",
            "Locating..." to "Поиск...",
            "Update GPS" to "Обновить GPS",
            "City changed" to "Город изменён",
            "GPS lock needed" to "Нужен GPS",
            "Tap once for offline Qibla" to "Нажмите один раз для Киблы",
            "Use GPS" to "Вкл. GPS",
            "Lock GPS first" to "Сначала найдите GPS",
            "Facing Qibla" to "Вы направлены на Киблу",
            "Qibla Angle" to "Угол Киблы",
            "Facing" to "Направление",
            "Distance" to "Расстояние",
            "km" to "км",
            "No compass sensor" to "Нет датчика компаса",
            "Move phone in figure-8" to "Поводите телефоном восьмёркой",
            "Turn On GPS" to "Включите GPS",
            "Open GPS" to "Настройки GPS",
            "Cancel" to "Отмена",
            "GPS off. Turn GPS on to set Qibla." to "GPS выкл. Включите GPS для Киблы.",
            "Location unavailable" to "Геолокация недоступна",
            "GPS unavailable" to "GPS недоступен",
            "GPS timeout. Try outdoors." to "Время GPS истекло. Выйдите на улицу.",
            "Allow location to lock Qibla" to "Разрешите доступ к геолокации",
            "City Changed" to "Город изменён",
            "Later" to "Позже",
            "Audio File" to "Аудиофайл",
            "System Alarm" to "Системный сигнал",
            "Select Audio" to "Выбор звука",
            "Saved offline ✓ · " to "Сохранено ✓ · ",
            "Custom Ringtone" to "Свой сигнал",
            "Wi-Fi Off" to "Wi-Fi отключён",
            "Use mobile data for one sync?" to "Использовать мобильную сеть для синхронизации?",
            "Use Data" to "Разрешить",
            "All" to "Все",
            "Vacations" to "Выходные",
            "Festivals" to "Праздники",
            "Vacation" to "Выходной",
            "Festival" to "Праздник",
            "Note" to "Заметка",
            "Pinned" to "Закреплено",
            "Pin" to "Закрепить",
            "Remove" to "Удалить",
            "Month" to "Месяц",
            "Year" to "Год",
            "% Reset" to "% Сброс",
            "Pinch to zoom" to "Масштаб щипком",
            "+ Reminder" to "+ Напоминание",
            "Day-before Fajr & Maghrib" to "Накануне в Фаджр и Магриб",
            "No holidays · Tap + Reminder to pin" to "Нет праздников · + Напоминание",
            "Public dates & Hijri days" to "Праздники и даты Хиджры",
            "No holidays this month" to "В этом месяце нет праздников",
            "Show All" to "Показать все",
            "Written reminder..." to "Текст напоминания...",
            "Sends notification day before at Fajr & Maghrib" to "Уведомляет накануне во время Фаджра и Магриба",
            "Pin Reminder · " to "Закрепить напоминание · ",
            "Tap page for controls · Swipe to turn" to "Нажмите для меню · Свайп для перелистывания",
            "Close" to "Закрыть",
            "Index" to "Оглавление",
            "Stop Sign" to "Закладка",
            "Stop Sign Set" to "Установлена",
            "Cream" to "Крем",
            "Sepia" to "Сепия",
            "Night" to "Ночь",
            "Portrait" to "Портрет",
            "Rotate" to "Повернуть",
            "Prev" to "Пред.",
            "Enter page (1 - 604)" to "Введите страницу (1 - 604)",
            "Jump to Mushaf Page" to "Перейти к странице Мусхафа",
            "Go" to "Перейти",
            "Quran Index · فهرس القرآن الكريم" to "Оглавление Корана",
            "114 Surahs · 30 Juz · Stop Reading Sign" to "114 сур · 30 джузов · Закладка чтения",
            "Surahs (114)" to "Суры (114)",
            "Juz (30)" to "Джузы (30)",
            "Stop & Marks" to "Закладки",
            "Search Surah name or #" to "Поиск суры или номера",
            " Ayahs · Page " to " аятов · Стр. ",
            "No matching Surah found" to "Суры не найдены",
            "Clear search" to "Сбросить",
            "STOP READING SIGN · علامة التوقف" to "ЗАКЛАДКА ОСТАНОВКИ ЧТЕНИЯ",
            "No Stop Sign saved yet (tap any verse on a page)." to "Закладка ещё не поставлена (нажмите на аят).",
            "Resume Reading" to "Продолжить чтение",
            "Prayer Alarm (High Priority)" to "Будильник молитвы (Высокий приоритет)",
            "Wake Up Before Sunrise" to "Проснитесь до восхода",
            "Fajr pre-alarm was missed · Enter stop code before sunrise" to "Будильник Фаджра пропущен · Введите код до восхода",
            "Adhan is playing" to "Звучит Азан",
            "Adhan Playing" to "Звучит Азан",
            "Get ready to pray · Enter stop code to dismiss" to "Готовьтесь к молитве · Введите код для сброса",
            "Holiday & Event Reminders" to "Напоминания о праздниках",
            "Day-before Fajr and Maghrib notifications for pinned calendar events" to "Уведомления в Фаджр и Магриб накануне события",
            "days saved" to "дн. сохранено",
            "Go p." to "Стр. ",
            "Go p.1" to "Стр. 1",
            "Language / اللغة" to "Язык / Language",
            "Choose Language" to "Выбрать язык",
            "Apply" to "Применить",
            "The app will restart in the selected language" to "Приложение перезапустится на выбранном языке",
            "Use 3 to 10 characters" to "Используйте от 3 до 10 символов",
            "Bookmarks" to "Закладки",
            "No bookmarks saved" to "Нет сохранённых страниц",
            "Mark Page" to "Отметить стр.",
            "Green" to "Зеленый",
            "Yellow" to "Желтый",
            "Blue" to "Синий",
            "Pink" to "Розовый",
            "Purple" to "Фиолетовый",
            "Highlight removed" to "Выделение удалено",
            "Stop Sign cleared" to "Стоп-метка удалена",
            "Enable Alarm Popup Over Apps" to "Разрешить будильник поверх приложений",
            "Allow Display Over Apps, Exact Alarms & Battery so alarms ring and open over any app or lockscreen." to "Разрешите показ поверх окон, точные будильники и фоновую работу для мгновенного запуска Азана.",
            "Allow Now" to "Разрешить",
            "Display Over Apps" to "Поверх других окон",
            "Full-Screen Alarms" to "На весь экран",
            "Exact Alarms" to "Точные будильники",
            "Unrestricted Battery" to "Батарея без ограничений",
            "Synced: " to "Синхр.: ",
            "Not synced" to "Не синхронизировано",
            "Verified week data" to "Проверенное расписание",
            "Offline math backup" to "Офлайн расчёт",
            "Updating..." to "Обновление...",
            "Page" to "Стр.",
            "Ayah" to "Аят",
            "Calendar Reminder" to "Напоминание календаря",
            "Reminder Alarm Settings" to "Настройки будильника напоминаний",
            "Reminder Alarm Tone" to "Мелодия напоминания",
            "Reminder Day" to "День напоминания",
            "Day Before" to "Накануне",
            "Same Day" to "В тот же день",
            "Ring Duration" to "Длительность",
            "Daily Alarm Times" to "Время будильника",
            "+ Add Time" to "+ Добавить время",
            "Reminder alarm scheduled" to "Будильник напоминания запланирован",
            "No upcoming reminder alarm slots" to "Нет предстоящих срабатываний",
            "Schedules alarms for pinned holidays & calendar reminders using the Pre-Prayer alarm engine." to "Устанавливает будильники для праздников и напоминаний через движок будильника до молитвы.",
            "Default (Pre-Prayer Tone)" to "По умолч. (Сигнал до молитвы)",
            "Customize Alarm" to "Настроить будильник",
            "Custom Time(s)" to "Своё время",
            "Custom Tone" to "Своя мелодия",
            "Using global times" to "Общее расписание",
            "Default (Global)" to "По умолч. (Общий)",
            "Pin All" to "Закрепить все",
            "Unpin All" to "Открепить все",
            "Pinned all items" to "Все закреплены",
            "Unpinned all items" to "Все откреплены",
            "Custom" to "Своё",
            "Tomorrow" to "Завтра",
            "2m" to "2м",
            "4m" to "4м",
            "6m" to "6м",
            "Calendar" to "Календарь",
            "Fasting" to "Пост",
            "+ Fasting" to "+ Пост",
            "Edit" to "Изм.",
            "SAVE" to "СОХРАНИТЬ",
            "Save" to "Сохранить",
            "Edit Reminder" to "Изменить напоминание",
            "Edit Fasting" to "Изменить пост",
            "Edit Ramadan Fast" to "Настроить пост Рамадана",
            "Pin Fasting" to "Закрепить пост",
            "Ramadan" to "Рамадан",
            "Auto · Ramadan" to "Авто · Рамадан",
            "Optional note (max 5 words)" to "Заметка (макс. 5 слов)",
            "Add note" to "Добавить заметку",
            "Edit Time & Note" to "Изменить время и заметку",
            "Add Time & Note" to "Добавить время и заметку",
            "Note (max 5 words)" to "Заметка (макс. 5 слов)",
            "Fasting Alarm Settings" to "Настройки будильника поста",
            "Fasting Alarm Tone" to "Мелодия будильника поста",
            "Suhoor" to "Сухур",
            "Night Prayer" to "Ночная молитва",
            "Fasting Reminder" to "Напоминание о посте",
            "Before Fajr" to "До Фаджра",
            "On fasting day" to "В день поста",
            "Day before (skipped in Ramadan)" to "Накануне (скрыто в Рамадан)",
            "-1 hr" to "-1 ч",
            "-1.5 hr" to "-1,5 ч",
            "-2 hr" to "-2 ч",
            "Cannot pin past dates" to "Нельзя закрепить прошедшую дату",
            "No active alarms" to "Нет активных будильников",
            "Fasting day pinned" to "День поста закреплён",
            "Reminder updated" to "Напоминание обновлено",
            "Fasting alarm scheduled" to "Будильник поста запланирован",
            "Schedules Suhoor, Night Prayer, and day-before Fasting alarms using the Fasting alarm engine." to "Устанавливает будильники Сухура, ночной молитвы и напоминания накануне.",
            "Ramadan days are automatically pinned and cannot be removed." to "Дни Рамадана закреплены автоматически и не могут быть удалены.",
            "Day-Before Fasting Reminder is disabled and hidden during Ramadan." to "Напоминание накануне отключено и скрыто в месяц Рамадан.",
            "Tap chip to edit time or 5-word note" to "Нажмите для правки времени или заметки",
            "Time" to "Время",
            "No events or fasting pinned" to "Нет событий или постов"
        )
    )
}

fun enforceMaxWords(raw: String, maxWords: Int = 5): String {
    return raw.trim()
        .replace("\r", " ")
        .replace("\n", " ")
        .replace("\t", " ")
        .split(" ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(maxWords)
        .joinToString(" ")
}

fun dp(ctx: Context, v: Int): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

fun dpf(ctx: Context, v: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics)

fun roundBox(
    ctx: Context,
    fill: Int,
    radiusDp: Int = 14,
    strokeColor: Int = 0,
    strokeWidthDp: Int = 1
): GradientDrawable = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(ctx, radiusDp).toFloat()
    if (strokeColor != 0 && strokeWidthDp > 0) {
        setStroke(dp(ctx, strokeWidthDp), strokeColor)
    }
}

fun circleBox(
    ctx: Context,
    fill: Int,
    strokeColor: Int = 0,
    strokeWidthDp: Int = 2
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fill)
    if (strokeColor != 0 && strokeWidthDp > 0) {
        setStroke(dp(ctx, strokeWidthDp), strokeColor)
    }
}

fun dividerLine(ctx: Context, color: Int, marginTopDp: Int = 0, marginBottomDp: Int = 0): View = View(ctx).apply {
    setBackgroundColor(color)
    layoutParams = android.widget.LinearLayout.LayoutParams(
        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
        maxOf(1, dp(ctx, 1))
    ).apply {
        topMargin = dp(ctx, marginTopDp)
        bottomMargin = dp(ctx, marginBottomDp)
    }
}

fun makeLabel(
    ctx: Context,
    textStr: String,
    sp: Float = 16f,
    color: Int,
    bold: Boolean = false,
    mono: Boolean = false,
    medium: Boolean = false,
    maxFontScale: Float = 0f
): TextView = TextView(ctx).apply {
    text = textStr
    if (maxFontScale > 0f) {
        val curScale = ctx.resources.configuration.fontScale.coerceAtLeast(1f)
        val effectiveSp = if (curScale > maxFontScale) sp * (maxFontScale / curScale) else sp
        setTextSize(TypedValue.COMPLEX_UNIT_SP, effectiveSp)
    } else {
        textSize = sp
    }
    setTextColor(color)
    typeface = when {
        mono && bold -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        mono -> Typeface.MONOSPACE
        bold -> Typeface.create("sans-serif-medium", Typeface.BOLD)
        medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }
    if (mono) {
        fontFeatureSettings = "tnum"
    }
}

/**
 * Crisp Canvas-rendered Lucide-compatible vector icon (no blurry emojis).
 */
class VectorIconView(
    context: Context,
    private var iconName: String,
    private var iconColor: Int,
    private var strokeDp: Float = 1.9f,
    private var filledAccentColor: Int = 0
) : View(context) {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val p = Path()
    private val rf = RectF()

    fun setIcon(name: String, color: Int, filledAccent: Int = 0) {
        iconName = name
        iconColor = color
        filledAccentColor = filledAccent
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h)
        if (s <= 0f) return

        val scale = s / 24f
        val ox = (w - s) / 2f
        val oy = (h - s) / 2f

        strokePaint.color = iconColor
        strokePaint.strokeWidth = strokeDp * (s / dp(context, 22).toFloat().coerceAtLeast(1f))
        fillPaint.color = iconColor

        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)
        p.reset()

        when (iconName) {
            "sun" -> {
                if (filledAccentColor != 0) {
                    fillPaint.color = filledAccentColor
                    canvas.drawCircle(12f, 12f, 4.2f, fillPaint)
                    fillPaint.color = iconColor
                }
                canvas.drawCircle(12f, 12f, 4.2f, strokePaint)
                canvas.drawLine(12f, 2f, 12f, 4.4f, strokePaint)
                canvas.drawLine(12f, 19.6f, 12f, 22f, strokePaint)
                canvas.drawLine(2f, 12f, 4.4f, 12f, strokePaint)
                canvas.drawLine(19.6f, 12f, 22f, 12f, strokePaint)
                canvas.drawLine(4.9f, 4.9f, 6.6f, 6.6f, strokePaint)
                canvas.drawLine(17.4f, 17.4f, 19.1f, 19.1f, strokePaint)
                canvas.drawLine(4.9f, 19.1f, 6.6f, 17.4f, strokePaint)
                canvas.drawLine(17.4f, 6.6f, 19.1f, 4.9f, strokePaint)
            }
            "moon" -> {
                p.moveTo(12f, 3f)
                p.cubicTo(10.8f, 4.9f, 10.6f, 7.5f, 12f, 9.7f)
                p.cubicTo(13.4f, 11.9f, 16.1f, 12.8f, 18.6f, 12.1f)
                p.cubicTo(20.1f, 11.7f, 20.6f, 12.1f, 20.7f, 12.8f)
                p.cubicTo(20.1f, 17.5f, 16.1f, 21f, 11.3f, 21f)
                p.cubicTo(6.1f, 21f, 2f, 16.9f, 2f, 11.7f)
                p.cubicTo(2f, 6.8f, 5.7f, 2.8f, 10.5f, 2.2f)
                p.cubicTo(11.3f, 2.1f, 12.4f, 2.4f, 12f, 3f)
                p.close()
                if (filledAccentColor != 0) {
                    fillPaint.color = filledAccentColor
                    canvas.drawPath(p, fillPaint)
                    fillPaint.color = iconColor
                }
                canvas.drawPath(p, strokePaint)
            }
            "help" -> {
                canvas.drawCircle(12f, 12f, 9.2f, strokePaint)
                p.moveTo(9.3f, 9.2f)
                p.cubicTo(9.6f, 7.6f, 10.7f, 6.8f, 12.1f, 6.8f)
                p.cubicTo(13.7f, 6.8f, 14.9f, 7.8f, 14.9f, 9.3f)
                p.cubicTo(14.9f, 10.7f, 13.6f, 11.4f, 12.2f, 12.2f)
                p.lineTo(12f, 13.6f)
                canvas.drawPath(p, strokePaint)
                canvas.drawCircle(12f, 17f, 0.95f, fillPaint)
            }
            "chevron_down" -> {
                p.moveTo(6f, 9f); p.lineTo(12f, 15f); p.lineTo(18f, 9f)
                canvas.drawPath(p, strokePaint)
            }
            "settings" -> {
                canvas.drawCircle(12f, 12f, 3.2f, strokePaint)
                for (i in 0 until 8) {
                    canvas.save()
                    canvas.rotate(i * 45f, 12f, 12f)
                    canvas.drawLine(12f, 3.2f, 12f, 5.6f, strokePaint)
                    canvas.restore()
                }
                canvas.drawCircle(12f, 12f, 7.1f, strokePaint)
            }
            "calendar" -> {
                rf.set(3f, 4f, 21f, 21f)
                canvas.drawRoundRect(rf, 2.2f, 2.2f, strokePaint)
                canvas.drawLine(3f, 10f, 21f, 10f, strokePaint)
                canvas.drawLine(8f, 2f, 8f, 6f, strokePaint)
                canvas.drawLine(16f, 2f, 16f, 6f, strokePaint)
                canvas.drawCircle(8f, 14f, 0.9f, fillPaint)
                canvas.drawCircle(12f, 14f, 0.9f, fillPaint)
                canvas.drawCircle(16f, 14f, 0.9f, fillPaint)
                canvas.drawCircle(8f, 17.5f, 0.9f, fillPaint)
                canvas.drawCircle(12f, 17.5f, 0.9f, fillPaint)
            }
            "book" -> {
                p.moveTo(2f, 3.5f)
                p.lineTo(8.5f, 3.5f)
                p.cubicTo(10.5f, 3.5f, 12f, 5f, 12f, 7f)
                p.lineTo(12f, 20.5f)
                p.cubicTo(12f, 19f, 10.6f, 18f, 9f, 18f)
                p.lineTo(2f, 18f)
                p.close()
                canvas.drawPath(p, strokePaint)
                p.reset()
                p.moveTo(22f, 3.5f)
                p.lineTo(15.5f, 3.5f)
                p.cubicTo(13.5f, 3.5f, 12f, 5f, 12f, 7f)
                p.lineTo(12f, 20.5f)
                p.cubicTo(12f, 19f, 13.4f, 18f, 15f, 18f)
                p.lineTo(22f, 18f)
                p.close()
                canvas.drawPath(p, strokePaint)
            }
            "compass" -> {
                canvas.drawCircle(12f, 12f, 9.5f, strokePaint)
                p.moveTo(16.2f, 7.8f)
                p.lineTo(14.1f, 14.1f)
                p.lineTo(7.8f, 16.2f)
                p.lineTo(9.9f, 9.9f)
                p.close()
                canvas.drawPath(p, strokePaint)
            }
            "refresh" -> {
                rf.set(4f, 4f, 20f, 20f)
                canvas.drawArc(rf, -40f, 275f, false, strokePaint)
                p.moveTo(19.5f, 4f)
                p.lineTo(19.5f, 9.5f)
                p.lineTo(14f, 9.5f)
                canvas.drawPath(p, strokePaint)
            }
            "mappin" -> {
                p.moveTo(12f, 21.5f)
                p.cubicTo(12f, 21.5f, 5f, 14.8f, 5f, 10f)
                p.cubicTo(5f, 6.1f, 8.1f, 3f, 12f, 3f)
                p.cubicTo(15.9f, 3f, 19f, 6.1f, 19f, 10f)
                p.cubicTo(19f, 14.8f, 12f, 21.5f, 12f, 21.5f)
                p.close()
                canvas.drawPath(p, strokePaint)
                canvas.drawCircle(12f, 10f, 2.4f, strokePaint)
            }
            "bell" -> {
                p.moveTo(18f, 8f)
                p.cubicTo(18f, 4.7f, 15.3f, 2.5f, 12f, 2.5f)
                p.cubicTo(8.7f, 2.5f, 6f, 4.7f, 6f, 8f)
                p.lineTo(6f, 13.5f)
                p.lineTo(4f, 17f)
                p.lineTo(20f, 17f)
                p.lineTo(18f, 13.5f)
                p.close()
                canvas.drawPath(p, strokePaint)
                rf.set(9.8f, 17f, 14.2f, 21f)
                canvas.drawArc(rf, 0f, 180f, false, strokePaint)
            }
            "lock" -> {
                rf.set(4.5f, 11f, 19.5f, 21f)
                canvas.drawRoundRect(rf, 2f, 2f, strokePaint)
                rf.set(7.5f, 3.5f, 16.5f, 14f)
                canvas.drawArc(rf, 180f, 180f, false, strokePaint)
                canvas.drawLine(7.5f, 8.7f, 7.5f, 11f, strokePaint)
                canvas.drawLine(16.5f, 8.7f, 16.5f, 11f, strokePaint)
            }
            "upload" -> {
                canvas.drawLine(12f, 3f, 12f, 15f, strokePaint)
                p.moveTo(7f, 8f); p.lineTo(12f, 3f); p.lineTo(17f, 8f)
                canvas.drawPath(p, strokePaint)
                p.reset()
                p.moveTo(21f, 15f); p.lineTo(21f, 19f)
                p.cubicTo(21f, 20.1f, 20.1f, 21f, 19f, 21f)
                p.lineTo(5f, 21f)
                p.cubicTo(3.9f, 21f, 3f, 20.1f, 3f, 19f)
                p.lineTo(3f, 15f)
                canvas.drawPath(p, strokePaint)
            }
            "play" -> {
                p.moveTo(7f, 4.5f)
                p.lineTo(19f, 12f)
                p.lineTo(7f, 19.5f)
                p.close()
                canvas.drawPath(p, fillPaint)
            }
            "stop" -> {
                rf.set(6f, 6f, 18f, 18f)
                canvas.drawRoundRect(rf, 1.5f, 1.5f, fillPaint)
            }
            "trash" -> {
                canvas.drawLine(3f, 6f, 21f, 6f, strokePaint)
                p.moveTo(8f, 6f); p.lineTo(9f, 3f); p.lineTo(15f, 3f); p.lineTo(16f, 6f)
                canvas.drawPath(p, strokePaint)
                p.reset()
                p.moveTo(5.5f, 6f); p.lineTo(6.5f, 19.5f)
                p.cubicTo(6.6f, 20.4f, 7.3f, 21f, 8.2f, 21f)
                p.lineTo(15.8f, 21f)
                p.cubicTo(16.7f, 21f, 17.4f, 20.4f, 17.5f, 19.5f)
                p.lineTo(18.5f, 6f)
                canvas.drawPath(p, strokePaint)
                canvas.drawLine(10f, 10.5f, 10f, 16.5f, strokePaint)
                canvas.drawLine(14f, 10.5f, 14f, 16.5f, strokePaint)
            }
            "volume" -> {
                p.moveTo(11f, 5f); p.lineTo(6f, 9f); p.lineTo(2.5f, 9f); p.lineTo(2.5f, 15f)
                p.lineTo(6f, 15f); p.lineTo(11f, 19f); p.close()
                canvas.drawPath(p, strokePaint)
                rf.set(12.5f, 8.2f, 17f, 15.8f)
                canvas.drawArc(rf, -55f, 110f, false, strokePaint)
                rf.set(14.5f, 5.5f, 21.5f, 18.5f)
                canvas.drawArc(rf, -55f, 110f, false, strokePaint)
            }
            "wifi" -> {
                rf.set(2f, 6f, 22f, 24f)
                canvas.drawArc(rf, -135f, 90f, false, strokePaint)
                rf.set(5.5f, 10f, 18.5f, 22f)
                canvas.drawArc(rf, -135f, 90f, false, strokePaint)
                rf.set(9f, 14f, 15f, 20f)
                canvas.drawArc(rf, -135f, 90f, false, strokePaint)
                canvas.drawCircle(12f, 19.5f, 1.3f, fillPaint)
            }
            "gps" -> {
                canvas.drawCircle(12f, 12f, 7f, strokePaint)
                canvas.drawCircle(12f, 12f, 2.4f, fillPaint)
                canvas.drawLine(12f, 2f, 12f, 5f, strokePaint)
                canvas.drawLine(12f, 19f, 12f, 22f, strokePaint)
                canvas.drawLine(2f, 12f, 5f, 12f, strokePaint)
                canvas.drawLine(19f, 12f, 22f, 12f, strokePaint)
            }
            "rotate_ccw" -> {
                rf.set(4f, 4f, 20f, 20f)
                canvas.drawArc(rf, -140f, 280f, false, strokePaint)
                p.moveTo(4f, 4f); p.lineTo(4f, 9.5f); p.lineTo(9.5f, 9.5f)
                canvas.drawPath(p, strokePaint)
            }
            "arrow_left" -> {
                canvas.drawLine(19f, 12f, 5f, 12f, strokePaint)
                p.moveTo(11f, 6f); p.lineTo(5f, 12f); p.lineTo(11f, 18f)
                canvas.drawPath(p, strokePaint)
            }
            "arrow_right" -> {
                canvas.drawLine(5f, 12f, 19f, 12f, strokePaint)
                p.moveTo(13f, 6f); p.lineTo(19f, 12f); p.lineTo(13f, 18f)
                canvas.drawPath(p, strokePaint)
            }
            "chevron_left" -> {
                p.moveTo(15f, 6f); p.lineTo(9f, 12f); p.lineTo(15f, 18f)
                canvas.drawPath(p, strokePaint)
            }
            "chevron_right" -> {
                p.moveTo(9f, 6f); p.lineTo(15f, 12f); p.lineTo(9f, 18f)
                canvas.drawPath(p, strokePaint)
            }
            "bookmark" -> {
                p.moveTo(6f, 3.5f); p.lineTo(18f, 3.5f); p.lineTo(18f, 21f)
                p.lineTo(12f, 16.5f); p.lineTo(6f, 21f); p.close()
                canvas.drawPath(p, strokePaint)
            }
            "bookmark_filled" -> {
                p.moveTo(6f, 3.5f); p.lineTo(18f, 3.5f); p.lineTo(18f, 21f)
                p.lineTo(12f, 16.5f); p.lineTo(6f, 21f); p.close()
                canvas.drawPath(p, fillPaint)
                canvas.drawPath(p, strokePaint)
            }
            "list" -> {
                canvas.drawLine(8f, 6f, 20f, 6f, strokePaint)
                canvas.drawLine(8f, 12f, 20f, 12f, strokePaint)
                canvas.drawLine(8f, 18f, 20f, 18f, strokePaint)
                canvas.drawCircle(4.5f, 6f, 1f, fillPaint)
                canvas.drawCircle(4.5f, 12f, 1f, fillPaint)
                canvas.drawCircle(4.5f, 18f, 1f, fillPaint)
            }
            "close" -> {
                canvas.drawLine(6f, 6f, 18f, 18f, strokePaint)
                canvas.drawLine(18f, 6f, 6f, 18f, strokePaint)
            }
            "hard_drive" -> {
                rf.set(3f, 13f, 21f, 20f)
                canvas.drawRoundRect(rf, 2f, 2f, strokePaint)
                p.moveTo(3.3f, 13.5f); p.lineTo(6.2f, 5.5f)
                p.cubicTo(6.6f, 4.6f, 7.4f, 4f, 8.4f, 4f)
                p.lineTo(15.6f, 4f)
                p.cubicTo(16.6f, 4f, 17.4f, 4.6f, 17.8f, 5.5f)
                p.lineTo(20.7f, 13.5f)
                canvas.drawPath(p, strokePaint)
                canvas.drawCircle(7f, 16.5f, 0.9f, fillPaint)
                canvas.drawCircle(10.5f, 16.5f, 0.9f, fillPaint)
            }
            "music" -> {
                p.moveTo(9f, 17.5f); p.lineTo(9f, 5f); p.lineTo(19f, 3.5f); p.lineTo(19f, 15.5f)
                canvas.drawPath(p, strokePaint)
                canvas.drawCircle(6.8f, 17.8f, 2.4f, strokePaint)
                canvas.drawCircle(16.8f, 15.8f, 2.4f, strokePaint)
            }
            "maximize" -> {
                p.moveTo(15f, 3f); p.lineTo(21f, 3f); p.lineTo(21f, 9f)
                canvas.drawPath(p, strokePaint)
                p.reset()
                p.moveTo(9f, 21f); p.lineTo(3f, 21f); p.lineTo(3f, 15f)
                canvas.drawPath(p, strokePaint)
                canvas.drawLine(20.5f, 3.5f, 14f, 10f, strokePaint)
                canvas.drawLine(3.5f, 20.5f, 10f, 14f, strokePaint)
            }
            "sparkles" -> {
                p.moveTo(12f, 3f)
                p.lineTo(13.9f, 8.6f); p.lineTo(19.5f, 10.5f)
                p.lineTo(13.9f, 12.4f); p.lineTo(12f, 18f)
                p.lineTo(10.1f, 12.4f); p.lineTo(4.5f, 10.5f)
                p.lineTo(10.1f, 8.6f); p.close()
                canvas.drawPath(p, strokePaint)
                canvas.drawLine(18.5f, 3.5f, 18.5f, 6.5f, strokePaint)
                canvas.drawLine(17f, 5f, 20f, 5f, strokePaint)
                canvas.drawLine(5.5f, 17f, 5.5f, 20f, strokePaint)
                canvas.drawLine(4f, 18.5f, 7f, 18.5f, strokePaint)
            }
            "pin" -> {
                canvas.drawLine(12f, 17f, 12f, 22f, strokePaint)
                p.moveTo(5f, 17f); p.lineTo(19f, 17f)
                p.lineTo(17f, 11f); p.lineTo(17f, 5f)
                p.lineTo(18.5f, 3.5f); p.lineTo(5.5f, 3.5f)
                p.lineTo(7f, 5f); p.lineTo(7f, 11f); p.close()
                canvas.drawPath(p, strokePaint)
            }
            "globe" -> {
                canvas.drawCircle(12f, 12f, 9.2f, strokePaint)
                canvas.drawLine(2.8f, 12f, 21.2f, 12f, strokePaint)
                rf.set(8.2f, 2.8f, 15.8f, 21.2f)
                canvas.drawOval(rf, strokePaint)
            }
            "check" -> {
                p.moveTo(5f, 12.5f); p.lineTo(9.8f, 17.2f); p.lineTo(19f, 7.2f)
                canvas.drawPath(p, strokePaint)
            }
            "pen" -> {
                p.moveTo(9f, 11f); p.lineTo(14.5f, 5.5f); p.lineTo(18.5f, 9.5f); p.lineTo(13f, 15f); p.close()
                canvas.drawPath(p, strokePaint)
                p.reset()
                p.moveTo(9f, 11f); p.lineTo(5f, 15f); p.lineTo(4f, 19f); p.lineTo(8f, 18f); p.lineTo(12f, 14f)
                canvas.drawPath(p, strokePaint)
                canvas.drawLine(3f, 21f, 13f, 21f, strokePaint)
            }
            else -> {
                canvas.drawCircle(12f, 12f, 7f, strokePaint)
            }
        }
        canvas.restore()
    }
}

/**
 * Custom Pill Switch matching web PrayerListPanel.tsx (54dp x 32dp track, crisp white thumb + checkmark).
 */
class PillSwitchView(context: Context) : View(context) {
    private var checked = true
    private var accentColor = Color.parseColor("#0F766E")
    private var offTrackColor = Color.parseColor("#E2E8F0")
    private var disabledState = false
    private var thumbPos = 1f // 0f = left (off), 1f = right (on)
    private var animator: ValueAnimator? = null
    private var changeListener: ((Boolean) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(30, 15, 23, 42)
    }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val checkPath = Path()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            if (!disabledState) {
                setChecked(!checked, animate = true)
                changeListener?.invoke(checked)
            }
        }
    }

    fun configure(
        isChecked: Boolean,
        dark: Boolean,
        onColor: Int = Color.parseColor("#0F766E"),
        disabled: Boolean = false,
        onToggle: ((Boolean) -> Unit)? = null
    ) {
        accentColor = onColor
        offTrackColor = if (dark) Color.parseColor("#334155") else Color.parseColor("#E2E8F0")
        disabledState = disabled
        alpha = if (disabled && !isChecked) 0.6f else 1f
        isEnabled = !disabled
        changeListener = onToggle
        setChecked(isChecked, animate = false)
    }

    fun setChecked(v: Boolean, animate: Boolean = true) {
        checked = v
        val target = if (v) 1f else 0f
        animator?.cancel()
        if (animate) {
            animator = ValueAnimator.ofFloat(thumbPos, target).apply {
                duration = 160L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    thumbPos = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            thumbPos = target
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = h / 2f
        rect.set(0f, 0f, w, h)
        trackPaint.color = if (checked) accentColor else offTrackColor
        canvas.drawRoundRect(rect, radius, radius, trackPaint)

        val pad = dp(context, 4).toFloat()
        val thumbR = (h - pad * 2f) / 2f
        val startX = pad + thumbR
        val endX = w - pad - thumbR
        val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val effPos = if (isRtl) 1f - thumbPos else thumbPos
        val cx = startX + (endX - startX) * effPos
        val cy = h / 2f

        canvas.drawCircle(cx, cy + dpf(context, 1f), thumbR, shadowPaint)
        canvas.drawCircle(cx, cy, thumbR, thumbPaint)

        if (checked && thumbPos > 0.45f) {
            checkPaint.color = accentColor
            checkPaint.strokeWidth = dpf(context, 2.1f)
            checkPath.reset()
            val u = thumbR * 0.42f
            checkPath.moveTo(cx - u * 1.0f, cy + u * 0.05f)
            checkPath.lineTo(cx - u * 0.25f, cy + u * 0.8f)
            checkPath.lineTo(cx + u * 1.1f, cy - u * 0.65f)
            canvas.drawPath(checkPath, checkPaint)
        }
    }
}

/**
 * Countdown ring with centered BellRing vector icon matching CountdownHero.tsx.
 */
class CountdownRingView(context: Context) : View(context) {
    private var progressRatio = 0.35f
    private var darkMode = false

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val oval = RectF()
    private val bellPath = Path()

    fun updateState(ratio: Float, dark: Boolean) {
        val clamped = ratio.coerceIn(0.04f, 1f)
        if (darkMode == dark && abs(clamped - progressRatio) < 0.005f) return
        progressRatio = clamped
        darkMode = dark
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val stroke = size * 0.068f
        val pad = stroke / 2f + size * 0.06f
        oval.set(pad, pad, size - pad, size - pad)

        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        trackPaint.color = if (darkMode) Color.parseColor("#2E3842") else Color.parseColor("#D6DCD1")
        val accent = if (darkMode) Color.parseColor("#4FD1C5") else Color.parseColor("#0F766E")
        arcPaint.color = accent

        canvas.drawArc(oval, 0f, 360f, false, trackPaint)
        canvas.drawArc(oval, -90f, 360f * progressRatio, false, arcPaint)

        // Centered BellRing vector icon
        val iconSize = size * 0.25f
        val sc = iconSize / 24f
        canvas.save()
        canvas.translate((size - iconSize) / 2f, (size - iconSize) / 2f)
        canvas.scale(sc, sc)
        bellPaint.color = accent
        bellPaint.strokeWidth = 2.1f
        bellPath.reset()
        bellPath.moveTo(18f, 8f)
        bellPath.cubicTo(18f, 4.7f, 15.3f, 2.5f, 12f, 2.5f)
        bellPath.cubicTo(8.7f, 2.5f, 6f, 4.7f, 6f, 8f)
        bellPath.lineTo(6f, 13.5f)
        bellPath.lineTo(4f, 17f)
        bellPath.lineTo(20f, 17f)
        bellPath.lineTo(18f, 13.5f)
        bellPath.close()
        canvas.drawPath(bellPath, bellPaint)
        oval.set(9.8f, 17f, 14.2f, 21f)
        canvas.drawArc(oval, 0f, 180f, false, bellPaint)
        oval.set(2.5f, 2.5f, 7f, 8f)
        canvas.drawArc(oval, -145f, 55f, false, bellPaint)
        oval.set(17f, 2.5f, 21.5f, 8f)
        canvas.drawArc(oval, -90f, 55f, false, bellPaint)
        canvas.restore()
    }
}

/**
 * Astrolabe & Illuminated Mihrab Qibla Dial matching QiblaCompassPanel.tsx SVG 1:1.
 */
class QiblaCompassView(context: Context) : View(context) {
    private var qiblaDeg: Float? = null
    private var headingDeg: Float = 0f
    private var darkMode = false
    private var arabicLabels = false

    private val dialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(9f, 15f), 0f)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val rect = RectF()
    private val path = Path()
    private var cachedAligned = false
    private var cachedRadius = -1f
    private var dialShader: Shader? = null
    private var goldShader: Shader? = null

    fun updateCompass(qDeg: Float?, hDeg: Float, dark: Boolean, arMode: Boolean = false) {
        val hDelta = abs(((hDeg - headingDeg + 540f) % 360f) - 180f)
        if (qiblaDeg == qDeg && darkMode == dark && arabicLabels == arMode && hDelta < 0.35f) return
        qiblaDeg = qDeg
        headingDeg = hDeg
        darkMode = dark
        arabicLabels = arMode
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val sc = size / 320f
        val ox = (width - size) / 2f
        val oy = (height - size) / 2f

        val aligned = qiblaDeg?.let { q ->
            val diff = ((q - headingDeg + 540f) % 360f) - 180f
            abs(diff) <= 5f
        } ?: false

        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(sc, sc)

        if (dialShader == null || cachedAligned != aligned || abs(cachedRadius - size) > 1f) {
            cachedAligned = aligned
            cachedRadius = size
            dialShader = RadialGradient(
                160f, 147f, 172f,
                intArrayOf(
                    Color.parseColor(if (aligned) "#127A6E" else "#0D5F56"),
                    Color.parseColor("#08433D"),
                    Color.parseColor("#052C28")
                ),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            goldShader = LinearGradient(
                160f, 52f, 196f, 226f,
                intArrayOf(
                    Color.parseColor("#FEF3C7"),
                    Color.parseColor("#FBBF24"),
                    Color.parseColor("#D97706")
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        // Subtle alignment glow halo around entire dial when aligned
        if (aligned) {
            fillPaint.color = Color.argb(46, 13, 95, 86)
            canvas.drawCircle(160f, 160f, 154f, fillPaint)
        }

        // Outer Rub el Hizb architectural star ring
        strokePaint.color = Color.argb(56, 253, 230, 138)
        strokePaint.strokeWidth = 1.2f
        rect.set(44f, 44f, 276f, 276f)
        canvas.drawRoundRect(rect, 18f, 18f, strokePaint)
        canvas.save()
        canvas.rotate(45f, 160f, 160f)
        canvas.drawRoundRect(rect, 18f, 18f, strokePaint)
        canvas.restore()

        // Main Emerald Dial Plate with radial gradient
        dialPaint.shader = dialShader
        canvas.drawCircle(160f, 160f, 140f, dialPaint)
        dialPaint.shader = null

        // Outer gold border stroke
        strokePaint.color = if (aligned) Color.parseColor("#FDE68A") else Color.argb(90, 253, 230, 138)
        strokePaint.strokeWidth = if (aligned) 3.0f else 2.0f
        canvas.drawCircle(160f, 160f, 140f, strokePaint)

        // Inner dashed circle (r=114) & faint inner gold circle (r=70)
        dashedPaint.color = Color.argb(38, 255, 255, 255)
        dashedPaint.strokeWidth = 1.1f
        canvas.drawCircle(160f, 160f, 114f, dashedPaint)

        strokePaint.color = Color.argb(42, 253, 230, 138)
        strokePaint.strokeWidth = 1.0f
        canvas.drawCircle(160f, 160f, 70f, strokePaint)

        // Alignment Halo Arc at top phone lubber line
        strokePaint.color = if (aligned) Color.parseColor("#34D399") else Color.argb(115, 253, 230, 138)
        strokePaint.strokeWidth = if (aligned) 5.0f else 3.0f
        rect.set(21f, 21f, 299f, 299f)
        canvas.drawArc(rect, -98f, 16f, false, strokePaint)

        // Rotating Compass Rose (-headingDeg)
        canvas.save()
        canvas.rotate(-headingDeg, 160f, 160f)

        for (deg in 0 until 360 step 10) {
            val isMajor = deg % 30 == 0
            val isNorth = deg == 0
            canvas.save()
            canvas.rotate(deg.toFloat(), 160f, 160f)
            strokePaint.strokeWidth = when {
                isNorth -> 2.5f
                isMajor -> 1.8f
                else -> 1.0f
            }
            strokePaint.color = when {
                isNorth -> Color.parseColor("#F87171")
                isMajor -> Color.parseColor("#FDE68A")
                else -> Color.argb(90, 255, 255, 255)
            }
            canvas.drawLine(160f, 26f, 160f, if (isMajor) 36f else 32f, strokePaint)

            val rawDir = when (deg) {
                0 -> "N"
                90 -> "E"
                180 -> "S"
                270 -> "W"
                else -> null
            }
            val cardinal = if (rawDir != null) {
                if (arabicLabels) {
                    when (rawDir) { "N" -> "ش"; "E" -> "ق"; "S" -> "ج"; else -> "غ" }
                } else AppLocale.trCardinal(rawDir, false)
            } else null
            if (cardinal != null) {
                labelPaint.color = if (isNorth) Color.parseColor("#FCA5A5") else Color.WHITE
                labelPaint.textSize = if (isNorth) 18.5f else 15f
                canvas.drawText(cardinal, 160f, 52f, labelPaint)
            }
            canvas.restore()
        }

        // Astrolabe inner 8-ray crosshairs
        strokePaint.color = Color.argb(31, 255, 255, 255)
        strokePaint.strokeWidth = 1.0f
        canvas.drawLine(160f, 62f, 160f, 258f, strokePaint)
        canvas.drawLine(62f, 160f, 258f, 160f, strokePaint)
        canvas.drawLine(91f, 91f, 229f, 229f, strokePaint)
        canvas.drawLine(229f, 91f, 91f, 229f, strokePaint)

        // Illuminated Qibla Direction Arrow & Kaaba Marker
        qiblaDeg?.let { qDeg ->
            canvas.save()
            canvas.rotate(qDeg, 160f, 160f)

            // Illuminated Qibla Beam Cone
            path.reset()
            path.moveTo(160f, 160f)
            path.lineTo(122f, 44f)
            rect.set(34f, 34f, 286f, 286f)
            path.arcTo(rect, -108f, 36f)
            path.close()
            fillPaint.color = Color.argb(if (aligned) 72 else 36, 253, 230, 138)
            canvas.drawPath(path, fillPaint)

            // Left bright gold facet of 3D arrow
            path.reset()
            path.moveTo(160f, 52f)
            path.lineTo(124f, 118f)
            path.lineTo(146f, 112f)
            path.lineTo(146f, 226f)
            path.lineTo(160f, 210f)
            path.close()
            fillPaint.color = Color.parseColor("#FEF08A")
            canvas.drawPath(path, fillPaint)
            strokePaint.color = Color.parseColor("#052C28")
            strokePaint.strokeWidth = 2.0f
            canvas.drawPath(path, strokePaint)

            // Right shaded gold gradient facet of 3D arrow
            path.reset()
            path.moveTo(160f, 52f)
            path.lineTo(196f, 118f)
            path.lineTo(174f, 112f)
            path.lineTo(174f, 226f)
            path.lineTo(160f, 210f)
            path.close()
            fillPaint.shader = goldShader
            canvas.drawPath(path, fillPaint)
            fillPaint.shader = null
            canvas.drawPath(path, strokePaint)

            // Center highlight spine
            strokePaint.color = Color.argb(218, 255, 251, 235)
            strokePaint.strokeWidth = 2.0f
            canvas.drawLine(160f, 56f, 160f, 208f, strokePaint)

            // Kaaba Emblem crowning the arrowhead
            rect.set(144f, 22f, 176f, 54f)
            fillPaint.color = Color.parseColor("#0F172A")
            canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
            strokePaint.color = Color.parseColor("#FDE68A")
            strokePaint.strokeWidth = 2.2f
            canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
            fillPaint.color = Color.parseColor("#FBBF24")
            canvas.drawRect(146f, 30f, 174f, 34.5f, fillPaint)
            rect.set(163f, 39f, 168.5f, 48.5f)
            canvas.drawRoundRect(rect, 1f, 1f, fillPaint)

            canvas.restore()
        }

        canvas.restore() // end compass rose rotation

        // Fixed top Phone Sight / Mihrab Crown triangle
        path.reset()
        path.moveTo(160f, 21f)
        path.lineTo(150f, 4f)
        path.lineTo(170f, 4f)
        path.close()
        fillPaint.color = Color.parseColor(if (aligned) "#FDE68A" else "#0D5F56")
        canvas.drawPath(path, fillPaint)
        strokePaint.color = Color.parseColor(if (aligned) "#0D5F56" else "#FDE68A")
        strokePaint.strokeWidth = 1.6f
        canvas.drawPath(path, strokePaint)

        // Center Brass Astrolabe Hub
        fillPaint.color = Color.parseColor("#0F172A")
        canvas.drawCircle(160f, 160f, 14f, fillPaint)
        strokePaint.color = Color.parseColor("#FDE68A")
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(160f, 160f, 14f, strokePaint)
        fillPaint.color = Color.parseColor(if (aligned) "#34D399" else "#FDE68A")
        canvas.drawCircle(160f, 160f, 5f, fillPaint)

        canvas.restore()
    }
}

object TonePreviewPlayer {
    private var mediaPlayer: MediaPlayer? = null
    @Volatile
    private var synthTrack: AudioTrack? = null

    fun playSlotOrPreset(
        context: Context,
        slotKey: String,
        presetTone: String,
        maxVolPct: Int,
        onEnded: () -> Unit
    ) {
        stop()
        val prefs = context.getSharedPreferences("alex_settings", Context.MODE_PRIVATE)
        val uriStr = when {
            slotKey == "default-adhan" -> if (presetTone == "custom") prefs.getString("default_adhan_uri", null) else null
            slotKey == "reminder" -> {
                val rSel = prefs.getString("rem_tone_sel", "default") ?: "default"
                when (rSel) {
                    "reminder-custom", "custom" -> prefs.getString("rem_tone_uri", null)
                    "default" -> if ((prefs.getString("selected_tone", "medina") ?: "medina") == "custom") prefs.getString("ringtone_uri", null) else null
                    else -> null
                }
            }
            slotKey == "fasting" -> {
                val fSel = prefs.getString("fasting_tone_sel", "default") ?: "default"
                when (fSel) {
                    "fasting-custom", "custom" -> prefs.getString("fasting_tone_uri", null)
                    "default" -> if ((prefs.getString("selected_tone", "medina") ?: "medina") == "custom") prefs.getString("ringtone_uri", null) else null
                    else -> null
                }
            }
            slotKey.startsWith("prayer-") -> {
                val pid = slotKey.removePrefix("prayer-")
                val sel = prefs.getString("adhan_sel_" + pid, "default") ?: "default"
                when (sel) {
                    "prayer-custom" -> prefs.getString("prayer_uri_" + pid, null)
                    "default" -> {
                        val defTone = prefs.getString("default_adhan_tone", "medina") ?: "medina"
                        if (defTone == "custom") prefs.getString("default_adhan_uri", null) else null
                    }
                    else -> null
                }
            }
            presetTone == "custom" -> prefs.getString("ringtone_uri", null)
            else -> null
        }

        val effectiveTone = when {
            slotKey == "default-adhan" -> presetTone
            slotKey == "reminder" -> {
                val rSel = prefs.getString("rem_tone_sel", "default") ?: "default"
                if (rSel == "default") prefs.getString("selected_tone", "medina") ?: "medina" else rSel
            }
            slotKey == "fasting" -> {
                val fSel = prefs.getString("fasting_tone_sel", "default") ?: "default"
                if (fSel == "default") prefs.getString("selected_tone", "medina") ?: "medina" else fSel
            }
            slotKey.startsWith("prayer-") -> {
                val pid = slotKey.removePrefix("prayer-")
                val sel = prefs.getString("adhan_sel_" + pid, "default") ?: "default"
                if (sel == "default") prefs.getString("default_adhan_tone", "medina") ?: "medina" else sel
            }
            else -> presetTone
        }

        playResolved(context, effectiveTone, uriStr, maxVolPct, onEnded)
    }

    fun playCustomUriOrPreset(
        context: Context,
        toneSel: String,
        customUriStr: String?,
        maxVolPct: Int,
        defaultSlotKey: String = "reminder",
        onEnded: () -> Unit
    ) {
        stop()
        val uriStr: String?
        val effectiveTone: String
        when (toneSel) {
            "reminder-custom", "fasting-custom", "custom" -> {
                uriStr = customUriStr
                effectiveTone = "medina"
            }
            "default" -> {
                playSlotOrPreset(context, defaultSlotKey, "medina", maxVolPct, onEnded)
                return
            }
            else -> {
                uriStr = null
                effectiveTone = toneSel
            }
        }
        playResolved(context, effectiveTone, uriStr, maxVolPct, onEnded)
    }

    private fun playResolved(
        context: Context,
        effectiveTone: String,
        uriStr: String?,
        maxVolPct: Int,
        onEnded: () -> Unit
    ) {
        val gain = (maxVolPct.coerceIn(20, 100) / 100f)

        if (!uriStr.isNullOrEmpty()) {
            val started = runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    if (uriStr.startsWith("asset://")) {
                        val assetName = uriStr.removePrefix("asset://").trimStart('/')
                        val afd = context.assets.openFd(assetName)
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                    } else {
                        setDataSource(context, Uri.parse(uriStr))
                    }
                    prepare()
                    setVolume(gain, gain)
                    setOnCompletionListener { onEnded() }
                    start()
                }
            }.isSuccess
            if (started) return
        }

        playSynthesizedChime(effectiveTone, gain * 0.55f, onEnded)
    }

    private fun playSynthesizedChime(presetTone: String, gain: Float, onEnded: () -> Unit) {
        thread(start = true) {
            val sampleRate = 22050
            val notes = when (presetTone) {
                "bell" -> listOf(
                    Triple(880.0, 0.0, 0.16),
                    Triple(880.0, 0.22, 0.16),
                    Triple(880.0, 0.44, 0.16),
                    Triple(1046.5, 0.70, 0.35)
                )
                "ascending" -> listOf(
                    Triple(440.0, 0.0, 0.45),
                    Triple(554.37, 0.32, 0.45),
                    Triple(659.25, 0.64, 0.72)
                )
                else -> listOf(
                    Triple(523.25, 0.0, 0.65),
                    Triple(659.25, 0.22, 0.65),
                    Triple(783.99, 0.44, 0.85)
                )
            }
            val totalSec = 1.45
            val totalSamples = (sampleRate * totalSec).toInt()
            val pcm = ShortArray(totalSamples)

            for ((freq, startSec, durSec) in notes) {
                val startIdx = (startSec * sampleRate).toInt().coerceIn(0, totalSamples - 1)
                val lenSamples = (durSec * sampleRate).toInt()
                for (i in 0 until lenSamples) {
                    val idx = startIdx + i
                    if (idx >= totalSamples) break
                    val t = i.toDouble() / sampleRate
                    val env = if (t < 0.03) (t / 0.03) else exp(-(t - 0.03) * 3.8)
                    val wave = sin(2.0 * PI * freq * t) * 0.8 + sin(2.0 * PI * (freq * 2.0) * t) * 0.2
                    val v = (pcm[idx].toDouble() + wave * env * gain * 22000.0)
                        .coerceIn(-32767.0, 32767.0)
                    pcm[idx] = v.roundToInt().toShort()
                }
            }

            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                synthTrack = track
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((totalSec * 1000).toLong())
                runCatching { track.stop(); track.release() }
                if (synthTrack === track) synthTrack = null
            }
            onEnded()
        }
    }

    fun stop() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        val t = synthTrack
        synthTrack = null
        if (t != null) {
            runCatching { t.stop(); t.release() }
        }
    }
}
