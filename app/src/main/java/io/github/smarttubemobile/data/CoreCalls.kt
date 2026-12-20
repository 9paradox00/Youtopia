package io.github.smarttubemobile.data

import io.reactivex.Observable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.rx2.awaitFirstOrNull
import kotlinx.coroutines.withContext
import java.io.IOException

/*
 * The core's calls are Observables that do their work on the thread that subscribes, so they're subscribed to on the
 * IO dispatcher. The core doesn't return nothing, it throws an IllegalStateException instead. It throws one for
 * connection errors as well, but those have an IOException among the causes.
 */

/** The first value, null if the core has nothing to return. Throws an [AppException] if it fails. */
internal suspend fun <T : Any> Observable<T>.awaitCore(): T? = withContext(Dispatchers.IO) {
    try {
        awaitFirstOrNull()
    } catch (e: CancellationException) {
        throw e // an IllegalStateException as well
    } catch (e: Exception) {
        coreFailure(e)?.let { throw it }
        null
    }
}

/** All the values. Completes early if the core has nothing more, throws an [AppException] if it fails. */
internal fun <T : Any> Observable<T>.asCoreFlow(): Flow<T> = asFlow()
    .catch { e -> coreFailure(e)?.let { throw it } }
    .flowOn(Dispatchers.IO)

/** Null for the core's way to return nothing. */
private fun coreFailure(e: Throwable): AppException? = when {
    e is CancellationException -> throw e
    generateSequence(e) { it.cause }.any { it is IOException } -> AppException(AppError.Network, e)
    e is IllegalStateException -> null
    else -> AppException(AppError.Unknown, e)
}
