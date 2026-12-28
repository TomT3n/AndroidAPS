package app.aaps.ui.compose.overview.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.TT
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.interfaces.InterfacesStrings
import app.aaps.core.interfaces.navigation.ElementType
import app.aaps.core.interfaces.notifications.AapsNotification
import app.aaps.core.interfaces.notifications.NotificationLevel
import app.aaps.core.interfaces.overview.graph.BgDataPoint
import app.aaps.core.interfaces.overview.graph.BgInfoData
import app.aaps.core.interfaces.overview.graph.BgRange
import app.aaps.core.interfaces.overview.graph.BolusGraphPoint
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.AapsTheme
import app.aaps.core.ui.compose.LocalDateUtil
import app.aaps.core.ui.compose.LocalDecimalFormatter
import app.aaps.core.ui.compose.StatusLevel
import app.aaps.core.ui.compose.navigation.NavigationRequest
import app.aaps.core.ui.compose.navigation.icon
import app.aaps.core.ui.compose.navigation.label
import app.aaps.core.ui.compose.preference.PreferenceSubScreenDef
import app.aaps.core.ui.compose.rememberFullSheetState
import app.aaps.core.ui.compose.stringResource
import app.aaps.core.ui.compose.stringResourceOrNull
import app.aaps.ui.UiStrings
import app.aaps.ui.compose.components.bgSpokenDescription
import app.aaps.ui.compose.main.TempTargetChipState
import app.aaps.ui.compose.notificationsSheet.toColor
import app.aaps.ui.compose.overview.OverviewStatusSection
import app.aaps.ui.compose.overview.SensitivityChipBlock
import app.aaps.ui.compose.overview.chips.ChipsViewModel
import app.aaps.ui.compose.overview.chips.InsulinNowUiState
import app.aaps.ui.compose.overview.chips.TempTargetChip
import app.aaps.ui.compose.overview.chips.spokenText
import app.aaps.ui.compose.overview.chips.toColor
import app.aaps.ui.compose.overview.chips.toIcon
import app.aaps.ui.compose.overview.graphs.ChartConfig
import app.aaps.ui.compose.overview.graphs.GraphViewModel
import app.aaps.ui.compose.overview.graphs.GraphsSection
import app.aaps.ui.compose.overview.statusLights.StatusViewModel
import app.aaps.ui.compose.overview.toColor

