package app.aaps.ui.activities

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.preference.SyncBadge
import app.aaps.core.ui.compose.stringResource
import app.aaps.ui.UiStrings

/** The sizes of the home page: its cards, its large button and its small ones. */
private val CARD_RADIUS = 36.dp
private val BUTTON_HEIGHT = 64.dp
private val CHIP_HEIGHT = 54.dp

/** Not in sp: the number is large already, and must not be cut when the user has a large font. */
private val NUMBER_HEIGHT = 100.dp

/**
 * The alarm screen, for every alarm. The sky and one colour say at a glance what it is about, the glucose stands large when the
 * alarm is about it, and the answers are at the bottom where the thumb is. The design is the user's choice of 2026-12-30: the
 * look of the home page.
 *
 * Two answers, and each closes the screen in one tap (decided 2026-12-17): Dismiss, the alarm goes away, a BG alarm on every
 * paired phone; and Snooze, one button per length, quiet on this phone for that long. A fault that lasts has no Dismiss.
 * "Pause all BG alarms" was here until 2026-12-29. The user found it one answer too many, and the alert settings have it.
 *
 * Only answers to this alarm, nothing that changes a setting (decided 2026-11-27).
 *
 * It owns no audio. Every alarm is a card in the notification list and that list is the only sound owner, so this
 * screen is a view of the ringing card.
 */
@Composable
fun ErrorScreen(
    title: String,
    status: String,
    icon: ImageVector = Icons.Filled.Warning,
    tone: AlarmTone = AlarmTone.LOW,
    /** The glucose the alarm is about. Null: the icon is there in its place. */
    glucose: AlarmGlucose? = null,
    /** Dismiss: the alarm goes away. Null: no such button, for a fault that lasts. */
    onDismiss: (() -> Unit)? = null,
    /** Dismiss is for every paired phone: its button has the phone badge. */
    dismissesEverywhere: Boolean = false,
    /** What deals with the cause, for example "clear the alarm on the patch": the main button. Null: no such button. */
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    /**
     * The step runs: its button cannot be pressed, and a small ring in front of its label shows that work is going
     * on. A pump takes some seconds for a step.
     */
    actionRunning: Boolean = false,
    /**
     * The lengths its silence may have, in minutes: one button each, and one tap silences for that long and closes
     * ([onSilenceFor]). Empty for an alarm whose own action is already the delay - the "time to eat" timer, where
     * "+5 min" moves the timer instead.
     */
    silenceLengths: List<Int> = emptyList(),
    onSilenceFor: (minutes: Int) -> Unit = {}
) {
    val look = alarmLook(tone)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(enabled = false) { }
            .background(look.sky)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        // As high as the screen, and it scrolls when a large font needs more: no answer may be out of reach
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.size(1.dp))
            What(title, status, icon, glucose, look)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (silenceLengths.size == 1) {
                    val minutes = silenceLengths.first()
                    WideButton(look, filled = actionLabel == null && onDismiss == null, onClick = { onSilenceFor(minutes) }) {
                        ButtonText(stringResource(CoreUiStrings.alarm_silence_for, durationText(minutes)))
                    }
                } else if (silenceLengths.isNotEmpty()) {
                    Text(stringResource(CoreUiStrings.alarm_silence_for_label), fontSize = 15.sp, color = look.dim)
                    Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium), modifier = Modifier.fillMaxWidth()) {
                        silenceLengths.forEach { minutes ->
                            // Not cut on a phone 360 dp wide (2026-12-17): with a large font the text goes on in a second line
                            Button(
                                onClick = { onSilenceFor(minutes) },
                                colors = look.quietColors(),
                                shape = CircleShape,
                                contentPadding = PaddingValues(AapsSpacing.medium),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = CHIP_HEIGHT)
                            ) { ButtonText(durationText(minutes)) }
                        }
                    }
                }

                if (onDismiss != null) WideButton(look, filled = actionLabel == null, onClick = onDismiss) {
                    ButtonText(stringResource(CoreUiStrings.dismiss))
                    EveryPhoneBadge(dismissesEverywhere)
                }

                // The button that acts on the cause, not only on the sound
                if (actionLabel != null) WideButton(look, filled = true, enabled = !actionRunning, onClick = onAction) {
                    if (actionRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(AapsSpacing.smallIconSize),
                            strokeWidth = AapsSpacing.extraSmall,
                            color = LocalContentColor.current
                        )
                        Spacer(modifier = Modifier.width(AapsSpacing.medium))
                    }
                    ButtonText(actionLabel)
                }
            }
        }
    }
}

/** What rings: the glucose or an icon, its name, and why. */
@Composable
private fun What(title: String, status: String, icon: ImageVector, glucose: AlarmGlucose?, look: AlarmLook) = Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(14.dp),
    modifier = Modifier.padding(vertical = 20.dp)
) {
    if (glucose == null) Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(76.dp)
            .background(look.accent, CircleShape)
    ) { Icon(icon, contentDescription = null, tint = look.onAccent, modifier = Modifier.size(36.dp)) }
    val shape = RoundedCornerShape(CARD_RADIUS)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(look.card, shape)
            .border(1.dp, look.cardEdge, shape)
            .padding(horizontal = 20.dp, vertical = 26.dp)
    ) {
        if (glucose != null) {
            val size = with(LocalDensity.current) { NUMBER_HEIGHT.toSp() }
            Text(
                glucose.text, fontSize = size, lineHeight = size, fontWeight = FontWeight.Medium, color = look.accent, maxLines = 1, softWrap = false,
                textDecoration = if (glucose.old) TextDecoration.LineThrough else null
            )
            Text(glucose.unit, fontSize = 16.sp, color = look.dim)
        }
        Text(title, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = look.ink)
        if (status.isNotEmpty()) Text(status, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, color = look.dim)
    }
}

@Composable
private fun AlarmLook.quietColors(): ButtonColors = ButtonDefaults.buttonColors(containerColor = quiet, contentColor = ink)

@Composable
private fun ButtonText(text: String) = Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)

@Composable
private fun WideButton(look: AlarmLook, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) = Button(
    onClick = onClick,
    enabled = enabled,
    colors = if (filled) ButtonDefaults.buttonColors(containerColor = look.main, contentColor = look.onMain) else look.quietColors(),
    shape = RoundedCornerShape(BUTTON_HEIGHT / 2),
    modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = BUTTON_HEIGHT)
) { content() }

/**
 * The phone badge after the label of a button that acts on every paired phone, as the settings have it after the name of one
 * that is shared (the user's idea, 2026-12-17). Dismiss is for every phone only on a BG alarm, so the button says which it is.
 */
@Composable
internal fun EveryPhoneBadge(visible: Boolean) =
    SyncBadge(visible, Modifier.padding(start = AapsSpacing.medium), description = UiStrings.alarm_button_every_phone, tint = LocalContentColor.current)

/** A length of a silence or a pause as the user reads it: "15 min", or "2 h" from a full hour on. */
@Composable
internal fun durationText(minutes: Int): String =
    if (minutes >= 60 && minutes % 60 == 0) stringResource(CoreUiStrings.format_hours_only, minutes / 60)
    else stringResource(CoreUiStrings.format_mins, minutes)
