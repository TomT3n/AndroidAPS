package app.aaps.webui

import app.aaps.core.data.configuration.Constants
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/** When a dose from the pod needs a fingerprint. [label] is the text of the choice on the page. */
enum class DoseLock(val label: String) {

    ALWAYS("Alltid"), LARGE("Over 5 E"), OFF("Av");

    fun applies(units: Double): Boolean = this == ALWAYS || this == LARGE && units > LARGE_UNITS

    companion object {

        const val LARGE_UNITS = 5.0
        fun of(label: String): DoseLock? = entries.firstOrNull { it.label == label }
    }
}

/** The choices that belong to this home page only. Everything about dosing is in the settings of AAPS. */
@SingleIn(AppScope::class)
@Inject
class WebUiPrefs(private val preferences: Preferences) {

    init {
        preferences.registerPreferences(WebUiStringKey.entries + WebUiBooleanKey.entries + WebUiDoubleKey.entries)
    }

    var doseLock: DoseLock
        get() = preferences.get(WebUiStringKey.DoseLock).let { name -> DoseLock.entries.firstOrNull { it.name == name } } ?: DoseLock.OFF
        set(value) = preferences.put(WebUiStringKey.DoseLock, value.name)

    var forecast: Boolean
        get() = preferences.get(WebUiBooleanKey.Forecast)
        set(value) = preferences.put(WebUiBooleanKey.Forecast, value)

    /** See [ForecastErrors]. */
    var forecastErrors: String
        get() = preferences.get(WebUiStringKey.ForecastErrors)
        set(value) = preferences.put(WebUiStringKey.ForecastErrors, value)
    var stillErrors: String
        get() = preferences.get(WebUiStringKey.StillErrors)
        set(value) = preferences.put(WebUiStringKey.StillErrors, value)

    /**
     * The target as the user wants to see it, in mmol/L: the colours, the graph and the time in range. It is not the line of AAPS
     * (`OverviewLowMark`), because that one also stops a dose in parts. No alert and no dose depends on this one.
     */
    val shownLow: Double
        get() = preferences.get(WebUiDoubleKey.ShownLow).takeIf { it > 0.0 } ?: (preferences.getRaw(UnitDoubleKey.OverviewLowMark) * Constants.MGDL_TO_MMOLL)
    val shownHigh: Double
        get() = preferences.get(WebUiDoubleKey.ShownHigh).takeIf { it > 0.0 } ?: (preferences.getRaw(UnitDoubleKey.OverviewHighMark) * Constants.MGDL_TO_MMOLL)

    /** A low must always look like a low, so the lower line cannot go under 3.9. */
    fun showRange(low: Double, high: Double) {
        preferences.put(WebUiDoubleKey.ShownLow, WebUiRules.round1(low.coerceIn(SHOWN_LOW)))
        preferences.put(WebUiDoubleKey.ShownHigh, WebUiRules.round1(high.coerceIn(SHOWN_HIGH)))
    }

    var design: HomeDesign
        get() = HomeDesign.of(preferences.get(WebUiStringKey.Design)) ?: HomeDesign.HIMMEL
        set(value) = preferences.put(WebUiStringKey.Design, value.name)

    var pictures: String
        get() = preferences.get(WebUiStringKey.Pictures)
        set(value) = preferences.put(WebUiStringKey.Pictures, value)

    var penStep: Double
        get() = preferences.get(WebUiDoubleKey.PenStep)
        set(value) = preferences.put(WebUiDoubleKey.PenStep, value)

    var reverseCorrection: Boolean
        get() = preferences.get(WebUiBooleanKey.ReverseCorrection)
        set(value) = preferences.put(WebUiBooleanKey.ReverseCorrection, value)

    var controllerLimitsTaken: Boolean
        get() = preferences.get(WebUiBooleanKey.ControllerLimitsTaken)
        set(value) = preferences.put(WebUiBooleanKey.ControllerLimitsTaken, value)

    /** Which standard of the alerts this phone took last. */
    var alertStandard: Int
        get() = preferences.get(WebUiDoubleKey.AlertStandard).toInt()
        set(value) = preferences.put(WebUiDoubleKey.AlertStandard, value.toDouble())