/**
 * The home screen of a phone in portrait: the loop, the glucose, the insulin and the contact with the pump and the
 * sensor, on one screen that does not scroll. All other values and the full graphs are in the "Details" sheet,
 * unchanged. It gives no commands itself: a tap opens the screen or the dialog that the old overview opened.
 *
 * @param pump null when the app has no pump of its own
 * @param banners the scene bar and the "time to eat" bar. They take no room when there is nothing to tell
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(
    runningMode: RM.Mode?,
    runningModeText: String,
    runningModeRemaining: String,
    profileName: String,
    isProfileModified: Boolean,
    sceneRunning: Boolean,
    tempTargetText: String,
    tempTargetState: TempTargetChipState,
    tempTargetProgress: Float,
    tempTargetReason: TT.Reason?,
    insulinNow: InsulinNowUiState,
    isSimpleMode: Boolean,
    pump: HomePump?,
    notifications: List<AapsNotification>,
    graphViewModel: GraphViewModel,
    chipsViewModel: ChipsViewModel,
    statusViewModel: StatusViewModel,
    statusLightsDef: PreferenceSubScreenDef,
    commandsAllowed: Boolean,
    onNavigate: (NavigationRequest) -> Unit,
    onOpenScenes: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSearch: () -> Unit,
    onTbrClick: () -> Unit,
    onIobClick: () -> Unit,
    paddingValues: PaddingValues,
    modifier: Modifier = Modifier,
    banners: @Composable () -> Unit = {}
) {
    val bgInfoState by graphViewModel.bgInfoState.collectAsStateWithLifecycle()
    val readings by graphViewModel.bgReadingsFlow.collectAsStateWithLifecycle()
    val limits by graphViewModel.chartConfigFlow.collectAsStateWithLifecycle()
    val now by graphViewModel.nowTimestamp.collectAsStateWithLifecycle()
    val iob by chipsViewModel.iobUiState.collectAsStateWithLifecycle()
    val cob by chipsViewModel.cobUiState.collectAsStateWithLifecycle()
    val sensitivity by chipsViewModel.sensitivityUiState.collectAsStateWithLifecycle()
    val status by statusViewModel.uiState.collectAsStateWithLifecycle()
    val predictions by graphViewModel.predictionsFlow.collectAsStateWithLifecycle()
    val treatments by graphViewModel.treatmentGraphFlow.collectAsStateWithLifecycle()
    var detailsOpen by rememberSaveable { mutableStateOf(false) }

    val openProfile = { if (sceneRunning) onOpenScenes() else onNavigate(NavigationRequest.Element(ElementType.PROFILE_MANAGEMENT)) }
    // A hypo temp target is the one change that a scene does not lock
    val openTarget = {
        if (sceneRunning && tempTargetReason != TT.Reason.HYPOGLYCEMIA) onOpenScenes()
        else onNavigate(NavigationRequest.Element(ElementType.TEMP_TARGET_MANAGEMENT))
    }
    val urgent = notifications.firstOrNull { it.level == NotificationLevel.URGENT && it.alertCard?.silenced != true }
    // The target is only shown while it is not the one of the profile
    val showTarget = tempTargetState != TempTargetChipState.None

    BoxWithConstraints(modifier = modifier.fillMaxSize().padding(paddingValues)) {
        // The screen does not scroll: the graph takes the room that is left. With large text, or with several messages
        // on a small phone, the content needs more room than there is, and then it scrolls
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val needed = HOME_MIN_HEIGHT * fontScale + EXTRA_ROW * (listOf(urgent != null, showTarget, sceneRunning).count { it })
        // Also without a scroll range the pull down goes through this to the refresh of the main screen
        Column(
            verticalArrangement = Arrangement.spacedBy(AapsSpacing.large),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .height(max(maxHeight, needed))
                .padding(top = AapsSpacing.medium, bottom = AapsSpacing.medium)
        ) {
            val side = Modifier.padding(horizontal = AapsSpacing.extraLarge)
            Box(side) {
                HomeTopRow(
                    runningMode = runningMode,
                    runningModeText = runningModeText,
                    runningModeRemaining = runningModeRemaining,
                    profileName = profileName.ifEmpty { stringResource(CoreUiStrings.no_profile_set) },
                    isProfileModified = isProfileModified,
                    commandsAllowed = commandsAllowed,
                    notifications = notifications,
                    onRunningModeClick = { onNavigate(NavigationRequest.Element(ElementType.RUNNING_MODE)) },
                    onProfileClick = openProfile,
                    onOpenNotifications = onOpenNotifications,
                    onSearch = onSearch
                )
            }
            Box(side) { HomeGlucose(bgInfoState.bgInfo, bgInfoState.timeAgoText) }
            if (urgent != null) Box(side) { UrgentNotification(urgent, onClick = onOpenNotifications) }
            Column(side) { banners() }
            if (showTarget) Box(side) {
                TempTargetChip(
                    targetText = tempTargetText,
                    state = tempTargetState,
                    progress = tempTargetProgress,
                    reason = tempTargetReason,
                    onClick = openTarget,
                    enabled = commandsAllowed
                )
            }

            HomeGraph(readings, predictions, treatments.boluses, limits, now, onDetails = { detailsOpen = true }, modifier = Modifier.weight(1f))

            Box(side) {
                HomeCard {
                    Row(modifier = Modifier.padding(horizontal = AapsSpacing.medium, vertical = AapsSpacing.small)) {
                        HomeValue(iob.text, stringResource(CoreUiStrings.iob), Modifier.weight(1f), onClick = onIobClick)
                        HomeValue(cob.text, stringResource(CoreUiStrings.cob), Modifier.weight(1f))
                        HomeValue(
                            value = insulinNow.rateText,
                            label = stringResourceOrNull(ElementType.TEMP_BASAL.label()).orEmpty(),
                            modifier = Modifier.weight(1f),
                            note = if (insulinNow.smbText.isEmpty()) null else stringResource(UiStrings.insulin_now_smb_given, insulinNow.smbText),
                            onClick = onTbrClick
                        )
                    }
                    // Carbs that the loop asks for, carbs for later and slow absorption must not get lost
                    val cobNote = cob.spokenText()
                    if (cobNote != cob.text) {
                        Text(
                            text = cobNote,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = AapsSpacing.large)
                        )
                    }
                }
            }

            Row(side, horizontalArrangement = Arrangement.spacedBy(AapsSpacing.large)) {
                if (pump != null) {
                    val contact = pumpContact(pump.ready, pump.lastContact, now)
                    DeviceTile(
                        icon = pump.icon,
                        name = pump.name,
                        state = pump.activity.ifEmpty { contactText(contact, pump.lastContact, now) },
                        dot = contact.color(),
                        value = status.insulinStatus?.level.orEmpty(),
                        // The worse of the two: a pod with much insulin can still be at the end of its time
                        valueLevel = listOfNotNull(status.insulinStatus?.levelStatus, status.cannulaStatus?.ageStatus).maxByOrNull { it.ordinal },
                        onClick = { onNavigate(NavigationRequest.Element(ElementType.PUMP)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                val bgInfo = bgInfoState.bgInfo
                val warmUp = status.warmUpStatus
                DeviceTile(
                    icon = ElementType.CGM.icon(),
                    name = stringResource(CoreUiStrings.sensor_label),
                    state = when {
                        // A sensor that warms up or has a problem says so itself
                        warmUp != null    -> warmUp.compactText ?: warmUp.age
                        bgInfo == null    -> stringResource(CoreUiStrings.disconnected)
                        bgInfo.isOutdated -> bgInfoState.timeAgoText
                        else              -> stringResource(InterfacesStrings.connected)
                    },
                    dot = when {
                        bgInfo == null    -> AapsTheme.generalColors.statusCritical
                        bgInfo.isOutdated -> AapsTheme.generalColors.statusWarning
                        else              -> AapsTheme.generalColors.statusNormal
                    },
                    value = status.sensorStatus?.age.orEmpty(),
                    valueLevel = status.sensorStatus?.ageStatus,
                    onClick = { onNavigate(NavigationRequest.PluginCategory(PluginType.BGSOURCE)) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (detailsOpen) {
        ModalBottomSheet(onDismissRequest = { detailsOpen = false }, sheetState = rememberFullSheetState(), containerColor = MaterialTheme.colorScheme.background) {
            var statusExpanded by rememberSaveable { mutableStateOf(true) }
            Column(
                verticalArrangement = Arrangement.spacedBy(AapsSpacing.large),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = AapsSpacing.extraLarge).padding(bottom = AapsSpacing.xxLarge)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
                    if (tempTargetText.isNotEmpty() && !showTarget) {
                        TempTargetChip(
                            targetText = tempTargetText, state = tempTargetState, progress = tempTargetProgress, reason = tempTargetReason,
                            onClick = openTarget, enabled = commandsAllowed
                        )
                    }
                    SensitivityChipBlock(state = sensitivity)
                }
                OverviewStatusSection(
                    sensorStatus = status.sensorStatus,
                    insulinStatus = status.insulinStatus,
                    cannulaStatus = status.cannulaStatus,
                    batteryStatus = status.batteryStatus,
                    warmUpStatus = status.warmUpStatus,
                    secondSensorStatus = status.secondSensorStatus,
                    canPromoteSecondSensor = status.canPromoteSecondSensor,
                    onPromoteSecondSensor = { statusViewModel.requestSecondSensorSwitch() },
                    showFill = status.showFill,
                    showPatchChange = status.showPatchChange,
                    showPumpBatteryChange = status.showPumpBatteryChange,
                    commandsAllowed = commandsAllowed,
                    onNavigate = onNavigate,
                    statusLightsDef = statusLightsDef,
                    expanded = statusExpanded,
                    onExpandedChange = { statusExpanded = it }
                )
                GraphsSection(graphViewModel = graphViewModel, isSimpleMode = isSimpleMode, iobText = iob.text, cobText = cob.spokenText())
            }
        }
    }
}

/** The graph from edge to edge, and under it the choice of hours. While a reading is marked, its value is there. */
@Composable
private fun HomeGraph(
    readings: List<BgDataPoint>,
    predictions: List<BgDataPoint>,
    boluses: List<BolusGraphPoint>,
    limits: ChartConfig,
    now: Long,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    var hours by rememberSaveable { mutableIntStateOf(HOUR_CHOICES.first()) }
    var selected by remember { mutableStateOf<BgDataPoint?>(null) }
    val haptic = LocalHapticFeedback.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
        HomeGlucoseGraph(
            readings = readings, predictions = predictions, boluses = boluses, limits = limits, now = now, hours = hours, selected = selected,
            onSelect = {
                if (it != null && it != selected) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                selected = it
            },
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().height(HOURS_HEIGHT * LocalDensity.current.fontScale.coerceAtLeast(1f)).padding(horizontal = AapsSpacing.extraLarge)
        ) {
            val marked = selected
            if (marked != null) {
                Text(LocalDecimalFormatter.current.to1Decimal(marked.value), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(LocalDateUtil.current.timeString(marked.timestamp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                HOUR_CHOICES.forEach { choice ->
                    val chosen = choice == hours
                    Surface(
                        selected = chosen,
                        onClick = { hours = choice },
                        shape = CircleShape,
                        color = if (chosen) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent
                    ) {
                        Text(
                            text = stringResource(CoreUiStrings.units_format_hours, choice),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = AapsSpacing.extraLarge, vertical = AapsSpacing.medium)
                        )
                    }
                }
                IconButton(onClick = onDetails) { Icon(Icons.Default.ExpandLess, contentDescription = stringResource(UiStrings.home_details)) }
            }
        }
    }
}

/** The loop and the profile at the left, the notifications and the search at the right. */
@Composable
private fun HomeTopRow(
    runningMode: RM.Mode?,
    runningModeText: String,
    runningModeRemaining: String,
    profileName: String,
    isProfileModified: Boolean,
    commandsAllowed: Boolean,
    notifications: List<AapsNotification>,
    onRunningModeClick: () -> Unit,
    onProfileClick: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSearch: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val modeColor = runningMode?.toColor() ?: MaterialTheme.colorScheme.onSurfaceVariant
        Icon(
            imageVector = (runningMode ?: RM.Mode.DISABLED_LOOP).toIcon(),
            contentDescription = null,
            tint = modeColor,
            modifier = Modifier.size(28.dp)
        )
        Column(modifier = Modifier.weight(1f).padding(start = AapsSpacing.large)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(AapsSpacing.small),
                modifier = Modifier
                    .clip(RoundedCornerShape(AapsSpacing.medium))
                    .clickable(enabled = commandsAllowed, role = Role.Button, onClick = onRunningModeClick)
            ) {
                Text(runningModeText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (runningModeRemaining.isNotEmpty()) Text(runningModeRemaining, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Text(
                text = profileName,
                style = MaterialTheme.typography.bodyMedium,
                // A changed profile gives other insulin than usual, so it stands out
                color = if (isProfileModified) AapsTheme.generalColors.statusWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (isProfileModified) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(AapsSpacing.medium))
                    .clickable(role = Role.Button, onClick = onProfileClick)
            )
        }
        if (notifications.isNotEmpty()) {
            IconButton(onClick = onOpenNotifications) {
                BadgedBox(badge = { Badge(containerColor = notifications.minBy { it.level.ordinal }.level.toColor()) { Text(notifications.size.toString()) } }) {
                    Icon(Icons.Default.Notifications, contentDescription = stringResource(UiStrings.a11y_notifications, notifications.size))
                }
            }
        }
        IconButton(onClick = onSearch) { Icon(Icons.Default.Search, contentDescription = stringResource(CoreUiStrings.search)) }
    }
}

/** The text of the first urgent card that the user has not silenced. All other cards wait behind the bell. */
@Composable
private fun UrgentNotification(urgent: AapsNotification, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = urgent.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
        )
    }
}

