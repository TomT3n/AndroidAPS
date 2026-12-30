package app.aaps.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.TrendArrow
import app.aaps.webui.WebUiRules
import app.aaps.webui.WebUiText
import kotlin.math.max
import kotlin.math.min

/** What the car and the widget show. All glucose values are mmol/L. [value] is the last reading, also when it is old. */
data class Glance(val value: Double?, val measuredAt: Long?, val arrow: TrendArrow?, val low: Double, val high: Double, val readings: List<GV>, val now: Long) {

    enum class State(val word: String, internal val landscape: Landscape, internal val color: String) {

        VERY_LOW("Svært lavt", Landscape.LOW, "#FF8F87"),
        LOW("Lavt", Landscape.LOW, "#FF8F87"),
        HIGH("Høyt", Landscape.HIGH, "#FFCF85"),
        TARGET("I målet", Landscape.TARGET, "#F2F5FA"),

        /** The last value is some minutes late. It is still shown, but in grey and without its arrow. */
        LATE("Venter på ny verdi", Landscape.NONE, "#A9B4C4"),

        /** Too old to be shown at all. */
        NONE("Ingen ny verdi", Landscape.NONE, "#A9B4C4")
    }

    val state: State
        get() {
            if (value == null || measuredAt == null) return State.NONE
            return when (WebUiRules.age(measuredAt, now)) {
                WebUiRules.Age.OLD   -> State.NONE
                WebUiRules.Age.LATE  -> State.LATE
                WebUiRules.Age.FRESH -> when {
                    value < VERY_LOW -> State.VERY_LOW
                    value < low      -> State.LOW
                    value > high     -> State.HIGH
                    else             -> State.TARGET
                }
            }
        }

    val fresh: Boolean get() = state != State.LATE && state != State.NONE

    val number: String get() = if (state == State.NONE || value == null) "– –" else WebUiText.number(value, 1)

    /** How long ago the last reading was. */
    val since: String
        get() {
            val minutes = measuredAt?.let { ((now - it) / 60_000L).coerceAtLeast(0) } ?: return "Ingen verdier"
            return when {
                minutes < 1   -> "Nå"
                minutes < 120 -> "$minutes min siden"
                else          -> "${minutes / 60} t siden"
            }
        }

    private companion object {

        const val VERY_LOW = 3.1
    }
}

/** Draws a [Glance] on the landscape of the home page. */
object GlucosePicture {

    /** The picture of a song. The car cuts it to its own shape and writes over the lower half, so everything stands in the middle, above that. */
    fun forCar(glance: Glance): Bitmap = draw(glance, 600, 1000, RectF(44f, 205f, 556f, 600f), glance.state.word, graph = true)

    /** @param beside stands next to the word. A widget is not drawn when the app does not run, so it says the time of the reading and not its age. */
    fun forWidget(glance: Glance, width: Int, height: Int, beside: String?, graph: Boolean): Bitmap {
        val edge = min(width, height) * if (graph) .08f else .12f
        return draw(glance, width, height, RectF(edge, edge, width - edge, height - edge), listOfNotNull(glance.state.word, beside).joinToString("  "), graph)
    }

    private fun draw(glance: Glance, width: Int, height: Int, box: RectF, line: String, graph: Boolean): Bitmap {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val state = glance.state
        state.landscape.drawOn(canvas, bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val color = state.color.toColorInt()
        val degrees = WebUiRules.degrees(glance.arrow).takeIf { glance.fresh }

        // The number, as large as the box lets it be
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.color = color
        paint.letterSpacing = -.03f
        paint.textSize = 100f
        val room = box.width() * if (degrees == null) 1f else .7f
        paint.textSize = min(box.height() * (if (graph) .46f else .68f), 100f * room / paint.measureText(glance.number))
        val size = paint.textSize
        val baseline = box.top + size * .74f
        canvas.drawText(glance.number, box.left - size * .04f, baseline, paint)

        if (degrees != null) arrow(canvas, box.right, box.top + size * .37f, size * .27f, degrees, state)

        paint.letterSpacing = 0f
        paint.textSize = size * .24f
        paint.textSize *= min(1f, box.width() / paint.measureText(line))
        val under = baseline + size * .19f + paint.textSize
        canvas.drawText(line, box.left, under, paint)

        if (graph) graph(canvas, glance, RectF(0f, under + size * .16f, width.toFloat(), box.bottom), size)
        return bitmap
    }

    /** In a ring in the target, and filled with the colour outside it, as on the home page. [right] is the right side of the ring. */
    private fun arrow(canvas: Canvas, right: Float, y: Float, radius: Float, degrees: Int, state: Glance.State) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val x = right - radius
        val filled = state != Glance.State.TARGET
        paint.color = state.color.toColorInt()
        if (filled) canvas.drawCircle(x, y, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = radius * .1f
        if (!filled) canvas.drawCircle(x, y, radius - paint.strokeWidth / 2, paint)
        if (filled) paint.color = ON_COLOR.toColorInt()
        paint.strokeWidth = radius * .14f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.save()
        canvas.rotate(degrees.toFloat(), x, y)
        canvas.drawPath(Path().apply {
            moveTo(x - radius * .42f, y)
            lineTo(x + radius * .42f, y)
            moveTo(x + radius * .08f, y - radius * .34f)
            lineTo(x + radius * .42f, y)
            lineTo(x + radius * .08f, y + radius * .34f)
        }, paint)
        canvas.restore()
    }

    private fun graph(canvas: Canvas, glance: Glance, area: RectF, size: Float) {
        val points = glance.readings.map { it.timestamp to it.value * Constants.MGDL_TO_MMOLL }.filter { glance.now - it.first in 0..SPAN_MS }
        if (points.isEmpty() || area.height() < size * .2f) return
        val top = max(12.0, points.maxOf { it.second }) + .6
        val bottom = min(2.8, points.minOf { it.second }) - .4
        fun y(value: Double) = (area.bottom - area.height() * (value - bottom) / (top - bottom)).toFloat()
        val edge = size * .1f
        fun x(time: Long) = area.right - edge * 1.6f - (glance.now - time) / SPAN_MS.toFloat() * (area.width() - edge * 2.6f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = TARGET_BAND.toColorInt()
        canvas.drawRect(area.left, y(glance.high), area.right, y(glance.low), paint)
        points.forEachIndexed { index, (time, value) ->
            paint.color = when {
                !glance.fresh        -> glance.state.color.toColorInt()
                value < glance.low   -> Glance.State.LOW.color.toColorInt()
                value > glance.high  -> Glance.State.HIGH.color.toColorInt()
                else                 -> Glance.State.TARGET.color.toColorInt()
            }
            canvas.drawCircle(x(time), y(value), size * if (index == points.lastIndex) .06f else .03f, paint)
        }
    }

    private const val SPAN_MS = 3 * 3_600_000L
    private const val ON_COLOR = "#1D2331"
    private const val TARGET_BAND = "#229DBDFF"
}
