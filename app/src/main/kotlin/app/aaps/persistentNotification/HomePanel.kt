package app.aaps.persistentNotification

import android.app.Notification
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import app.aaps.R
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GV
import app.aaps.webui.WebUiPrefs
import app.aaps.webui.WebUiRules
import app.aaps.webui.WebUiText
import kotlin.math.max
import kotlin.math.roundToInt

/** The one notification of the app: the glucose, what is active, and a graph when it is opened. */
class HomePanel(private val context: Context, private val prefs: WebUiPrefs) {

    /** All glucose values are mmol/L. [value] is null when the last reading is too old. [measuredAt] is the time of that reading, [cob] is null when it is not known. */
    class Content(val value: Double?, val measuredAt: Long?, val arrow: String?, val change: Double?, val iob: Double, val cob: Double?, val basal: String, val readings: List<GV>, val low: Double, val high: Double, val now: Long)

    fun show(builder: NotificationCompat.Builder, content: Content) {
        val value = content.value?.let { WebUiText.number(it, 1) } ?: "–"
        val late = content.measuredAt?.let { WebUiRules.age(it, content.now) } != WebUiRules.Age.FRESH
        val change = content.change?.takeIf { !late }?.let { (if (it >= 0.05) "+" else "") + WebUiText.number(it, 1).replace("-0,0", "0,0").replace('-', '−') }
        val minutes = content.measuredAt?.let { (content.now - it) / 60_000L }
        val beside = when {
            minutes == null       -> "Ingen verdier"
            content.value == null -> if (minutes < 120) "Mangler verdi i $minutes min" else "Mangler verdi i ${minutes / 60} t"
            late                  -> "for $minutes min siden"
            else                  -> listOfNotNull(content.arrow, change).joinToString(" ").ifEmpty { "mmol/L" }
        }
        val active = listOfNotNull("${WebUiText.number(content.iob, 1).replace('-', '−')} E", content.cob?.let { "${it.roundToInt()} g" }).joinToString("  ·  ")
        // The texts for a watch, a car and the reader for the blind
        builder.setContentTitle("$value $beside").setContentText(active).setSubText(null)
        builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.value, value)
            setTextViewText(R.id.change, beside)
            setTextViewText(R.id.value_late, value)
            setViewVisibility(R.id.value, if (late) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.value_late, if (late) View.VISIBLE else View.GONE)
            setTextViewText(R.id.active, active)
        }
        builder.setCustomContentView(views(R.layout.notification_home_small))
        builder.setCustomBigContentView(views(R.layout.notification_home_big).apply {
            setTextViewText(R.id.basal, content.basal)
            if (prefs.panelGraph && content.readings.isNotEmpty()) setImageViewBitmap(R.id.graph, graph(content)) else setViewVisibility(R.id.graph, View.GONE)
        })
        builder.setVisibility(if (prefs.panelOnLockScreen) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_SECRET)
        if (prefs.panelNumber && content.value != null) builder.setSmallIcon(IconCompat.createWithBitmap(number(value)))
    }

    /** The status bar shows only the shape of an icon, so the number is drawn in one colour. */
    private fun number(text: String): Bitmap {
        val size = 96
        val bitmap = createBitmap(size, size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; textSize = 72f }
        paint.textSize *= minOf(1f, size / paint.measureText(text))
        Canvas(bitmap).drawText(text, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        return bitmap
    }

    private fun graph(content: Content): Bitmap {
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val width = 960
        val height = 300
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val points = content.readings.map { it.timestamp to it.value * Constants.MGDL_TO_MMOLL }
        val top = max(12.0, points.maxOf { it.second }) + 0.6
        val bottom = minOf(2.6, points.minOf { it.second }) - 0.2
        val right = width - 62f
        fun y(value: Double) = (height * (1 - (value - bottom) / (top - bottom))).toFloat()
        fun x(time: Long) = right - 10f - (content.now - time) / SPAN_MS.toFloat() * (right - 20f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.parseColor(if (dark) "#18283A" else "#E6F0FB")
        canvas.drawRoundRect(0f, y(content.high), right, y(content.low), 18f, 18f, paint)
        paint.color = Color.parseColor(if (dark) "#A3AFBB" else "#56616D")
        paint.textSize = 30f
        listOf(content.high, content.low).forEach { canvas.drawText(WebUiText.number(it, 1).removeSuffix(",0"), right + 10f, y(it) + 10f, paint) }
        points.forEachIndexed { index, (time, value) ->
            paint.color = Color.parseColor(
                when {
                    value < content.low  -> if (dark) "#FF7B72" else "#C62828"
                    value > content.high -> if (dark) "#F2B457" else "#B45309"
                    else                 -> if (dark) "#8ABDF2" else "#0B5FB8"
                }
            )
            canvas.drawCircle(x(time), y(value), if (index == points.lastIndex) 13f else 7f, paint)
        }
        return bitmap
    }

    companion object {

        const val SPAN_MS = 3 * 3_600_000L
    }
}
