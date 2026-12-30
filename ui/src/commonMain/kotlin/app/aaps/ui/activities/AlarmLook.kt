package app.aaps.ui.activities

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** What an alarm is about, for the sky behind it and its one colour. */
enum class AlarmTone { LOW, HIGH, NO_VALUE }

/** The glucose on the alarm screen. [withUnit]: as the text of an alarm writes it. [old]: there is no newer one, so it is crossed out. */
@Immutable
class AlarmGlucose(val text: String, val unit: String, val withUnit: String, val old: Boolean = false)

/**
 * The colours of the alarm screen: the same sky, yellow and red as the home page has in `himmel.css`. The yellow and the red are
 * the same by day and by night.
 */
@Immutable
internal class AlarmLook(
    val sky: Brush, val accent: Color, val onAccent: Color, val ink: Color, val dim: Color, val card: Brush, val cardEdge: Color,
    val quiet: Color, val main: Color, val onMain: Color
)

@Composable
internal fun alarmLook(tone: AlarmTone): AlarmLook {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ground = if (dark) Color(0xFF1D2331) else Color(0xFFF3F4F6)
    val ink = if (dark) Color(0xFFF1F4F9) else Color(0xFF152033)
    val sky = when (tone) {
        AlarmTone.LOW      ->
            if (dark) arrayOf(0f to Color(0xFF3B1F36), 0.23f to Color(0xFF6A2438), 0.45f to Color(0xFFA8353C), 0.55f to Color(0xFF8E2D38), 0.78f to ground)
            else arrayOf(0f to Color(0xFFE4736C), 0.25f to Color(0xFFEE938B), 0.48f to Color(0xFFF8C6C0), 0.78f to ground)

        AlarmTone.HIGH     ->
            if (dark) arrayOf(0f to Color(0xFF24374F), 0.23f to Color(0xFF45486A), 0.39f to Color(0xFF7C6374), 0.5f to Color(0xFFC9A07D), 0.6f to Color(0xFF6E5A66), 0.78f to ground)
            else arrayOf(0f to Color(0xFF8DB9E4), 0.17f to Color(0xFFCFD2E2), 0.33f to Color(0xFFFBDCB2), 0.47f to Color(0xFFFFC772), 0.62f to Color(0xFFFDE7C8), 0.78f to ground)

        AlarmTone.NO_VALUE ->
            if (dark) arrayOf(0f to Color(0xFF39424F), 0.35f to Color(0xFF333B48), 0.59f to Color(0xFF272E3A), 0.78f to ground)
            else arrayOf(0f to Color(0xFFA3ADB9), 0.31f to Color(0xFFC0C7D0), 0.55f to Color(0xFFDEE2E7), 0.78f to ground)
    }
    val card = when {
        dark && tone == AlarmTone.LOW -> listOf(Color(0x9E683A50), Color(0x9E421424))
        dark                          -> listOf(Color(0x66788498), Color(0x42465064))
        else                          -> listOf(Color(0xB3FFFFFF), Color(0x73FFFFFF))
    }
    return AlarmLook(
        sky = Brush.verticalGradient(*sky),
        accent = when (tone) {
            AlarmTone.LOW      -> Color(0xFFFF8F87)
            AlarmTone.HIGH     -> Color(0xFFFFCF85)
            AlarmTone.NO_VALUE -> if (dark) Color(0xFFAAB5C6) else Color(0xFF536074)
        },
        onAccent = if (tone == AlarmTone.NO_VALUE && !dark) Color.White else Color(0xFF2A1712),
        ink = ink,
        dim = ink.copy(alpha = 0.82f),
        card = Brush.verticalGradient(card),
        cardEdge = Color.White.copy(alpha = if (dark) 0.14f else 0.6f),
        quiet = if (dark) Color(0xFF343D50) else Color.White,
        main = if (dark) Color(0xFFF3F6FB) else Color(0xFF152033),
        onMain = if (dark) Color(0xFF152033) else Color.White
    )
}
