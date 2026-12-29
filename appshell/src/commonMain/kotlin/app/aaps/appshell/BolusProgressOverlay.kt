package app.aaps.appshell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import app.aaps.core.interfaces.pump.BolusProgressState
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.stringResource

/**
 * The bolus that runs, as a strip under the screen, with its Stop button.
 *
 * It was a dialog over the whole app, which could not be left: a user in the sensor screen could do nothing until a large
 * dose was given, and that takes minutes. A second dose is refused by the queue, not by a locked screen.
 *
 * It lives in the shared root because all three shells need it: a client mirrors the master's bolus through
 * `BolusProgressData`. An SMB is not the user's own action, so it is not shown here.
 */
@Composable
internal fun BolusProgressOverlay(
    bolusState: BolusProgressState?,
    onStop: () -> Unit,
    onDismiss: () -> Unit
) {
    val state = bolusState ?: return
    if (state.isSMB) return
    val title = stringResource(if (state.stalled) CoreUiStrings.clientcontrol_bolus_progress_stalled_title else CoreUiStrings.goingtodeliver, state.insulin)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            // A screen reader is told that the strip is there
            .semantics { paneTitle = title }
            .navigationBarsPadding()
            .padding(horizontal = AapsSpacing.extraLarge, vertical = AapsSpacing.large),
        verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.large), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                val detail = if (state.stalled) stringResource(CoreUiStrings.clientcontrol_bolus_progress_stalled_body) else stringResource(state.status)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                // The stream from the master has stopped. Dismiss only hides the strip, it does not stop the pump
                state.stalled       -> FilledTonalButton(onClick = onDismiss) { Text(stringResource(CoreUiStrings.dismiss)) }

                state.percent < 100 -> Button(
                    onClick = onStop,
                    enabled = !state.stopPressed && state.stopDeliveryEnabled,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                ) { Text(stringResource(if (state.stopPressed) CoreUiStrings.stop_pressed else CoreUiStrings.stop)) }
            }
        }
        if (!state.stalled) {
            if (state.percent > 0) LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}
