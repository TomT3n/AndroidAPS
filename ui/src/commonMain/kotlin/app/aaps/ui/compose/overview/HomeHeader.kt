package app.aaps.ui.compose.overview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aaps.core.data.model.RM
import app.aaps.core.data.model.TT
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.interfaces.navigation.ElementType
import app.aaps.core.interfaces.overview.graph.BgInfoData
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.AapsTheme
import app.aaps.core.ui.compose.LocalClientRole
import app.aaps.core.ui.compose.navigation.NavigationRequest
import app.aaps.core.ui.compose.navigation.label
import app.aaps.core.ui.compose.stringResource
import app.aaps.core.ui.compose.stringResourceOrNull
import app.aaps.ui.UiStrings
import app.aaps.ui.compose.components.bgSpokenDescription
import app.aaps.ui.compose.main.TempTargetChipState
import app.aaps.ui.compose.overview.chips.CobUiState
import app.aaps.ui.compose.overview.chips.InsulinNowUiState
import app.aaps.ui.compose.overview.chips.IobUiState
import app.aaps.ui.compose.overview.chips.SensitivityUiState
import app.aaps.ui.compose.overview.chips.TempTargetChip
import app.aaps.ui.compose.overview.chips.spokenText

/**
 * The top of the phone overview in the calm look: the loop state, one large glucose value with its trend, and one card
 * with IOB, COB and the temp basal. It only shows values that the overview already has. It gives no commands.
 *
 * Use it only where the values fit side by side. With a large font the overview uses [OverviewHeader].
 *
 * @param runningModeText the name of the running mode. It is always shown, also in the normal closed loop
 * @param commandsAllowed false on an unpaired client: the running mode and the temp target do not open
 */
@Composable
internal fun HomeHeader(
    bgInfo: BgInfoData?,
    timeAgoText: String,
    runningMode: RM.Mode?,
    runningModeText: String,
    runningModeRemaining: String,
    runningModeSceneManaged: Boolean,
    profileName: String,
    isProfileModified: Boolean,
    profileProgress: Float,
    sceneRunning: Boolean,
    tempTargetText: String,
    tempTargetState: TempTargetChipState,
    tempTargetProgress: Float,
    tempTargetReason: TT.Reason?,
    onOpenScenes: () -> Unit,
    insulinNow: InsulinNowUiState,
    iobUiState: IobUiState,
    cobUiState: CobUiState,
    sensitivityUiState: SensitivityUiState,
    onNavigate: (NavigationRequest) -> Unit,
    onTbrClick: () -> Unit,
    onIobClick: () -> Unit,
    commandsAllowed: Boolean,
    compactTopBar: CompactTopBar?,
    modifier: Modifier = Modifier
) {
    val role = LocalClientRole.current
    val runningModeEnabled = commandsAllowed && role.allows(ElementType.RUNNING_MODE.role)
    val openRunningMode = { onNavigate(NavigationRequest.Element(ElementType.RUNNING_MODE)) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AapsSpacing.large)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (compactTopBar != null) CompactMenuButton(onClick = compactTopBar.onMenuClick, modifier = Modifier.padding(end = AapsSpacing.small))
            OverviewPill(
                runningMode = runningMode,
                runningModeText = runningModeText,
                runningModeRemaining = runningModeRemaining,
                runningModeSceneManaged = runningModeSceneManaged,
                runningModeEnabled = runningModeEnabled,
                onRunningModeClick = openRunningMode,
                profileName = profileName.ifEmpty { stringResource(CoreUiStrings.no_profile_set) },
                isProfileModified = isProfileModified,
                profileProgress = profileProgress,
                isNoProfile = profileName.isEmpty(),
                onProfileClick = { if (sceneRunning) onOpenScenes() else onNavigate(NavigationRequest.Element(ElementType.PROFILE_MANAGEMENT)) },
                modifier = Modifier.weight(1f)
            )
            if (compactTopBar != null) CompactSettingsButton(onClick = compactTopBar.onSettingsClick, modifier = Modifier.padding(start = AapsSpacing.small))
        }

        HomeCard {
            Column(modifier = Modifier.padding(AapsSpacing.extraLarge), verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
                // The pill shows no mode in the normal closed loop, so the card always says it in words
                Text(
                    text = runningModeText,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(enabled = runningModeEnabled, onClick = openRunningMode)
                )
                GlucoseRow(bgInfo = bgInfo, timeAgoText = timeAgoText)
            }
        }

        HomeCard {
            Row(
                modifier = Modifier.padding(vertical = AapsSpacing.medium, horizontal = AapsSpacing.medium),
                horizontalArrangement = Arrangement.spacedBy(AapsSpacing.small)
            ) {
                HomeValue(
                    value = iobUiState.text, label = stringResource(CoreUiStrings.iob), onClick = onIobClick, modifier = Modifier.weight(1f)
                )
                HomeValue(value = cobUiState.text, label = stringResource(CoreUiStrings.cob), modifier = Modifier.weight(1f))
                HomeValue(
                    value = insulinNow.rateText,
                    label = stringResourceOrNull(ElementType.TEMP_BASAL.label()).orEmpty(),
                    note = if (insulinNow.smbText.isEmpty()) null else stringResource(UiStrings.insulin_now_smb_given, insulinNow.smbText),
                    onClick = onTbrClick,
                    modifier = Modifier.weight(1f)
                )
            }
            // Carbs that the loop asks for, carbs for later and slow absorption must not get lost
            val cobNote = cobUiState.spokenText()
            if (cobNote != cobUiState.text) {
                Text(
                    text = cobNote,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = AapsSpacing.extraLarge, end = AapsSpacing.extraLarge, bottom = AapsSpacing.large)
                )
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
            if (tempTargetText.isNotEmpty()) {
                TempTargetChip(
                    targetText = tempTargetText,
                    state = tempTargetState,
                    progress = tempTargetProgress,
                    reason = tempTargetReason,
                    // A hypo temp target is the one change a scene does not lock, as in OverviewHeader
                    onClick = {
                        if (sceneRunning && tempTargetReason != TT.Reason.HYPOGLYCEMIA) onOpenScenes()
                        else onNavigate(NavigationRequest.Element(ElementType.TEMP_TARGET_MANAGEMENT))
                    },
                    enabled = commandsAllowed && role.allows(ElementType.TEMP_TARGET_MANAGEMENT.role)
                )
            }
            SensitivityChipBlock(state = sensitivityUiState)
        }
    }
}

