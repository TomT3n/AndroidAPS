package app.aaps.persistentNotification

import android.app.Notification
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.toColorInt
import app.aaps.R
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.BS
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.TrendArrow
import app.aaps.implementation.androidNotification.standAlone
import app.aaps.webui.WebUiPrefs
import app.aaps.webui.WebUiRules
import app.aaps.webui.WebUiText
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** The one notification of the app: the glucose, what is active, and a graph when it is opened. */
class HomePanel(private val context: Context, private val prefs: WebUiPrefs) {

    /** All glucose values are mmol/L. [value] is the last reading, also when it is old: then it is crossed out. [measuredAt] is the time of that reading, [cob] is null when it is not known. */
    data class Content(val bluetoothOn: Boolean, val value: Double?, val measuredAt: Long?, val arrow: TrendArrow?, val change: Double?, val iob: Double, val cob: Double?, val basal: String, val readings: List<GV>, val doses: List<BS>, val low: Double, val high: Double, val now: Long)

    /** [screenOff]: only the screen that is always on can show it now. [content] may be some minutes old, so the time comes with [now]. */
    fun show(builder: NotificationCompat.Builder, content: Content, screenOff: Boolean, now: Long) {
        val simple = prefs.panelSimple
        val value = content.value?.let { WebUiText.number(it, 1) } ?: "–"
        val late = content.measuredAt?.let { WebUiRules.age(it, now) } != WebUiRules.Age.FRESH
        val change = content.change?.takeIf { !late }?.let { (if (it >= 0.05) "+" else "") + WebUiText.number(it, 1).replace("-0,0", "0,0").replace('-', '−') }
        val minutes = content.measuredAt?.let { (now - it) / 60_000L }
        val beside = when {
            !content.bluetoothOn  -> "Bluetooth er av"
            minutes == null       -> "Ingen verdier"
            late                  -> if (minutes < 120) "Mangler verdi, $minutes min" else "Mangler verdi, ${minutes / 60} t"
            simple || !prefs.panelChange || change == null -> "mmol/L"
            else                  -> change
        }
        val degrees = WebUiRules.degrees(content.arrow).takeIf { !late }
        val state = content.value?.takeIf { !late }?.let { State.of(it, content.low, content.high) }
        val active = listOfNotNull("${WebUiText.number(content.iob, 1).replace('-', '−')} E", content.cob?.let { "${it.roundToInt()} g" }).joinToString("  ·  ")
        // The texts for a watch, a car and the reader for the blind
        builder.setContentTitle(listOfNotNull(value, content.arrow?.symbol.takeIf { degrees != null }, beside).joinToString(" ")).setContentText(active).setSubText(null)
        builder.setVisibility(if (prefs.panelOnLockScreen) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_SECRET)
        if (prefs.panelNumber && !(screenOff && prefs.panelOnLockScreen) && content.value != null) builder.setSmallIcon(IconCompat.createWithBitmap(number(value, late)))
        if (screenOff && prefs.panelOnLockScreen) return alwaysOn(builder, value, beside, active, content, late)
        builder.standAlone(context)
        builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.value, value)
            setTextViewText(R.id.change, beside)
            setTextViewText(R.id.value_late, crossedOut(value))
            setViewVisibility(R.id.value, if (late) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.value_late, if (late) View.VISIBLE else View.GONE)
            if (degrees == null) setViewVisibility(R.id.arrow, View.GONE) else setImageViewBitmap(R.id.arrow, arrow(degrees, state))
            // By day the yellow and the red are too light for a number on white: there the word carries them
            if (state?.color != null && isDark()) setTextColor(R.id.value, state.color.toColorInt())
            // Closed there is little room: only what needs a look has a word
            if (state == null || layout == R.layout.notification_home_small && state.color == null) setViewVisibility(R.id.word, View.GONE)
            else setTextViewText(R.id.word, state.word)
            if (state?.color != null) {
                setInt(R.id.word, "setBackgroundResource", if (state.low) R.drawable.panel_word_low else R.drawable.panel_word_high)
                setTextColor(R.id.word, ON_COLOR.toColorInt())
            }
            if (simple || !prefs.panelActive) setViewVisibility(R.id.active, View.GONE) else setTextViewText(R.id.active, active)
        }
        builder.setCustomContentView(views(R.layout.notification_home_small))
        // The simple one looks the same open and closed
        if (!simple) builder.setCustomBigContentView(views(R.layout.notification_home_big).apply {
            if (prefs.panelBasal) setTextViewText(R.id.basal, content.basal) else setViewVisibility(R.id.basal, View.GONE)
            if (prefs.panelGraph && content.readings.isNotEmpty()) setImageViewBitmap(R.id.graph, graph(content)) else setViewVisibility(R.id.graph, View.GONE)
        })
    }

    /** What the glucose is, in one word, with its colour: the same as on the home page. No colour in the target. */
    private enum class State(val word: String, val color: String?) {

        VERY_LOW("Svært lavt", LOW_COLOR), LOW("Lavt", LOW_COLOR), HIGH("Høyt", HIGH_COLOR), OK("I målet", null);

        val low get() = color == LOW_COLOR

        companion object {

            fun of(value: Double, low: Double, high: Double) = when {
                value < 3.1  -> VERY_LOW
                value < low  -> LOW
                value > high -> HIGH
                else         -> OK
            }
        }
    }

    /**
     * The screen that is always on shows no notification but a live update. A live update cannot have a layout of its own, and
     * the style for a number is the one that shows it large. Not on the lock screen: there the phone did not show it at all,
     * and the layout of the app is seen there as in the panel.
     */
    private fun alwaysOn(builder: NotificationCompat.Builder, value: String, beside: String, active: String, content: Content, late: Boolean) {
        val arrow = content.arrow?.symbol?.takeIf { !late && WebUiRules.degrees(content.arrow) != null }
        val shown = if (late) crossedOut(value) else listOfNotNull(value, arrow).joinToString(" ")
        val style = NotificationCompat.MetricStyle().addMetric(NotificationCompat.Metric(NotificationCompat.Metric.FixedText(shown), if (late) beside else "mmol/L"))
        val more = !prefs.panelSimple && !late
        if (more && prefs.panelChange && beside != "mmol/L") style.addMetric(NotificationCompat.Metric(NotificationCompat.Metric.FixedText(beside), "Endring"))
        if (more && prefs.panelActive) style.addMetric(NotificationCompat.Metric(NotificationCompat.Metric.FixedText("${WebUiText.number(content.iob, 1).replace('-', '−')} E"), "Aktivt insulin"))
        style.setCriticalMetric(0)
        builder.setStyle(style)
        // The title stands above the number, so it must not be the number once more
        builder.setContentTitle("Blodsukker").setContentText(active)
        builder.setShortCriticalText(if (late) "–" else value)
        builder.setRequestPromotedOngoing(true)
    }

    private fun crossedOut(text: String): CharSequence = SpannableString(text).apply { setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    /** The status bar shows only the shape of an icon, so the number is drawn in one colour. */
    private fun number(text: String, crossed: Boolean): Bitmap {
        val size = 96
        val bitmap = createBitmap(size, size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; textSize = 72f }
        paint.textSize *= minOf(1f, size / paint.measureText(text))
        val canvas = Canvas(bitmap)
        canvas.drawText(text, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        if (crossed) canvas.drawRect(0f, size / 2f - 4f, size.toFloat(), size / 2f + 4f, paint)
        return bitmap
    }

    private fun isDark() = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The arrow in its circle, as on the home page: a ring in the target, and filled with the colour outside it. */
    private fun arrow(degrees: Int, state: State?): Bitmap {
        val size = 96
        val bitmap = createBitmap(size, size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val canvas = Canvas(bitmap)
        val ink = (if (state?.color != null) ON_COLOR else ink()).toColorInt()
        if (state?.color != null) canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint.apply { color = state.color.toColorInt() })
        else canvas.drawCircle(size / 2f, size / 2f, size / 2f - 3f, paint.apply { color = ink; style = Paint.Style.STROKE; strokeWidth = 5f })
        canvas.rotate(degrees.toFloat(), size / 2f, size / 2f)
        paint.apply { color = ink; style = Paint.Style.STROKE; strokeWidth = 6f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        canvas.drawPath(Path().apply { moveTo(27f, 48f); lineTo(69f, 48f); moveTo(52f, 31f); lineTo(69f, 48f); lineTo(52f, 65f) }, paint)
        return bitmap
    }

    private fun ink() = if (isDark()) "#F1F4F9" else "#152033"

    private fun graph(content: Content): Bitmap {
        val dark = isDark()
        val width = 960
        val height = 300
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val points = content.readings.map { it.timestamp to it.value * Constants.MGDL_TO_MMOLL }
        val top = max(12.0, points.maxOf { it.second }) + 0.6
        val bottom = minOf(2.6, points.minOf { it.second }) - 0.2
        val right = width - 62f
        val plot = height - 44f
        fun y(value: Double) = (plot * (1 - (value - bottom) / (top - bottom))).toFloat()
        fun x(time: Long) = right - 10f - (content.now - time) / SPAN_MS.toFloat() * (right - 20f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = (if (dark) "#1F9CC2FF" else "#1A2456C7").toColorInt()
        canvas.drawRoundRect(0f, y(content.high), right, y(content.low), 18f, 18f, paint)
        paint.color = (if (dark) "#AAB5C6" else "#536074").toColorInt()
        paint.textSize = 30f
        listOf(content.high, content.low).forEach { canvas.drawText(WebUiText.number(it, 1).removeSuffix(",0"), right + 10f, y(it) + 10f, paint) }
        val ink = ink().toColorInt()
        val clock = Calendar.getInstance().apply { timeInMillis = content.now; set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        paint.textAlign = Paint.Align.CENTER
        while (content.now - clock.timeInMillis < SPAN_MS) {
            // Not under "Nå"
            if (content.now - clock.timeInMillis > SPAN_MS / 9) canvas.drawText("%02d".format(clock.get(Calendar.HOUR_OF_DAY)), x(clock.timeInMillis).coerceAtLeast(20f), height - 8f, paint)
            clock.add(Calendar.HOUR_OF_DAY, -1)
        }
        paint.color = ink
        canvas.drawText("Nå", right - 20f, height - 8f, paint)
        // Each dose hangs on the nearest reading, as on the home page. Without one near it, only its amount is there
        val blue = (if (dark) "#9CC2FF" else "#2456C7").toColorInt()
        val onReading = content.doses.map { dose -> dose to points.minBy { abs(it.first - dose.timestamp) }.takeIf { abs(it.first - dose.timestamp) <= NEAR_MS } }
        val labelTop = plot - 34f
        paint.color = blue
        paint.strokeWidth = 4f
        onReading.forEach { (_, reading) ->
            if (reading == null) return@forEach
            canvas.drawLine(x(reading.first), y(reading.second), x(reading.first), labelTop, paint)
            canvas.drawCircle(x(reading.first), y(reading.second), 14f, paint)
        }
        WebUiRules.together(onReading.map { (dose, reading) -> x(reading?.first ?: dose.timestamp).coerceIn(60f, right - 60f) to dose.amount }, LABEL_WIDTH).forEach { (at, units) ->
            val text = "${WebUiText.number(units, 2).removeSuffix("0")} E"
            val half = paint.measureText(text) / 2 + 16f
            paint.color = blue
            canvas.drawRoundRect(at - half, labelTop, at + half, plot + 4f, 19f, 19f, paint)
            paint.color = (if (dark) "#0B2350" else "#FFFFFF").toColorInt()
            canvas.drawText(text, at, plot - 5f, paint)
        }
        points.forEachIndexed { index, (time, value) ->
            paint.color = (State.of(value, content.low, content.high).color ?: ink()).toColorInt()
            canvas.drawCircle(x(time), y(value), if (index == points.lastIndex) 13f else 7f, paint)
        }
        return bitmap
    }

    companion object {

        const val SPAN_MS = 3 * 3_600_000L
        private const val LABEL_WIDTH = 130f
        private const val NEAR_MS = 8 * 60_000L

        // One yellow and one red, the same by day and by night, and the dark ink on them
        private const val HIGH_COLOR = "#FFCF85"
        private const val LOW_COLOR = "#FF8F87"
        private const val ON_COLOR = "#2A1712"
    }
}
