package io.github.youtopia

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.ConnectivityChecker
import coil3.network.NetworkFetcher
import coil3.request.crossfade
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.sharedutils.rx.RxHelper
import io.github.youtopia.data.PictureRetry
import io.github.youtopia.data.UrlConnectionNetworkClient

class App : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Otherwise an error the core doesn't handle on one of its threads takes the app down.
        RxHelper.setupGlobalErrorHandler()
        // Must come before any call to the core: gives it a context, its storage and the language.
        GlobalPreferences.instance(this)
        container = AppContainer(this)
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(PictureRetry(container.isOnline))
                // Coil's own check would pass the lack of a network off as the server's refusal.
                add(NetworkFetcher.Factory({ UrlConnectionNetworkClient(container.httpStack::open) }, connectivityChecker = { ConnectivityChecker.ONLINE }))
            }
            .crossfade(true)
            .build()
}

/** Brings the app back as it was. */
fun Context.openAppIntent(): PendingIntent {
    val intent = checkNotNull(packageManager.getLaunchIntentForPackage(packageName))
        .setPackage(null)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

val Context.appContainer: AppContainer get() = (applicationContext as App).container
