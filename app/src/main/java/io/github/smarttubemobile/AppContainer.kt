package io.github.smarttubemobile

import android.content.Context
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.smarttubemobile.data.StreamRepository
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.settings.SettingsRepository

/** Everything that lives as long as the app, created on first use. */
class AppContainer(private val context: Context) {
    private val core by lazy { YouTubeServiceManager.instance() }

    val youTube by lazy { YouTubeRepository(core.contentService, core.mediaItemService) }
    val streams by lazy { StreamRepository(core) }
    val settings by lazy { SettingsRepository(context) }
}
