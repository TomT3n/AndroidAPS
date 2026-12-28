package app.aaps.ui.compose.overview.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.aaps.core.interfaces.overview.graph.BgDataPoint
import app.aaps.core.interfaces.overview.graph.BgType
import app.aaps.core.interfaces.overview.graph.BolusGraphPoint
import app.aaps.core.interfaces.overview.graph.BolusType
import app.aaps.core.ui.compose.LocalDateUtil
import app.aaps.core.ui.compose.LocalDecimalFormatter
import app.aaps.ui.compose.overview.graphs.ChartConfig
import app.aaps.ui.compose.overview.toColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The glucose of the last [hours] hours with the target range as a calm band, one line of the prediction and the
 * boluses. A finger on it marks the nearest reading ([onSelect]), and the mark is gone when the finger is.
 *
 * It has no spoken text: the value above it gives the reading and the trend, and "Details" has the full graphs.
 */
@Composable
internal fun HomeGlucoseGraph(
    readings: List<BgDataPoint>,
    predictions: List<BgDataPoint>,
    boluses: List<BolusGraphPoint>,
    limits: ChartConfig,
    now: Long,
    hours: Int,
    selected: BgDataPoint?,
    onSelect: (BgDataPoint?) -> Unit,
    modifier: Modifier = Modifier
) {
    val dateUtil = LocalDateUtil.current
    val formatter = LocalDecimalFormatter.current
    val from = now - hours * HOUR_MS
    val shown = remember(readings, now, hours) { readings.filter { it.timestamp in from..now }.sortedBy { it.timestamp } }
    val future = remember(predictions, now, hours) { if (hours <= FUTURE_MAX_HOURS) homePrediction(predictions, now) else emptyList() }
    val until = if (future.isEmpty()) now else now + FUTURE_MS
    val meals = remember(boluses, now, hours) { boluses.filter { it.isValid && it.bolusType == BolusType.NORMAL && it.timestamp in from..now } }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val band = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    val line = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val background = MaterialTheme.colorScheme.background
    val colors = shown.map { it.range.toColor() }
    val futureColors = future.map { it.range.toColor() }
    val selectedColor = selected?.range?.toColor()
    val high = textMeasurer.measure(formatter.to1Decimal(limits.highMark).trimZero(), labelStyle)
    val low = textMeasurer.measure(formatter.to1Decimal(limits.lowMark).trimZero(), labelStyle)
    // Whole hours only, so the labels stay in place while the graph moves
    val step = max(1, hours / 4)
    val hourLabels = remember(now, hours) { ((from / HOUR_MS + 1)..(now / HOUR_MS)).filter { it % step == 0L }.map { it * HOUR_MS } }
        .map { it to textMeasurer.measure(dateUtil.timeString(it), labelStyle) }
    val bolusLabels = if (hours <= BOLUS_LABEL_MAX_HOURS) meals.map { textMeasurer.measure(it.label, labelStyle) } else emptyList()
    val currentShown by rememberUpdatedState(shown)
    val currentRange by rememberUpdatedState(from to until)
    val select by rememberUpdatedState(onSelect)

    // The time goes from left to right in every language, as in the full graphs
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val labelWidth = LABEL_WIDTH.toPx()
                    fun mark(x: Float) {
                        val (start, end) = currentRange
                        val time = start + ((end - start) * (x / (size.width - labelWidth))).toLong()
                        select(nearestReading(currentShown, time))
                    }

                    val down = awaitFirstDown(requireUnconsumed = false)
                    var marking = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val moved = change.position - down.position
                        // Down is the refresh of the whole screen, sideways is the mark. The first clear move decides
                        if (!marking) {
                            if (change.isConsumed || abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x)) break
                            if (abs(moved.x) > viewConfiguration.touchSlop || change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) marking = true
                        }
                        if (marking) {
                            change.consume()
                            mark(change.position.x)
                        }
                    }
                    if (marking) select(null)
                }
            }
    ) {
        val gap = 8.dp.toPx()
        val plotWidth = size.width - LABEL_WIDTH.toPx()
        val plotHeight = size.height - low.size.height - gap - BOLUS_ROOM.toPx()
        // While the layout moves there can be almost no room for a moment
        if (plotHeight < 24.dp.toPx() || plotWidth < 80.dp.toPx()) return@Canvas
        val (bottom, top) = verticalRange(shown.map { it.value } + future.map { it.value }, limits)
        fun x(time: Long) = plotWidth * (time - from) / (until - from).toFloat()
        fun y(value: Double) = (plotHeight * (1 - (value - bottom) / (top - bottom))).toFloat()

        val bandTop = y(limits.highMark)
        val bandBottom = y(limits.lowMark)
        // It starts outside the screen, so only the right corners are round
        drawRoundRect(band, Offset(-20.dp.toPx(), bandTop), Size(plotWidth + 20.dp.toPx(), bandBottom - bandTop), CornerRadius(10.dp.toPx()))
        drawText(high, topLeft = Offset(plotWidth + gap, bandTop - high.size.height / 2f))
        drawText(low, topLeft = Offset(plotWidth + gap, bandBottom - low.size.height / 2f))

        hourLabels.forEach { (time, label) ->
            val left = x(time) - label.size.width / 2f
            // A label that does not fit is left out. It is never cut
            if (left >= gap && left + label.size.width <= plotWidth) drawText(label, topLeft = Offset(left, size.height - label.size.height))
        }

        if (future.isNotEmpty()) drawLine(line, Offset(x(now), 0f), Offset(x(now), plotHeight), 1.dp.toPx())

        meals.forEachIndexed { index, bolus ->
            val center = x(bolus.timestamp)
            val tip = plotHeight + BOLUS_ROOM.toPx() - 4.dp.toPx()
            val half = 4.dp.toPx()
            drawPath(Path().apply { moveTo(center, tip); lineTo(center - half, tip - half * 1.4f); lineTo(center + half, tip - half * 1.4f); close() }, ink)
            bolusLabels.getOrNull(index)?.let { label ->
                drawText(label, topLeft = Offset((center - label.size.width / 2f).coerceIn(gap, plotWidth - label.size.width), tip - half * 1.4f - label.size.height))
            }
        }

        val radius = (if (hours <= 6) 2.6.dp else 1.8.dp).toPx()
        fun at(point: BgDataPoint) = Offset(x(point.timestamp).coerceIn(radius, plotWidth), y(point.value).coerceIn(radius, plotHeight))
        future.forEachIndexed { index, point -> drawCircle(futureColors[index], radius * 0.8f, at(point), style = Stroke(1.2.dp.toPx())) }
        shown.forEachIndexed { index, point -> drawCircle(colors[index], radius, at(point)) }

        val marked = selected ?: shown.lastOrNull()
        if (marked != null) {
            val center = at(marked)
            if (selected != null) drawLine(ink, Offset(center.x, 0f), Offset(center.x, plotHeight), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
            drawCircle(background, 6.dp.toPx(), center)
            drawCircle(selectedColor ?: colors.last(), 6.dp.toPx(), center, style = Stroke(3.dp.toPx()))
        }
    }
}

