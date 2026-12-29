package app.aaps.di.metro

import app.aaps.plugins.source.di.SourceMetroGraph
import app.aaps.plugins.source.notificationreader.NotificationCollectorService
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * The notification reader service must get its fields from the graph.
 * The graph is opened from the root rather than built directly, because it is a `@GraphExtension` and
 * that is the only way to reach one.
 */
class SourceGraphTest {

    private fun graph(): SourceMetroGraph = testRoot().sourceGraph

    @Test
    fun `the source member injector is the notification reader service`() {
        assertThat(graph().memberInjectors.keys).containsExactly(NotificationCollectorService::class)
    }
}
