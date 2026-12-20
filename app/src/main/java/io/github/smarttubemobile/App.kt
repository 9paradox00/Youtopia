package io.github.smarttubemobile

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkFetcher
import coil3.request.crossfade
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.sharedutils.rx.RxHelper
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.UrlConnectionNetworkClient
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.player.PlayerSettings
import io.github.smarttubemobile.player.VideoPlayer

class App : Application(), SingletonImageLoader.Factory {
    val youTube by lazy { YouTubeRepository() }
    val accounts by lazy { AccountRepository() }
    val playerSettings by lazy { PlayerSettings(this) }
    val player by lazy { VideoPlayer(this, youTube, playerSettings) }

    override fun onCreate() {
        super.onCreate()

        RxHelper.setupGlobalErrorHandler()
        // Must run before any call to the core: gives it a context, its storage and the language.
        GlobalPreferences.instance(this)
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(NetworkFetcher.Factory(networkClient = { UrlConnectionNetworkClient() })) }
            .crossfade(true)
            .build()
}
