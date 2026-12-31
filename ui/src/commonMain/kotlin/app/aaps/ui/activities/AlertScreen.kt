package app.aaps.ui.activities

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import app.aaps.core.data.ue.Action
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.alerts.AlertLifetime
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.InterfacesStrings
import app.aaps.core.interfaces.logging.UserEntryLogger
import app.aaps.core.interfaces.ui.UiInteraction
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.stringResource
import app.aaps.ui.UiStrings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/** How long the host may take to show the next alarm on this screen. */
private const val NEXT_ALARM_MS = 2_000L

/**
 * The alarm screen of one pump alert, for every pump driver and every platform.
 *
 * It is [ErrorScreen] with the pump alert wiring in front of it, and it is shared because both platforms need the
 * same screen: `ErrorActivity` hosts it on Android, the Compose host of the iOS app shows it there. The buttons are
 * the same on both, so a driver's alert looks and behaves the same wherever it is raised. See `_docs/PUMP_DESIGN.md`,
 * section 2.
 *
 * ## What it reads and what it does not
 *
 * The title, the text and the action label come from the live alert in [Alerts.active], not from arguments, so an
 * alert the driver raises again with a new text - the same `key`, the same occurrence - shows the new text while the
 * screen is open. When the alert leaves `active`, because the pump dropped it or its action cleared it, there is
 * nothing left to show and [onClose] is called. So it is when the alert was answered somewhere else - on its
 * notification, on the watch or on another phone ([Alerts.alarmScreen]).
 *
 * This screen plays no sound. The notification list owns it, for an alert of a pump and for one of the app's own
 * alike: a second owner would mean two alarms for one condition, and a silence that stops only one of them.
 *
 * @param onClose the host closes itself - `finish()` on Android, dropping the overlay on iOS. Called when the user
 *   answers here and when the alert ends or is answered without this screen.
 * @param onTurnOnBluetooth not null while Bluetooth of the phone is off. An alert that comes from that says so, and has the
 *   button that turns it on.
 * @param glucose the newest reading, asked again for each new text of the alarm. It stands large when the alarm is about it.
 */
