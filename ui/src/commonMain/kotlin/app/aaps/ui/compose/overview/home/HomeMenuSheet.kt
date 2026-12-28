package app.aaps.ui.compose.overview.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.interfaces.navigation.ElementType
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.keys.KeysStrings
import app.aaps.core.keys.StringKey
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.UiMode
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.LocalPreferences
import app.aaps.core.ui.compose.icons.IcAutomation
import app.aaps.core.ui.compose.navigation.NavigationRequest
import app.aaps.core.ui.compose.navigation.icon
import app.aaps.core.ui.compose.navigation.label
import app.aaps.core.ui.compose.rememberFullSheetState
import app.aaps.core.ui.compose.stringResource
import app.aaps.core.ui.compose.stringResourceOrNull
import app.aaps.ui.UiStrings

/**
 * The one menu of the home screen. It takes the place of the side menu, the "Manage" button and the settings button.
 *
 * It holds what a user of one pod and one sensor needs. The full "Manage" sheet is behind "More actions", unchanged.
 * Nothing is removed from the app: the search also finds each screen that is not here.
 *
 * @param objectives null when all objectives are done
 * @param onScenes null when there is no scene and no automation item to start
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeMenuSheet(
    versionName: String,
    isTreatmentsEnabled: Boolean,
    objectives: PluginBase?,
    objectivesProgress: String?,
    onNavigate: (NavigationRequest) -> Unit,
    onMoreActions: () -> Unit,
    onTreatments: () -> Unit,
    onScenes: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberFullSheetState(), containerColor = MaterialTheme.colorScheme.background) {
        HomeMenuContent(
            versionName = versionName,
            isTreatmentsEnabled = isTreatmentsEnabled,
            objectives = objectives,
            objectivesProgress = objectivesProgress,
            // The sheet closes first, so Back from the new screen comes to the home screen
            onNavigate = { onDismiss(); onNavigate(it) },
            onMoreActions = { onDismiss(); onMoreActions() },
            onTreatments = { onDismiss(); onTreatments() },
            onScenes = onScenes?.let { open -> { onDismiss(); open() } }
        )
    }
}

@Composable
internal fun HomeMenuContent(
    versionName: String,
    isTreatmentsEnabled: Boolean,
    objectives: PluginBase?,
    objectivesProgress: String?,
    onNavigate: (NavigationRequest) -> Unit,
    onMoreActions: () -> Unit,
    onTreatments: () -> Unit,
    onScenes: (() -> Unit)?,
    appIcons: @Composable () -> Unit = { AppIconChoice() }
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(AapsSpacing.large),
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = AapsSpacing.extraLarge).padding(bottom = AapsSpacing.xxLarge)
    ) {
        MenuCard {
            MenuElement(ElementType.PROFILE_MANAGEMENT, onNavigate)
            MenuElement(ElementType.TEMP_TARGET_MANAGEMENT, onNavigate)
            MenuElement(ElementType.INSULIN_MANAGEMENT, onNavigate)
            // Insulin only, carbs only and the quick wizard: the large button opens the wizard at once
            MenuRow(ElementType.TREATMENT.icon(), stringResource(CoreUiStrings.treatments), onClick = onTreatments)
            if (onScenes != null) MenuRow(IcAutomation, stringResource(CoreUiStrings.scenes), onClick = onScenes)
        }
        MenuCard {
            MenuElement(ElementType.PUMP, onNavigate)
            MenuRow(ElementType.CGM.icon(), stringResource(UiStrings.home_bg_source)) { onNavigate(NavigationRequest.PluginCategory(PluginType.BGSOURCE)) }
        }
        MenuCard {
            MenuElement(ElementType.STATISTICS, onNavigate)
            MenuElement(ElementType.HISTORY_BROWSER, onNavigate, enabled = isTreatmentsEnabled)
            val objectivesIcon = objectives?.pluginDescription?.icon
            if (objectives != null && objectivesIcon != null) {
                val name = objectives.pluginDescription.pluginName?.let { stringResource(it) } ?: objectives.name
                MenuRow(objectivesIcon, name, value = objectivesProgress) { onNavigate(NavigationRequest.Plugin(objectives::class.simpleName.orEmpty())) }
            }
        }
        MenuCard {
            Text(stringResource(UiStrings.home_appearance), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = AapsSpacing.extraLarge))
            ThemeChoice(modifier = Modifier.padding(horizontal = 20.dp, vertical = AapsSpacing.medium))
            appIcons()
        }
        MenuCard {
            MenuElement(ElementType.SETTINGS, onNavigate)
            MenuElement(ElementType.CONFIGURATION, onNavigate)
            MenuElement(ElementType.MAINTENANCE, onNavigate)
            MenuRow(Icons.Default.MoreHoriz, stringResource(UiStrings.home_more_actions), onClick = onMoreActions)
            MenuElement(ElementType.ABOUT, onNavigate, value = versionName)
        }
    }
}

@Composable
private fun MenuCard(content: @Composable ColumnScope.() -> Unit) =
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) { Column(content = content) }

/** Light, dark, or the same as the phone. The app changes at once. */
@Composable
private fun ThemeChoice(modifier: Modifier = Modifier) {
    val preferences = LocalPreferences.current
    val stored by preferences.observe(StringKey.GeneralDarkMode).collectAsState()
    val current = UiMode.fromString(stored)
    val choices = listOf(
        UiMode.SYSTEM to KeysStrings.pref_follow_system_theme,
        UiMode.LIGHT to KeysStrings.pref_light_theme,
        UiMode.DARK to KeysStrings.pref_dark_theme
    )
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        choices.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = mode == current,
                onClick = { preferences.put(StringKey.GeneralDarkMode, mode.stringValue) },
                shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                icon = {}
            ) { Text(stringResource(label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun MenuElement(element: ElementType, onNavigate: (NavigationRequest) -> Unit, enabled: Boolean = true, value: String? = null) =
    MenuRow(element.icon(), stringResourceOrNull(element.label()).orEmpty(), enabled, value) { onNavigate(NavigationRequest.Element(element)) }

@Composable
private fun MenuRow(icon: ImageVector, label: String, enabled: Boolean = true, value: String? = null, onClick: () -> Unit) {
    val alpha = if (enabled) 1f else 0.38f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 20.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha), modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha), modifier = Modifier.weight(1f).padding(horizontal = AapsSpacing.extraLarge))
        if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
