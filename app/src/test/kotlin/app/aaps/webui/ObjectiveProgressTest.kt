package app.aaps.webui

import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.receivers.ReceiverStatusStore
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.plugins.constraints.objectives.ObjectivesPlugin
import app.aaps.plugins.constraints.objectives.SntpClient
import app.aaps.plugins.constraints.objectives.keys.ObjectivesLongComposedKey
import app.aaps.plugins.constraints.objectives.objectives.Objective
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** The goals finish and start by themselves, but never earlier than AAPS allows. */
class ObjectiveProgressTest : TestBase() {

    private val day = 86_400_000L

    /** The clock of the phone. The goals that last some days look at the real clock of the computer too, so it is the same here. */
    private var now = System.currentTimeMillis()
    private var networkTime: Long? = null
    private val stored = mutableMapOf<String, Long>()
    private val preferences: Preferences = mock()
    private val dateUtil: DateUtil = mock()
    private val clock: SntpClient = mock()
    private val plugin: ObjectivesPlugin = mock()
    private val done = mutableSetOf<String>()

    private inner class Goal(name: String, lasts: Long?, tasks: List<String>) :
        Objective(preferences, mock(), dateUtil, mock(), name, TextRef.Literal(name), TextRef.Literal(name)) {

        init {
            tasks.forEach { task -> this.tasks.add(object : Task(this@Goal, TextRef.Literal(task)) {
                override suspend fun isCompleted() = task in done
            }) }
            // The constructor of the real task belongs to its module
            lasts?.let { this.tasks.add(MinimumDurationTask::class.java.declaredConstructors.first().apply { isAccessible = true }.newInstance(this, this, it) as Task) }
        }
    }

    private val prefs: WebUiPrefs = mock()
    private lateinit var goals: List<Goal>
    private lateinit var sut: ObjectiveProgress

    @BeforeEach
    fun setUp() {
        whenever(dateUtil.now()).thenAnswer { now }
        whenever(preferences.get(any<ObjectivesLongComposedKey>(), any())).thenAnswer { stored["${it.arguments[0]}/${name(it.arguments[1])}"] ?: 0L }
        doAnswer { stored["${it.arguments[0]}/${name(it.arguments[1])}"] = it.arguments[2] as Long; Unit }.whenever(preferences).put(any<ObjectivesLongComposedKey>(), any(), value = any())
        goals = listOf(Goal("one", null, listOf("a", "b")), Goal("two", null, listOf("c")), Goal("week", 7 * day, listOf("d")), Goal("last", null, listOf("e")))
        whenever(plugin.objectives).thenReturn(goals)
        val active: ActivePlugin = mock()
        whenever(active.getPluginsList()).thenReturn(arrayListOf(plugin))
        runBlocking { whenever(clock.ntpTime(any())).thenAnswer { networkTime?.let { SntpClient.NtpResult(true, true, it) } ?: SntpClient.NtpResult(false, true, 0L) } }
        sut = ObjectiveProgress(active, clock, mock<ReceiverStatusStore>(), prefs, rxBus, dateUtil, aapsLogger)
    }

    private fun name(argument: Any?): String = if (argument is Array<*>) argument.joinToString() else argument.toString()
    private fun look() = runBlocking { sut.look() }

    @Test
    fun `a goal finishes with its last task, and the next one starts, without the network`() {
        look()
        assertThat(goals[0].isStarted).isTrue()
        done += "a"
        look()
        assertThat(goals[0].isAccomplished).isFalse()
        done += "b"
        look()
        assertThat(goals[0].isAccomplished).isTrue()
        assertThat(goals[1].isStarted).isTrue()
        assertThat(goals[1].isAccomplished).isFalse()
        assertThat(goals[2].isStarted).isFalse()
        runBlocking { verify(clock, never()).ntpTime(any()) }
    }

    @Test
    fun `a goal that lasts some days starts only with the time of the network`() {
        done += listOf("a", "b", "c", "d")
        look()
        assertThat(goals[1].isAccomplished).isTrue()
        assertThat(goals[2].isStarted).isFalse()
        assertThat(sut.waitsForClock).isTrue()

        networkTime = now
        now += 60_000L
        look()
        assertThat(goals[2].startedOn).isEqualTo(networkTime)
        assertThat(goals[2].isAccomplished).isFalse()
        assertThat(sut.waitsForClock).isFalse()
    }

    @Test
    fun `the clock of the phone alone never ends the days of a goal`() {
        done += listOf("a", "b", "c", "d")
        networkTime = now
        look()
        // By the phone more than a week is over, by the network six days are
        stored.keys.filter { "week" in it && "tarted" in it }.forEach { stored[it] = now - 8 * day }
        networkTime = now - 2 * day
        look()
        assertThat(goals[2].isAccomplished).isFalse()
        // No answer: it waits
        networkTime = null
        look()
        assertThat(goals[2].isAccomplished).isFalse()
        assertThat(sut.waitsForClock).isTrue()

        networkTime = now
        now += 60_000L
        look()
        assertThat(goals[2].isAccomplished).isTrue()
        assertThat(goals[3].isStarted).isTrue()
        assertThat(goals[3].isAccomplished).isFalse()
    }

    @Test
    fun `the days are over, but not the other task`() {
        done += listOf("a", "b", "c")
        networkTime = now
        look()
        stored.keys.filter { "week" in it && "tarted" in it }.forEach { stored[it] = now - 8 * day }
        look()
        assertThat(goals[2].isAccomplished).isFalse()
    }
}