/** A calm card: one flat surface with large corners and no shadow. */
@Composable
private fun HomeCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
        Column { content() }
    }
}

/** The glucose value, its age, the trend and the change. An old value is struck through and has no trend. */
@Composable
private fun HomeGlucose(bgInfo: BgInfoData?, timeAgoText: String) {
    if (bgInfo == null) {
        Text(text = "---", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val spoken = bgSpokenDescription(
        bgText = bgInfo.bgText, range = bgInfo.bgRange, trend = bgInfo.trendDescription, deltaText = bgInfo.deltaText,
        timeAgo = timeAgoText, isOutdated = bgInfo.isOutdated
    )
    // Inside the range the value needs no colour. High and low have one, so a colour always means something
    val color = when {
        bgInfo.isOutdated                  -> MaterialTheme.colorScheme.onSurfaceVariant
        bgInfo.bgRange == BgRange.IN_RANGE -> MaterialTheme.colorScheme.onSurface
        else                               -> bgInfo.bgRange.toColor()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AapsSpacing.extraLarge),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = spoken }
    ) {
        Text(
            text = bgInfo.bgText,
            style = MaterialTheme.typography.displayLarge.copy(fontSize = 88.sp, lineHeight = 92.sp, letterSpacing = (-4).sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
            color = color,
            maxLines = 1,
            softWrap = false,
            textDecoration = if (bgInfo.isOutdated) TextDecoration.LineThrough else TextDecoration.None
        )
        Column(verticalArrangement = Arrangement.spacedBy(AapsSpacing.small)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AapsSpacing.large)) {
                if (!bgInfo.isOutdated) HomeTrend(bgInfo.trendArrow, MaterialTheme.colorScheme.primary)
                bgInfo.deltaText?.let { Text(text = it, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Ltr)) }
            }
            Text(text = timeAgoText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** One value with its name under it. */
@Composable
private fun HomeValue(value: String, label: String, modifier: Modifier = Modifier, note: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(AapsSpacing.extraLarge))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(AapsSpacing.medium)
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = AapsTheme.generalColors.iobPrediction)
    }
}

