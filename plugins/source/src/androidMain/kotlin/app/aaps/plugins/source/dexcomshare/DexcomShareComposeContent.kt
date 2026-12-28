package app.aaps.plugins.source.dexcomshare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.ComposablePluginContent
import app.aaps.core.ui.compose.ToolbarConfig
import app.aaps.core.ui.compose.clearFocusOnTap
import app.aaps.plugins.source.DexcomSharePlugin
import app.aaps.plugins.source.DexcomSharePlugin.Status
import app.aaps.plugins.source.R
import app.aaps.plugins.source.compose.BgSourceComposeContent

/** The sign-in of the Dexcom account, above the list of readings that every BG source has. */
class DexcomShareComposeContent(private val plugin: DexcomSharePlugin, title: String) : ComposablePluginContent {

    private val readings = BgSourceComposeContent(title)

    @Composable
    override fun Render(setToolbarConfig: (ToolbarConfig) -> Unit, onNavigateBack: () -> Unit, onSettings: (() -> Unit)?) {
        val status by plugin.status.collectAsStateWithLifecycle()
        Column {
            if (status == Status.SIGNED_OUT || status == Status.LOGIN_REFUSED)
                ShareSignIn(refused = status == Status.LOGIN_REFUSED, user = plugin.user, region = plugin.region, onSignIn = plugin::signIn)
            else
                ShareStatus(status, plugin.user, plugin::signOut)
            Box(Modifier.weight(1f)) { readings.Render(setToolbarConfig, onNavigateBack, onSettings) }
        }
    }
}

@Composable
private fun ShareStatus(status: Status, user: String, onSignOut: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = AapsSpacing.extraLarge, vertical = AapsSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    when (status) {
                        Status.CONNECTED -> R.string.dexcom_share_connected
                        Status.NO_ANSWER -> R.string.dexcom_share_no_answer
                        Status.SAVED     -> R.string.dexcom_share_saved
                        else             -> R.string.dexcom_share_working
                    }
                ), style = MaterialTheme.typography.titleMedium
            )
            Text(user, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onSignOut) { Text(stringResource(R.string.dexcom_share_sign_out)) }
    }
}

@Composable
private fun ShareSignIn(refused: Boolean, user: String, region: ShareRegion, onSignIn: (String, String, ShareRegion) -> Boolean) {
    var name by remember { mutableStateOf(user) }
    // Plain remember: a saved state would write the password to disk
    var password by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(region) }
    var notStored by remember { mutableStateOf(false) }
    val error = when {
        notStored -> R.string.dexcom_share_not_stored
        refused   -> R.string.dexcom_share_refused
        else      -> null
    }
    Column(
        Modifier.fillMaxWidth().clearFocusOnTap(LocalFocusManager.current).padding(AapsSpacing.extraLarge),
        verticalArrangement = Arrangement.spacedBy(AapsSpacing.large)
    ) {
        Text(stringResource(R.string.dexcom_share_help), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.dexcom_share_user)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text(stringResource(R.string.dexcom_share_password)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
            FilterChip(chosen == ShareRegion.OUTSIDE_US, { chosen = ShareRegion.OUTSIDE_US }, { Text(stringResource(R.string.dexcom_share_outside_us)) })
            FilterChip(chosen == ShareRegion.US, { chosen = ShareRegion.US }, { Text(stringResource(R.string.dexcom_share_us)) })
        }
        if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = {
                notStored = !onSignIn(name, password, chosen)
                password = ""
            },
            enabled = name.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.dexcom_share_sign_in)) }
    }
}