    /** Minutes from a dose to the message about measuring the glucose. */
    var checkAfterDose: Double
        get() = preferences.get(WebUiDoubleKey.CheckAfterDose)
        set(value) = preferences.put(WebUiDoubleKey.CheckAfterDose, value)

    var lowestForDose: Double
        get() = preferences.get(WebUiDoubleKey.LowestForDose)
        set(value) = preferences.put(WebUiDoubleKey.LowestForDose, value)

    var podSite: String?
        get() = preferences.get(WebUiStringKey.PodSite).ifEmpty { null }
        set(value) = preferences.put(WebUiStringKey.PodSite, value.orEmpty())

    var vibrating: Set<String>
        get() = preferences.get(WebUiStringKey.Vibrating).split(',').filter { it.isNotEmpty() }.toSet()
        set(value) = preferences.put(WebUiStringKey.Vibrating, value.joinToString(","))

    var askedDoses: List<WebUiRules.Asked>
        get() = WebUiRules.readAsked(preferences.get(WebUiStringKey.AskedDoses))
        set(value) = preferences.put(WebUiStringKey.AskedDoses, WebUiRules.writeAsked(value))

    var reportName: String
        get() = preferences.get(WebUiStringKey.ReportName)
        set(value) = preferences.put(WebUiStringKey.ReportName, value)

    var reportBorn: String
        get() = preferences.get(WebUiStringKey.ReportBorn)
        set(value) = preferences.put(WebUiStringKey.ReportBorn, value)

    var splitDoses: Boolean
        get() = preferences.get(WebUiBooleanKey.SplitDoses)
        set(value) = preferences.put(WebUiBooleanKey.SplitDoses, value)

    var splitPart: Double
        get() = preferences.get(WebUiDoubleKey.SplitPart)
        set(value) = preferences.put(WebUiDoubleKey.SplitPart, value)

    var splitPause: Double
        get() = preferences.get(WebUiDoubleKey.SplitPause)
        set(value) = preferences.put(WebUiDoubleKey.SplitPause, value)

    var splitPlan: String
        get() = preferences.get(WebUiStringKey.SplitPlan)
        set(value) = preferences.put(WebUiStringKey.SplitPlan, value)

    var carTile: Boolean
        get() = preferences.get(WebUiBooleanKey.CarTile)
        set(value) = preferences.put(WebUiBooleanKey.CarTile, value)

    var carHold: Boolean
        get() = preferences.get(WebUiBooleanKey.CarHold)
        set(value) = preferences.put(WebUiBooleanKey.CarHold, value)

    var backupDue: Boolean
        get() = preferences.get(WebUiBooleanKey.BackupDue)
        set(value) = preferences.put(WebUiBooleanKey.BackupDue, value)

    var stopTone: Boolean
        get() = preferences.get(WebUiBooleanKey.StopPodTone)
        set(value) = preferences.put(WebUiBooleanKey.StopPodTone, value)

    var stopBeforeAlarm: Boolean
        get() = preferences.get(WebUiBooleanKey.StopPodBeforeAlarm)
        set(value) = preferences.put(WebUiBooleanKey.StopPodBeforeAlarm, value)

    var panelGraph: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelGraph)
        set(value) = preferences.put(WebUiBooleanKey.PanelGraph, value)

    var panelSimple: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelSimple)
        set(value) = preferences.put(WebUiBooleanKey.PanelSimple, value)

    var panelChange: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelChange)
        set(value) = preferences.put(WebUiBooleanKey.PanelChange, value)

    var panelActive: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelActive)
        set(value) = preferences.put(WebUiBooleanKey.PanelActive, value)

    var panelBasal: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelBasal)
        set(value) = preferences.put(WebUiBooleanKey.PanelBasal, value)

    var panelNumber: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelNumber)
        set(value) = preferences.put(WebUiBooleanKey.PanelNumber, value)

    var panelOnLockScreen: Boolean
        get() = preferences.get(WebUiBooleanKey.PanelOnLockScreen)
        set(value) = preferences.put(WebUiBooleanKey.PanelOnLockScreen, value)

    companion object {

        val SHOWN_LOW = 3.9..6.0
        val SHOWN_HIGH = 7.0..15.0
    }
}
