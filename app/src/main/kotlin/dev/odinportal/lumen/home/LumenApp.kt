package dev.odinportal.lumen.home

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dev.odinportal.lumen.home.images.LumenImages

class LumenApp : Application(), SingletonImageLoader.Factory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.crashGuard.installUncaughtHandler()
        graph.registerPlaySessionScreenState()
        graph.discordPresence.registerScreenState(this)
        graph.discordPresence.registerConnectivity(this)
        dev.odinportal.lumen.home.launch.StickLightFade.register(this, graph.stickLightFade)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::graph.isInitialized) graph.onTrimMemory(level)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = LumenImages.newImageLoader(context)

    companion object {
        fun graph(context: Context): AppGraph = (context.applicationContext as LumenApp).graph
    }
}