/** A calm card: one flat surface with large corners and no shadow. */
@Composable
private fun HomeCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(HOME_CARD_CORNER),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column { content() }
    }
}

/** The glucose value, the age of the reading, the trend and the change. An old reading is struck through. */
@Composable
private fun GlucoseRow(bgInfo: BgInfoData?, timeAgoText: String) {
    if (bgInfo == null) {
        Text(text = "---", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val description = bgSpokenDescription(
        bgText = bgInfo.bgText,
        range = bgInfo.bgRange,
        trend = bgInfo.trendDescription,
        deltaText = bgInfo.deltaText,
        timeAgo = timeAgoText,
        isOutdated = bgInfo.isOutdated
    )
    val color = bgInfo.bgRange.toColor()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // The value is already very large, so it keeps its size when the system font grows
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
                Text(
                    text = bgInfo.bgText,
                    style = AapsTheme.typography.bgValue.copy(fontSize = 84.sp, lineHeight = 88.sp, fontWeight = FontWeight.Medium),
                    color = color,
                    maxLines = 1,
                    textDecoration = if (bgInfo.isOutdated) TextDecoration.LineThrough else TextDecoration.None
                )
            }
            Text(text = timeAgoText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AapsSpacing.small)) {
            // An old reading has no trend that is true now
            if (!bgInfo.isOutdated) TrendBadge(trend = bgInfo.trendArrow, color = color)
            bgInfo.deltaText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** The trend as an arrow in a circle. A fast change has two arrows. Without a trend nothing is drawn. */
@Composable
private fun TrendBadge(trend: TrendArrow?, color: Color) {
    val indicator = trend?.toArcIndicator() ?: return
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(TREND_BADGE_SIZE).background(color.copy(alpha = 0.14f), CircleShape)
    ) {
        Canvas(modifier = Modifier.size(TREND_BADGE_SIZE)) {
            rotate(indicator.centerAngle) {
                if (indicator.fast) {
                    drawArrow(color, shift = -size.height * 0.13f)
                    drawArrow(color, shift = size.height * 0.13f)
                } else drawArrow(color, shift = 0f)
            }
        }
    }
}

/** An arrow that points to the right, [shift] pixels below the middle. */
private fun DrawScope.drawArrow(color: Color, shift: Float) {
    val y = center.y + shift
    val start = size.width * 0.28f
    val end = size.width * 0.72f
    val head = size.width * 0.12f
    val stroke = size.width * 0.055f
    drawLine(color, Offset(start, y), Offset(end, y), stroke, StrokeCap.Round)
    drawLine(color, Offset(end - head, y - head), Offset(end, y), stroke, StrokeCap.Round)
    drawLine(color, Offset(end - head, y + head), Offset(end, y), stroke, StrokeCap.Round)
}

/** One value with its name under it. */
@Composable
private fun HomeValue(value: String, label: String, modifier: Modifier = Modifier, note: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(AapsSpacing.medium)
    ) {
        Text(text = value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (note != null) Text(text = note, style = MaterialTheme.typography.bodySmall, color = AapsTheme.generalColors.iobPrediction)
    }
}

private val HOME_CARD_CORNER = 28.dp
private val TREND_BADGE_SIZE = 60.dp