/** The reading nearest to [time], or null when there is none. The list is in the order of time. */
internal fun nearestReading(readings: List<BgDataPoint>, time: Long): BgDataPoint? = readings.minByOrNull { abs(it.timestamp - time) }

/**
 * One line of the prediction for the next hour. The loop gives up to four. With carbs on board the one with carbs is
 * nearest to what happens, then the one with unannounced meals, then the one with insulin only.
 */
internal fun homePrediction(predictions: List<BgDataPoint>, now: Long): List<BgDataPoint> {
    val soon = predictions.filter { it.timestamp > now && it.timestamp <= now + FUTURE_MS }
    val type = listOf(BgType.COB_PREDICTION, BgType.UAM_PREDICTION, BgType.IOB_PREDICTION).firstOrNull { type -> soon.any { it.type == type } } ?: return emptyList()
    return soon.filter { it.type == type }.sortedBy { it.timestamp }
}

/** "10,0" and "10.0" say no more than "10". A limit such as "3,9" keeps its decimal. */
private fun String.trimZero(): String = if (length > 2 && last() == '0' && !this[length - 2].isDigit()) dropLast(2) else this

/** The range always holds the limits with some room, and each reading. */
internal fun verticalRange(values: List<Double>, limits: ChartConfig): Pair<Double, Double> {
    val room = (limits.highMark - limits.lowMark) * 0.25
    val bottom = min(limits.lowMark, values.minOrNull() ?: limits.lowMark) - room
    val top = max(limits.highMark, values.maxOrNull() ?: limits.highMark) + room
    return bottom to top
}

private const val HOUR_MS = 3_600_000L
private const val FUTURE_MS = HOUR_MS
private const val FUTURE_MAX_HOURS = 6
private const val BOLUS_LABEL_MAX_HOURS = 6
private val LABEL_WIDTH = 40.dp
private val BOLUS_ROOM = 30.dp
