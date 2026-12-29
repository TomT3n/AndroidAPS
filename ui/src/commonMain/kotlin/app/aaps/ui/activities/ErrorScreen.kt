package app.aaps.ui.activities

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.AapsTheme
import app.aaps.core.ui.compose.preference.SyncBadge
import app.aaps.core.ui.compose.stringResource
import app.aaps.ui.UiStrings

/** The sizes of the home page: its cards, its large button and its small ones. */
private val CARD_RADIUS = 28.dp
private val BUTTON_HEIGHT = 60.dp
private val CHIP_HEIGHT = 48.dp

/**
 * The alarm screen: one card over a scrim, for every alarm. An icon and the title say what it is, the text says why, and the
 * buttons are the answers. The design is the user's choice of 2026-12-29: the look of the home page, one filled button for
 * the first thing to do, and quiet ones for the rest.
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
    /** Red for an alarm. False: amber, for what can wait a little. */
    urgent: Boolean = true,
    /** Dismiss: the alarm goes away. Null: no such button, for a fault that lasts. */
    onDismiss: (() -> Unit)? = null,
    /** Dismiss is for every paired phone: its button has the phone badge. */
    dismissesEverywhere: Boolean = false,
    /** What deals with the cause, for example "clear the alarm on the patch", shown first. Null: no such button. */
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
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(enabled = false) { }
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(CARD_RADIUS),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            // It scrolls when a large font needs more than the screen: no answer may be out of reach
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val tint = if (urgent) MaterialTheme.colorScheme.error else AapsTheme.generalColors.statusWarning
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .background(if (urgent) MaterialTheme.colorScheme.errorContainer else tint.copy(alpha = 0.16f), CircleShape)
                    ) {
                        Icon(icon, contentDescription = null, tint = if (urgent) MaterialTheme.colorScheme.onErrorContainer else tint, modifier = Modifier.size(26.dp))
                    }
                    Text(title, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }

                if (status.isNotEmpty()) Text(status, fontSize = 16.sp, lineHeight = 23.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Spacer(Modifier.size(2.dp))

                // The button that acts on the cause, not only on the sound
                if (actionLabel != null) WideButton(filled = true, enabled = !actionRunning, onClick = onAction) {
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

                if (onDismiss != null) WideButton(filled = actionLabel == null, onClick = onDismiss) {
                    ButtonText(stringResource(CoreUiStrings.dismiss))
                    EveryPhoneBadge(dismissesEverywhere)
                }

                if (silenceLengths.size == 1) {
                    val minutes = silenceLengths.first()
                    WideButton(filled = actionLabel == null && onDismiss == null, onClick = { onSilenceFor(minutes) }) {
                        ButtonText(stringResource(CoreUiStrings.alarm_silence_for, durationText(minutes)))
                    }
                } else if (silenceLengths.isNotEmpty()) {
                    Text(
                        text = stringResource(CoreUiStrings.alarm_silence_for_label),
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium), modifier = Modifier.fillMaxWidth()) {
                        silenceLengths.forEach { minutes ->
                            // Not cut on a phone 360 dp wide (2026-12-17): with a large font the text goes on in a second line
                            Button(
                                onClick = { onSilenceFor(minutes) },
                                colors = quietColors(),
                                shape = CircleShape,
                                contentPadding = PaddingValues(AapsSpacing.medium),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = CHIP_HEIGHT)
                            ) { ButtonText(durationText(minutes)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun quietColors(): ButtonColors =
    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface)

@Composable
private fun ButtonText(text: String) = Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)

@Composable
private fun WideButton(filled: Boolean, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) = Button(
    onClick = onClick,
    enabled = enabled,
    colors = if (filled) ButtonDefaults.buttonColors() else quietColors(),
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
