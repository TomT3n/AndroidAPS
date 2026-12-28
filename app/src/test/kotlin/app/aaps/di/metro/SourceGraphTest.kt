package app.aaps.di.metro

import app.aaps.plugins.source.XdripSourcePlugin
import app.aaps.plugins.source.di.SourceMetroGraph
import app.aaps.plugins.source.notificationreader.NotificationCollectorService
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * Every blood-glucose source worker must be registered, under its own class.
 * Nothing is dereferenced here on purpose. Reading the map only builds the assisted factories, not the
 * workers, so no leaf has to be stubbed at all - see [testRoot].
 * The graph is opened from the root rather than built directly, because it is a `@GraphExtension` and
 * that is the only way to reach one.
 */
class SourceGraphTest {

    private fun graph(): SourceMetroGraph = testRoot().sourceGraph

    @Test
    fun `the source worker is registered`() {
        assertThat(graph().workerCreators.keys).containsExactly(XdripSourcePlugin.XdripSourceWorker::class)
    }

    @Test
    fun `the source member injector is the notification reader service`() {
        assertThat(graph().memberInjectors.keys).containsExactly(NotificationCollectorService::class)
    }
}
