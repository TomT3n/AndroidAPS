package app.aaps.di.metro

import androidx.work.ListenableWorker
import app.aaps.core.objects.workflow.MetroWorkerCreator
import app.aaps.core.objects.workflow.WorkerKey
import app.aaps.implementation.maintenance.ImportExportPrefsImpl
import app.aaps.implementation.receivers.KeepAliveWorker
import app.aaps.implementation.scenes.SceneExpiryWorker
import app.aaps.plugins.aps.loop.runningMode.RunningModeExpiryScheduler
import app.aaps.plugins.aps.loop.runningMode.RunningModeExpiryWorker
import dev.zacsweers.metro.GraphExtension
import dev.zacsweers.metro.IntoMap
import dev.zacsweers.metro.Provides
import kotlin.reflect.KClass

/**
 * This graph exists to answer one question: can Metro build an Android entry point that the framework
 * constructs for us? A worker is the hardest of the four, because WorkManager holds the constructor
 * call and only hands over a class name at runtime. The answer is the map below - a real compile-time
 * `@IntoMap` multibinding keyed by worker class, which [MetroWorkerFactory] looks up.
 * This is a graph extension of [AppRootGraph], so it declares only what it adds: the app-wide
 * dependencies live once in the root and are inherited, and its factory takes no arguments.
 */
@GraphExtension
interface AppWorkersGraph {

    val runningModeExpiryScheduler: RunningModeExpiryScheduler

    /** Every Metro-wired worker, keyed by its class. [MetroWorkerFactory] matches on the class name. */
    val workerCreators: Map<KClass<out ListenableWorker>, MetroWorkerCreator>

    @Provides
    @IntoMap
    @WorkerKey(RunningModeExpiryWorker::class)
    fun bindRunningModeExpiryWorker(factory: RunningModeExpiryWorker.Factory): MetroWorkerCreator = factory

    @Provides
    @IntoMap
    @WorkerKey(KeepAliveWorker::class)
    fun bindKeepAliveWorker(factory: KeepAliveWorker.Factory): MetroWorkerCreator = factory

    @Provides
    @IntoMap
    @WorkerKey(SceneExpiryWorker::class)
    fun bindSceneExpiryWorker(factory: SceneExpiryWorker.Factory): MetroWorkerCreator = factory

    @Provides
    @IntoMap
    @WorkerKey(ImportExportPrefsImpl.CsvExportWorker::class)
    fun bindCsvExportWorker(f: ImportExportPrefsImpl.CsvExportWorker.Factory): MetroWorkerCreator = f

    @Provides
    @IntoMap
    @WorkerKey(ImportExportPrefsImpl.ApsResultExportWorker::class)
    fun bindApsResultExportWorker(
        f: ImportExportPrefsImpl.ApsResultExportWorker.Factory
    ): MetroWorkerCreator = f
}
