package io.github.youtopia.tv

import org.json.JSONArray
import org.json.JSONObject

/** What a TV tells of itself, see [TvSession]. */
sealed interface TvEvent {
    /** @property videoId null if nothing is on */
    data class NowPlaying(val videoId: String?, val progress: TvProgress?) : TvEvent

    data class Progress(val progress: TvProgress) : TvEvent

    /** @property percent of the loudest */
    data class Volume(val percent: Int, val isMuted: Boolean) : TvEvent

    data class Neighbours(val hasPrevious: Boolean, val hasNext: Boolean) : TvEvent

    /** YouTube's own app shows them, SmartTube doesn't. */
    data class Ad(val isOn: Boolean, val canSkip: Boolean) : TvEvent

    /** The app on the TV has been closed, or the TV turned off. */
    data object Gone : TvEvent

    companion object {
        /** @return null for what there's no use for here */
        internal fun read(event: JSONArray): TvEvent? {
            val told = event.optJSONObject(1) ?: JSONObject()
            return when (event.optString(0)) {
                "nowPlaying" -> NowPlaying(told.optString("videoId").ifEmpty { null }, TvProgress.read(told))
                "onStateChange" -> TvProgress.read(told)?.let(::Progress)
                "onVolumeChanged" -> told.optString("volume").toIntOrNull()?.let { Volume(it.coerceIn(0, 100), told.optString("muted") == "true") }
                "onHasPreviousNextChanged" -> Neighbours(told.optString("hasPrevious") == "true", told.optString("hasNext") == "true")
                "adPlaying", "onAdStateChange" -> Ad(isOn = told.optString("adState").toIntOrNull() in AD_IS_ON, canSkip = told.optString("isSkipEnabled") == "true")
                "loungeScreenDisconnected" -> Gone
                else -> null
            }
        }

        /** Playing, paused or loading. */
        private val AD_IS_ON = 1..3
    }
}

/** @property durationMs 0 if it isn't known */
data class TvProgress(val state: State, val positionMs: Long, val durationMs: Long) {
    enum class State { Playing, Paused, Loading, Ended, Idle, Ad }

    companion object {
        internal fun read(told: JSONObject): TvProgress? {
            val state = when (told.optString("state").toIntOrNull() ?: return null) {
                0 -> State.Ended
                1 -> State.Playing
                2 -> State.Paused
                3, 5 -> State.Loading
                AD -> State.Ad
                else -> State.Idle
            }
            return TvProgress(state, told.ms("currentTime"), told.ms("duration"))
        }

        private const val AD = 1081

        private fun JSONObject.ms(name: String) = ((optString(name).toDoubleOrNull() ?: 0.0) * 1000).toLong().coerceAtLeast(0)
    }
}
