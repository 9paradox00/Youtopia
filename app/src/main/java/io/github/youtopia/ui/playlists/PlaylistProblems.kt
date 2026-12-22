package io.github.youtopia.ui.playlists

import android.content.res.Resources
import io.github.youtopia.R
import io.github.youtopia.data.PlaylistRefused

/** Why the playlist is still there. */
fun Throwable.removalProblem(resources: Resources): String {
    if (this !is PlaylistRefused) return resources.getString(R.string.playlist_not_removed)
    val problem = resources.getString(R.string.playlist_removal_refused)
    return if (reason == null) problem else "$problem\n$reason"
}

/** Why there's no new playlist. */
fun Throwable.creationProblem(resources: Resources): String {
    if (this !is PlaylistRefused) return resources.getString(R.string.playlist_not_created)
    val advice = resources.getString(R.string.playlist_refused)
    return if (reason == null) advice else "$advice\n$reason"
}
