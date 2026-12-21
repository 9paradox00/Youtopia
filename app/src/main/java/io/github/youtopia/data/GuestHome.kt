package io.github.youtopia.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * The home feed without an account, for which YouTube recommends nothing: videos like the ones watched on this device,
 * then those popular with everybody.
 *
 * @param watched the ids of the watched videos, the last first
 * @param related what YouTube shows beside a video
 */
class GuestHome(
    private val watched: suspend () -> List<String>,
    private val related: suspend (videoId: String) -> List<Video>,
    private val popular: suspend () -> List<FeedGroup>,
) {
    fun videos(): Flow<List<FeedGroup>> = flow {
        coroutineScope {
            val popular = async { attempt { popular() } }
            val similar = attempt { Trail(watched()).next() }
            similar.getOrNull()?.let { emit(listOf(it)) }

            popular.await().onSuccess { emit(it) }.onFailure { if (similar.getOrNull() == null) throw it }
        }
    }

    /** Goes from the watched videos to similar ones, then to the ones similar to those, and so on. */
    private inner class Trail(watched: List<String>) {
        private val seen = watched.toHashSet()
        private val starts = ArrayDeque(watched.take(MAX_WATCHED))

        suspend fun next(): FeedGroup? {
            while (starts.isNotEmpty()) {
                val from = starts.take(STARTS_AT_ONCE)
                val found = coroutineScope { from.map { async { attempt { related(it).take(MAX_SIMILAR) } } }.awaitAll() }
                // Then it's the network rather than one of the videos, and they can be tried again.
                if (found.all { it.isFailure }) found.first().getOrThrow()

                repeat(from.size) { starts.removeFirst() }
                val videos = mixed(found.map { it.getOrDefault(emptyList()) }).filter { seen.add(it.id) }
                starts += videos.map { it.id }
                if (videos.isNotEmpty()) return FeedGroup(title = null, videos, ::next)
            }
            return null
        }
    }

    private companion object {
        /** Older ones tell little of what the user likes now. */
        const val MAX_WATCHED = 20
        const val STARTS_AT_ONCE = 4
        const val MAX_SIMILAR = 12
    }
}

/** The first of each, then the second of each and so on. */
internal fun <T> mixed(lists: List<List<T>>): List<T> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }

internal suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