@Composable
fun AlertScreen(
    alerts: Alerts,
    source: String,
    key: String,
    uel: UserEntryLogger,
    onClose: () -> Unit,
    onTurnOnBluetooth: (() -> Unit)? = null,
    glucose: suspend () -> AlarmGlucose? = { null }
) {
    val active by alerts.active.collectAsState()
    val alert = active.firstOrNull { it.source == source && it.key == key }
    val acting by alerts.acting.collectAsState()

    LaunchedEffect(source, key) {
        combine(alerts.active, alerts.alarmScreen) { list, screen -> screen.takeIf { list.any { it.source == source && it.key == key } } }
            .collectLatest { screen ->
                if (screen == source to key) return@collectLatest
                // Another alarm has the screen. The host shows that one in a moment, which ends this effect. It does not when
                // it could not open it, as in the background: this screen must not stay up for an alarm that was answered
                if (screen != null) delay(NEXT_ALARM_MS)
                onClose()
            }
    }

    // The alert ended; the effect above is closing the host. Drawing a card with no content would only flash.
    if (alert == null) return

    val lasts = alert.lifetime == AlertLifetime.CONDITION
    val turnOn = onTurnOnBluetooth.takeIf { alert.action == null && alert.kind in NEEDS_BLUETOOTH }
    val plain = alert.text?.let { stringResource(it) }
    val aboutGlucose = alert.kind is BgAlert
    // Its place is kept while it is read, for a moment only
    val reading by produceState(if (aboutGlucose) AlarmGlucose("–", "", "") else null, alert) { value = if (aboutGlucose) glucose() else null }
    val shown = reading?.let { AlarmGlucose(it.text, it.unit, it.withUnit, old = alert.kind == BgAlert.STALE) }
    val onlyValue = shown != null && plain == stringResource(InterfacesStrings.bg_alarm_text, shown.withUnit)
    val text = if (onlyValue) {
        // The value stands above already
        if (alert.kind == BgAlert.LOW || alert.kind == BgAlert.URGENT_LOW) stringResource(UiStrings.alarm_take_carbs) else null
    } else if (plain != null && turnOn != null && alert.kind == BgAlert.STALE) stringResource(UiStrings.alarm_because_bluetooth_off, plain) else plain
    // Opened again from its card while it is silenced: the screen says until when, as the card does
    val silenced = alerts.silenceNote(source, key)

    ErrorScreen(
        title = stringResource(alert.title),
        status = when {
            silenced == null -> text ?: ""
            text == null     -> silenced
            else             -> stringResource(CoreUiStrings.alarm_card_silenced, text, silenced)
        },
        icon = iconOf(alert.kind),
        tone = when (alert.kind) {
            BgAlert.STALE                                                     -> AlarmTone.NO_VALUE
            BgAlert.HIGH, BgAlert.PERSISTENT_HIGH, BgAlert.RISING_FAST        -> AlarmTone.HIGH
            else                                                              -> if (alert.severity == AlertSeverity.CRITICAL || aboutGlucose) AlarmTone.LOW else AlarmTone.HIGH
        },
        glucose = shown,
        // A fault that lasts has none: it is silenced, or its cause is dealt with
        onDismiss = if (alert.canDismiss && !alert.answeredByAction) {
            {
                uel.log(Action.ERROR_DIALOG_OK, Sources.Unknown)
                alerts.dismiss(source, key)
                onClose()
            }
        } else null,
        dismissesEverywhere = remember(alert) { alerts.dismissesEverywhere(source) },
        actionLabel = alert.action?.let { stringResource(it.label) } ?: turnOn?.let { stringResource(UiStrings.alarm_turn_on_bluetooth) },
        // The screen stays until the alert ends, so a failure of the action shows here.
        onAction = { turnOn?.invoke() ?: alerts.act(source, key) },
        // A pump takes some seconds: the button is off until the action has ended
        actionRunning = (source to key) in acting,
        // One tap: silenced on this phone for that long, and closed (decided 2026-11-26)
        silenceLengths = when {
            alert.answeredByAction -> emptyList()
            lasts         -> Alerts.silenceLengths(alert.kind)
            alert.canMute -> listOf(UiInteraction.MUTE_MINUTES)
            // Its own action is already the delay, as of the "time to eat" timer
            else          -> emptyList()
        },
        onSilenceFor = { minutes ->
            uel.log(if (lasts) Action.ERROR_DIALOG_OK else Action.ERROR_DIALOG_MUTE_5MIN, Sources.Unknown)
            alerts.silence(source, key, minutes)
            onClose()
        }
    )
}

/** What cannot be reached while Bluetooth is off. */
private val NEEDS_BLUETOOTH: Set<AlertKind> = setOf(BgAlert.STALE, CoreAlert.BLUETOOTH_OFF, CoreAlert.PUMP_UNREACHABLE, CoreAlert.COMMAND_FAILED)

private fun iconOf(kind: AlertKind): ImageVector = when (kind) {
    BgAlert.URGENT_LOW, BgAlert.LOW, BgAlert.HIGH, BgAlert.PERSISTENT_HIGH -> Icons.Filled.WaterDrop
    BgAlert.FALLING_FAST, BgAlert.PREDICTED_LOW                            -> Icons.AutoMirrored.Filled.TrendingDown
    BgAlert.RISING_FAST                                                    -> Icons.AutoMirrored.Filled.TrendingUp
    BgAlert.STALE                                                          -> Icons.Filled.SensorsOff
    CoreAlert.BLUETOOTH_OFF                                                -> Icons.Filled.BluetoothDisabled
    CoreAlert.EAT_REMINDER, CoreAlert.CARBS_REQUIRED, CoreAlert.CARBS_NOT_SAVED -> Icons.Filled.Restaurant
    CoreAlert.AUTOMATION_ALARM                                             -> Icons.Filled.Alarm
    else                                                                   -> Icons.Filled.Warning
}
