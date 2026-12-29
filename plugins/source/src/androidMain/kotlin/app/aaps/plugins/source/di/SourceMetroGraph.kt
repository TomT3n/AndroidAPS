package app.aaps.plugins.source.di

import app.aaps.plugins.source.notificationreader.NotificationCollectorService
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.GraphExtension
import dev.zacsweers.metro.IntoMap
import dev.zacsweers.metro.MembersInjector
import dev.zacsweers.metro.Provides
import kotlin.reflect.KClass

/**
 * Scope marker for the member injectors of this module.
 *
 * The graph is an extension with a scope of its own, not a second root on `AppScope`: two graphs
 * declaring one scope each get their own copy of anything scoped there, silently. `AppScope` means
 * exactly one graph.
 */
abstract class SourceScope private constructor()

/**
 * Metro wiring for the notification reader service. [NotificationCollectorService] cannot use
 * `MetroService`, because it already extends `NotificationListenerService`. It calls the injector
 * itself, which is all `MetroService` does.
 */
@GraphExtension(SourceScope::class)
interface SourceMetroGraph {

    /** Android classes that fill their own fields - here, only the notification reader service. */
    val memberInjectors: Map<KClass<*>, MembersInjector<*>>

    @Provides @IntoMap @ClassKey(NotificationCollectorService::class)
    fun bindNotificationCollectorService(
        injector: MembersInjector<NotificationCollectorService>
    ): MembersInjector<*> = injector
}
