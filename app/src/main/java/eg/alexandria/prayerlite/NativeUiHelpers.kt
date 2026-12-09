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
    medium: Boolean = false
): TextView = TextView(ctx).apply {
    text = textStr
    textSize = sp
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
        val cx = startX + (endX - startX) * thumbPos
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
        progressRatio = ratio.coerceIn(0.04f, 1f)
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

    fun updateCompass(qDeg: Float?, hDeg: Float, dark: Boolean) {
        qiblaDeg = qDeg
        headingDeg = hDeg
        darkMode = dark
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

            val cardinal = when (deg) {
                0 -> "N"
                90 -> "E"
                180 -> "S"
                270 -> "W"
                else -> null
            }
            if (cardinal != null) {
                labelPaint.color = if (isNorth) Color.parseColor("#FCA5A5") else Color.WHITE
                labelPaint.textSize = if (isNorth) 15f else 12f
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
            slotKey.startsWith("prayer-") -> {
                val pid = slotKey.removePrefix("prayer-")
                val sel = prefs.getString("adhan_sel_" + pid, "default") ?: "default"
                if (sel == "default") prefs.getString("default_adhan_tone", "medina") ?: "medina" else sel
            }
            else -> presetTone
        }

        val gain = (maxVolPct.coerceIn(20, 100) / 100f)

        if (!uriStr.isNullOrEmpty()) {
            val started = runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(context, Uri.parse(uriStr))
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
