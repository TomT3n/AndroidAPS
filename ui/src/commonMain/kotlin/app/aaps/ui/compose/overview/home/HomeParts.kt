package app.aaps.ui.compose.overview.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.interfaces.InterfacesStrings
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsTheme
import app.aaps.core.ui.compose.stringResource
import app.aaps.ui.compose.overview.toArcIndicator

/** The trend as an arrow in a circle. A fast change has two arrows. Without a trend nothing is drawn. */
@Composable
internal fun HomeTrend(trend: TrendArrow?, color: Color) {
    val indicator = trend?.toArcIndicator() ?: return
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(TREND_SIZE).background(color.copy(alpha = 0.12f), CircleShape)) {
        Canvas(modifier = Modifier.size(TREND_SIZE)) {
            rotate(indicator.centerAngle) {
                if (indicator.fast) {
                    drawArrow(color, shift = -size.height * 0.13f)
                    drawArrow(color, shift = size.height * 0.13f)
                } else drawArrow(color, shift = 0f)
            }
        }
    }
}

/** An arrow that points to the right, [shift] pixels below the middle. */
private fun DrawScope.drawArrow(color: Color, shift: Float) {
    val y = center.y + shift
    val start = size.width * 0.28f
    val end = size.width * 0.72f
    val head = size.width * 0.14f
    val stroke = size.width * 0.055f
    drawLine(color, Offset(start, y), Offset(end, y), stroke, StrokeCap.Round)
    drawLine(color, Offset(end - head, y - head), Offset(end, y), stroke, StrokeCap.Round)
    drawLine(color, Offset(end - head, y + head), Offset(end, y), stroke, StrokeCap.Round)
}

@Composable
internal fun PumpContact.color(): Color = when (this) {
    PumpContact.FRESH -> AapsTheme.generalColors.statusNormal
    PumpContact.LATE  -> AapsTheme.generalColors.statusWarning
    PumpContact.LOST,
    PumpContact.NONE  -> AapsTheme.generalColors.statusCritical
}

/** "Connected: 2m ago" while the contact is fresh, else "Last connection: 43m ago". */
@Composable
internal fun contactText(contact: PumpContact, lastContact: Long, now: Long): String {
    if (contact == PumpContact.NONE) return stringResource(CoreUiStrings.disconnected)
    val minutes = ((now - lastContact) / 60_000L).coerceAtLeast(0L).toInt()
    val age =
        if (minutes < MINUTES_UNTIL_HOURS) stringResource(InterfacesStrings.minago, minutes)
        else stringResource(InterfacesStrings.hoursago, minutes / 60.0)
    val label = stringResource(if (contact == PumpContact.FRESH) InterfacesStrings.connected else CoreUiStrings.last_connection_label)
    return stringResource(InterfacesStrings.confirmation_line, label, age)
}

private const val MINUTES_UNTIL_HOURS = 120
private val TREND_SIZE = 56.dp
