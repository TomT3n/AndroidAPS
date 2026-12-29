package app.aaps.plugins.dexcomg7

import app.aaps.plugins.dexcomg7.compose.DexcomG7SensorFacts

/** What the home page of the app needs from the plugin. The app module does not know the driver, so it cannot use the plugin itself. */
interface DexcomG7Home {

    /** Set by a screen outside the plugin: the next visit opens the start wizard, and goes back to that screen after it. */
    var startRequested: Boolean

    /** The sensor in use, as it is stored. */
    fun sensorFacts(): DexcomG7SensorFacts
}