/** A value that needs no attention keeps the [normal] colour. */
@Composable
private fun StatusLevel?.valueColor(normal: Color): Color = when (this) {
    StatusLevel.WARNING  -> AapsTheme.generalColors.statusWarning
    StatusLevel.CRITICAL -> AapsTheme.generalColors.statusCritical
    else                 -> normal
}

/** The pump or the sensor: its name and value, and under them a dot with the state of the contact. */
@Composable
private fun DeviceTile(
    icon: ImageVector,
    name: String,
    state: String,
    dot: Color,
    value: String,
    valueLevel: StatusLevel?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(onClick = onClick, shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = AapsSpacing.large), verticalArrangement = Arrangement.spacedBy(AapsSpacing.small)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = valueLevel.valueColor(MaterialTheme.colorScheme.onSurface), maxLines = 1)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(AapsSpacing.medium).background(dot, CircleShape))
                Text(
                    state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = AapsSpacing.medium)
                )
            }
        }
    }
}

private val HOUR_CHOICES = listOf(3, 6, 12, 24)
private val HOURS_HEIGHT = 48.dp

/** The height all parts need with a graph that can still be read. */
private val HOME_MIN_HEIGHT = 560.dp

/** The height of one more row, for example an urgent message. */
private val EXTRA_ROW = 72.dp
