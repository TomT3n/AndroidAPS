package app.aaps.plugins.aps.loop

import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.CoreAlert
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.interfaces.TextRef
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * The open loop suggestion as an alert of the core ([CoreAlert.LOOP_SUGGESTION]), as carbs required is. So its sound, its
 * vibration and whether it is shown at all follow the user's choice for that kind, as for every other alert.
 */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
@Inject
class AndroidLoopNotifier(
    // A provider: the alert core reaches the plugins
    private val alerts: () -> Alerts,
    private val dateUtil: DateUtil
) : LoopNotifier {

    override fun openLoopSuggestion(text: String, localOnly: Boolean) =
        CoreAlert.LOOP_SUGGESTION.raiseEvent(alerts(), TextRef.Literal(text), dateUtil.now())

    override fun dismiss() = CoreAlert.LOOP_SUGGESTION.resolve(alerts())
}
