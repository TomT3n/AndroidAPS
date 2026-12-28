package app.aaps.plugins.source.di

import androidx.work.ListenableWorker
import app.aaps.core.objects.workflow.MetroWorkerCreator
import app.aaps.core.objects.workflow.WorkerKey
import app.aaps.plugins.source.XdripSourcePlugin
import app.aaps.plugins.source.notificationreader.NotificationCollectorService
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.GraphExtension
import dev.zacsweers.metro.IntoMap
import dev.zacsweers.metro.MembersInjector
import dev.zacsweers.metro.Provides
import kotlin.reflect.KClass

/**
 * Scope marker for this module's workers and member injectors.
 *
 * The graph is an extension with a scope of its own, not a second root on `AppScope`: two graphs
 * declaring one scope each get their own copy of anything scoped there, silently. `AppScope` means
 * exactly one graph.
 */
abstract class SourceScope private constructor()

/**
 * Metro wiring for the blood-glucose source workers and the notification reader service.
 * [NotificationCollectorService] is a member-injection case rather than a worker, and it cannot use
 * `MetroService`, because it already extends `NotificationListenerService`. It calls the injector
 * itself, which is all `MetroService` does.
 */
@GraphExtension(SourceScope::class)
interface SourceMetroGraph {

    /** Workers this module owns, keyed by class. `MetroWorkerFactory` looks them up by class name. */
    val workerCreators: Map<KClass<out ListenableWorker>, MetroWorkerCreator>

    /** Android classes that fill their own fields - here, only the notification reader service. */
    val memberInjectors: Map<KClass<*>, MembersInjector<*>>

    @Provides @IntoMap @WorkerKey(XdripSourcePlugin.XdripSourceWorker::class)
    fun bindXdripSourceWorker(f: XdripSourcePlugin.XdripSourceWorker.Factory): MetroWorkerCreator = f

    @Provides @IntoMap @ClassKey(NotificationCollectorService::class)
    fun bindNotificationCollectorService(
        injector: MembersInjector<NotificationCollectorService>
    ): MembersInjector<*> = injector
}
