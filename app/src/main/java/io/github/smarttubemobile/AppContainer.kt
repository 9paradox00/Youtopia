package io.github.smarttubemobile

import android.content.Context
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.StreamRepository
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/** Everything that lives as long as the app, created on first use. */
class AppContainer(val context: Context) {
    private val core by lazy { YouTubeServiceManager.instance() }

    /** For work that outlives any screen. */
    private val scope = CoroutineScope(SupervisorJob())

    val youTube by lazy { YouTubeRepository(core.contentService, core.mediaItemService, core.commentsService) }
    val streams by lazy { StreamRepository(core) }
    val accounts by lazy { AccountRepository(core.signInService, scope) }
    val settings by lazy { SettingsRepository(context) }
}
