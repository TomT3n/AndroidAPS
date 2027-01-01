package app.aaps.webui

import app.aaps.core.keys.interfaces.BooleanNonPreferenceKey
import app.aaps.core.keys.interfaces.DoubleNonPreferenceKey
import app.aaps.core.keys.interfaces.StringNonPreferenceKey

/** The choices of the home page. They go with a backup, so a new phone looks the same. */
enum class WebUiStringKey(override val key: String, override val defaultValue: String = "", override val exportable: Boolean = true) : StringNonPreferenceKey {

    /** The name of a [DoseLock]. */
    DoseLock("home_dose_lock", app.aaps.webui.DoseLock.OFF.name),

    /** The name of a [HomeDesign]. */
    Design("home_design", HomeDesign.HIMMEL.name),

    /** The user's own pictures of the pod and the sensor: see [HomePictures]. */
    Pictures("home_pictures"),

    /** Where the pod of the change that is going on will sit: a name of `TE.Location`. */
    PodSite("home_pod_site", exportable = false),

    /** The ids of the alerts that the quick choice "vibrate" changed, with a comma between them. */
    Vibrating("home_vibrating_alerts", exportable = false),

    /** The start and the size of the dose in parts that runs now, to tell the user when the app was stopped during it. */
    SplitPlan("home_split_plan", exportable = false),

    /** The last doses the user asked the pod for: see [WebUiRules.writeAsked]. */
    AskedDoses("home_asked_doses", exportable = false),

    /** How far off the forecast was: see [app.aaps.webui.ForecastErrors]. */
    ForecastErrors("home_forecast_errors_2"),

    /** The same for the guess that the glucose stays where it is. */
    StillErrors("home_forecast_still"),

    /** What stands on the report for the clinic. */
    ReportName("home_report_name"),
    ReportBorn("home_report_born")
}

enum class WebUiBooleanKey(override val key: String, override val defaultValue: Boolean = true, override val exportable: Boolean = true) : BooleanNonPreferenceKey {

    PanelGraph("home_panel_graph"),

    /** Only the glucose and its arrow. */
    PanelSimple("home_panel_simple", false),
    PanelChange("home_panel_change"),
    PanelActive("home_panel_active"),
    PanelBasal("home_panel_basal"),
    PanelNumber("home_panel_number"),
    PanelOnLockScreen("home_panel_lock_screen"),

    /** A glucose under the target makes the dose for a meal smaller, as "reverse correction" of the Omnipod controller. */
    ReverseCorrection("home_reverse_correction", false),

    /** The points ahead of the last reading, see [HomeForecast]. */
    Forecast("home_forecast"),

    /** The glucose on the screen of the car, and whether it takes the screen back from the music. */
    CarTile("home_car_tile"),
    CarHold("home_car_hold", false),

    /** A goal was finished after the last backup. */
    BackupDue("home_backup_due", false, exportable = false),

    /** The app deactivates a pod with a fault, which ends its alarm tone: see [PodGuard]. */
    StopPodTone("home_stop_pod_tone", false),

    /** The app stops a working pod just before it would start its alarm. */
    StopPodBeforeAlarm("home_stop_pod_before_alarm", false),

    /** The last choice for a large dose: in parts, or at once. */
    SplitDoses("home_split_doses", false),

    /** The limits of the Omnipod 5 controller were taken over once. After that the user's own values count. */
    ControllerLimitsTaken("home_controller_limits_taken", false, exportable = false)
}

enum class WebUiDoubleKey(override val key: String, override val defaultValue: Double, override val exportable: Boolean = true) : DoubleNonPreferenceKey {

    /** The smallest step of the user's syringe or pen, in units. */
    PenStep("home_pen_step", 0.5),

    /** The largest part of a dose in parts, in units, and the minutes between two of them. */
    SplitPart("home_split_part", 5.0),
    SplitPause("home_split_pause", 5.0),

    /** Under this glucose, in mmol/L, no dose is worked out. */
    LowestForDose("home_lowest_for_dose", 2.8),

    /** The number of the standard of the alerts that was taken last, see [AlertDefaults]. */
    AlertStandard("home_alert_standard", 0.0, exportable = false),

    /** Minutes from a dose to "measure the glucose". */
    CheckAfterDose("home_check_after_dose", 120.0),

    /** What the page and the panel show as the target, in mmol/L. 0: the lines of AAPS. See [WebUiPrefs.shownLow]. */
    ShownLow("home_shown_low", 0.0),
    ShownHigh("home_shown_high", 0.0)
}
