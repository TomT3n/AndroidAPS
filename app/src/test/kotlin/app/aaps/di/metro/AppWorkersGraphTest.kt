package app.aaps.di.metro

import app.aaps.implementation.maintenance.ImportExportPrefsImpl
import app.aaps.implementation.receivers.KeepAliveWorker
import app.aaps.implementation.scenes.SceneExpiryWorker
import app.aaps.plugins.aps.loop.runningMode.RunningModeExpiryWorker
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * The app-wide workers Metro builds, keyed by class.
 * Each worker registers itself - `@ContributesIntoMap` plus `@WorkerKey` on its nested
 * `@AssistedFactory` - so nothing central lists them any more, and this is the only place that states
 * which ones exist. Note the contribution targets `AppScope` while this map lives on a graph extension:
 * that it arrives here at all is the thing worth asserting.
 */
class AppWorkersGraphTest {

    @Test
    fun `every app worker wired to Metro is registered under its own class`() {
        assertThat(testRoot().workersGraph.workerCreators.keys).containsExactly(
            RunningModeExpiryWorker::class,
            KeepAliveWorker::class,
            SceneExpiryWorker::class,
            ImportExportPrefsImpl.CsvExportWorker::class,
            ImportExportPrefsImpl.ApsResultExportWorker::class,
        )
    }
}
