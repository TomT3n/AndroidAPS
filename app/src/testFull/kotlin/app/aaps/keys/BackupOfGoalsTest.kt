package app.aaps.keys

import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.maintenance.Prefs
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.keys.interfaces.NonPreferenceKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.implementation.maintenance.PreferenceImportApplier
import app.aaps.implementation.maintenance.migration.FileKeyValueStore
import app.aaps.implementation.maintenance.migration.InsulinMigration
import app.aaps.implementation.maintenance.migration.PreferenceMigrations
import app.aaps.implementation.sharedPreferences.PreferenceKeyResolverFactory
import app.aaps.plugins.constraints.objectives.keys.ObjectivesBooleanComposedKey
import app.aaps.plugins.constraints.objectives.keys.ObjectivesLongComposedKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** A lost phone: the finished goals and the answers of the exam come back from a backup, on a phone that has nothing. */
class BackupOfGoalsTest {

    private val keys: List<NonPreferenceKey> = ObjectivesLongComposedKey.entries + ObjectivesBooleanComposedKey.entries

    @Test
    fun `the goals are in a backup`() = assertThat(keys.filterNot { it.exportable }).isEmpty()

    @Test
    fun `an empty phone gets the goals back`() = runTest {
        val preferences: Preferences = mock()
        val active: ActivePlugin = mock()
        val config: Config = mock()
        whenever(preferences.getAllKeys()).thenReturn(keys)
        whenever(active.getPluginsList()).thenReturn(arrayListOf())
        whenever(config.APS).thenReturn(true)
        val phone = FileKeyValueStore(emptyMap())
        val applier = PreferenceImportApplier(
            phone, preferences, PreferenceKeyResolverFactory(preferences, active), config, mock(), mock(),
            PreferenceMigrations(mock(), config, mock(), mock(), mock()), InsulinMigration(mock(), mock(), mock()), mock()
        )
        val backup = mapOf(
            "Objectives_started_config" to "1700000000000",
            "Objectives_accomplished_config" to "1700000600000",
            "Objectives_accomplished_exam" to "1700700000000",
            "ExamTask_prerequisites" to "true"
        )

        applier.apply(Prefs(backup, mutableMapOf()), keepPumpSettings = false)

        assertThat(phone.getAll().filterKeys { it in backup }.mapValues { it.value.toString() }).isEqualTo(backup)
    }
}
