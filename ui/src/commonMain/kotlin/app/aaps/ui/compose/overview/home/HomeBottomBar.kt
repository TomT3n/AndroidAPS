package app.aaps.ui.compose.overview.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.stringResource
import app.aaps.ui.UiStrings

/** Something that waits for the user, for example a missing permission. The old bottom bar had a button for each. */
@Immutable
data class HomeTask(val label: String, val icon: ImageVector, val description: String?, val onClick: () -> Unit)

/** One of the four small buttons beside the large one. */
@Immutable
private data class HomeTab(val icon: ImageVector, val label: String, val selected: Boolean, val onClick: () -> Unit)

/**
 * The bottom of the home screen: the log, the food and the menu, with the large dose button in the middle.
 *
 * @param doseAllowed false on a client that may not give insulin: the button is not there then
 * @param tasks what waits for the user. They are above the buttons, so they are seen, and gone when done
 */
@Composable
internal fun HomeBottomBar(
    doseAllowed: Boolean,
    tasks: List<HomeTask>,
    onLog: () -> Unit,
    onDose: () -> Unit,
    onFood: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (tasks.isNotEmpty()) {
            val attention = stringResource(UiStrings.a11y_badge_attention)
            Row(
                horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium),
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = AapsSpacing.extraLarge)
            ) {
                tasks.forEach { task ->
                    AssistChip(
                        onClick = task.onClick,
                        label = { Text(task.label) },
                        leadingIcon = { Icon(task.icon, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            labelColor = MaterialTheme.colorScheme.onErrorContainer,
                            leadingIconContentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        border = null,
                        modifier = Modifier.semantics { stateDescription = task.description ?: attention }
                    )
                }
            }
        }
        Box {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(top = DOSE_ABOVE_BAR).fillMaxWidth()) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 64.dp)) {
                        TabButton(HomeTab(Icons.Default.Home, stringResource(UiStrings.home_tab_home), true) {})
                        TabButton(HomeTab(Icons.AutoMirrored.Filled.List, stringResource(UiStrings.home_tab_log), false, onLog))
                        if (doseAllowed) Box(Modifier.size(DOSE_SIZE))
                        TabButton(HomeTab(Icons.Default.Restaurant, stringResource(UiStrings.home_tab_food), false, onFood))
                        TabButton(HomeTab(Icons.Default.Tune, stringResource(UiStrings.home_tab_more), false, onMenu))
                    }
                }
            }
            if (doseAllowed) Surface(
                onClick = onDose,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                border = BorderStroke(5.dp, MaterialTheme.colorScheme.background),
                modifier = Modifier.align(Alignment.TopCenter).size(DOSE_SIZE)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Default.WaterDrop, contentDescription = null, modifier = Modifier.size(26.dp))
                    Text(stringResource(UiStrings.home_tab_dose), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun RowScope.TabButton(tab: HomeTab) {
    val color = if (tab.selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.weight(1f).heightIn(min = 64.dp).selectable(selected = tab.selected, role = Role.Tab, onClick = tab.onClick)
    ) {
        Icon(tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Text(tab.label, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = if (tab.selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

private val DOSE_SIZE = 84.dp
private val DOSE_ABOVE_BAR = 22.dp
