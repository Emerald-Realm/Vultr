package voice.app.di

import android.app.Application
import dev.zacsweers.metro.HasMemberInjections
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.createGraphFactory
import voice.core.common.rootGraph
import voice.core.initializer.AppInitializer

@HasMemberInjections
open class App : Application() {
    @Inject
    lateinit var appInitializers: Set<AppInitializer>

    override fun onCreate() {
        super.onCreate()

        voice.core.data.store
            .initializeInterfaceMode(this)

        rootGraph =
            createGraph()
                .also { graph ->
                    graph.inject(this)
                }

        appInitializers.forEach {
            it.onAppStart()
        }
    }

    open fun createGraph(): AppGraph = createGraphFactory<ProductionAppGraph.Factory>().create(this)
}
