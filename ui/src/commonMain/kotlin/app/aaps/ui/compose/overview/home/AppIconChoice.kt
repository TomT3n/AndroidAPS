package app.aaps.ui.compose.overview.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aaps.core.interfaces.ui.AppIcon
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.metroViewModel
import app.aaps.core.ui.compose.stringResource
import app.aaps.ui.UiStrings

/** The icons of the app to choose from. The colours are the ones of the icons, so they are not from the theme. */
@Composable
internal fun AppIconChoice(viewModel: AppIconViewModel = metroViewModel()) {
    val current by viewModel.icon.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.extraLarge), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = AapsSpacing.medium, bottom = 20.dp)) {
        AppIcon.entries.forEach { icon ->
            val name = stringResource(
                when (icon) {
                    AppIcon.NIGHT_CURVE -> UiStrings.home_icon_night_curve
                    AppIcon.DROP        -> UiStrings.home_icon_drop
                    AppIcon.WAVE        -> UiStrings.home_icon_wave
                }
            )
            Surface(
                selected = icon == current,
                onClick = { viewModel.choose(icon) },
                shape = RoundedCornerShape(20.dp),
                border = if (icon == current) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.semantics { contentDescription = name }
            ) {
                Canvas(modifier = Modifier.size(68.dp)) { scale(size.width / ICON_UNITS, Offset.Zero) { drawAppIcon(icon) } }
            }
        }
    }
}

/** Draws the icon in a square of 108 units. The launcher has the same drawings in `res/drawable/ic_app_*.xml`. */
private fun DrawScope.drawAppIcon(icon: AppIcon) {
    val all = Size(ICON_UNITS, ICON_UNITS)
    when (icon) {
        AppIcon.NIGHT_CURVE -> {
            drawRect(night, size = all)
            drawRect(light.copy(alpha = 0.16f), Offset(0f, 40f), Size(ICON_UNITS, 32f))
            listOf(24f to 70f, 34f to 62f, 43f to 50f, 54f to 43f, 65f to 48f).forEach { (x, y) -> drawCircle(light, 4.6f, Offset(x, y)) }
            drawCircle(Color.White, 9f, Offset(81f, 60f), style = Stroke(5.5f))
        }

        AppIcon.DROP        -> {
            drawRect(blue, size = all)
            drawPath(PathParser().parsePathString("M54 20C54 20 81 49 81 67a27 27 0 0 1-54 0C27 49 54 20 54 20z").toPath(), Color.White)
            drawPath(PathParser().parsePathString("M27 68c9-9 18-9 27 0s18 9 27 0").toPath(), blue, style = Stroke(6.5f))
        }

        AppIcon.WAVE        -> {
            drawRect(night, size = all)
            drawPath(PathParser().parsePathString("M0 66c18-22 36-22 54 0s36 22 54 0v42H0z").toPath(), blue)
            drawPath(PathParser().parsePathString("M0 66c18-22 36-22 54 0s36 22 54 0").toPath(), light, style = Stroke(5f, cap = StrokeCap.Butt))
            drawCircle(Color.White, 9f, Offset(54f, 36f))
        }
    }
}

private const val ICON_UNITS = 108f
private val night = Color(0xFF0E1B2E)
private val blue = Color(0xFF0B5CB8)
private val light = Color(0xFF8CC1FF)
