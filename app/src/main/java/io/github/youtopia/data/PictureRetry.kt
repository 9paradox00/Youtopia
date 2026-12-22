package io.github.youtopia.data

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.IOException

/**
 * Has Coil load a picture again once the network is back, as long as it's still on screen. Otherwise what was scrolled
 * to without a connection would stay empty until it's scrolled away and back.
 */
class PictureRetry(private val isOnline: Flow<Boolean>) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        var pause = FIRST_PAUSE_MS
        repeat(RETRIES) {
            val result = chain.proceed()
            // An answer from the server, even a refusal, comes as another exception.
            val isLost = result is ErrorResult && result.throwable is IOException && chain.request.data.toString().startsWith("http")
            if (!isLost) return result
            // The system doesn't notice at once that the network is gone.
            delay(pause)
            pause *= 2
            isOnline.first { it }
        }
        return chain.proceed()
    }

    private companion object {
        const val RETRIES = 5
        const val FIRST_PAUSE_MS = 1_000L
    }
}
