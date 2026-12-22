package io.github.youtopia.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PictureRetryTest {
    private val isOnline = MutableStateFlow(true)

    @Test
    fun loadsAgainOnceTheNetworkIsBack() = runTest {
        isOnline.value = false
        val chain = Chain { if (isOnline.value) null else UnknownHostException() }
        val result = async { PictureRetry(isOnline).intercept(chain) }
        advanceTimeBy(3_600_000)
        assertFalse(result.isCompleted)
        assertEquals(1, chain.tries)
        isOnline.value = true
        assertTrue(result.await() is SuccessResult)
        assertEquals(2, chain.tries)
    }

    @Test
    fun givesUpIfTheNetworkIsThereButNothingComes() = runTest {
        val chain = Chain { IOException() }
        assertTrue(PictureRetry(isOnline).intercept(chain) is ErrorResult)
        assertEquals(6, chain.tries)
    }

    @Test
    fun takesTheServersRefusalForAnAnswer() = runTest {
        val chain = Chain { HttpException(NetworkResponse(code = 404)) }
        assertTrue(PictureRetry(isOnline).intercept(chain) is ErrorResult)
        assertEquals(1, chain.tries)
    }

    @Test
    fun doesNotWaitForTheNetworkToReadAFile() = runTest {
        isOnline.value = false
        val chain = Chain("/data/picture.jpg") { IOException() }
        assertTrue(PictureRetry(isOnline).intercept(chain) is ErrorResult)
        assertEquals(1, chain.tries)
    }

    private class Chain(data: String = "https://i.ytimg.com/vi/1/hq.jpg", private val failure: () -> Throwable?) : Interceptor.Chain {
        var tries = 0
            private set
        override val request = ImageRequest.Builder(ApplicationProvider.getApplicationContext<Application>()).data(data).build()
        override val size = Size.ORIGINAL
        override fun withRequest(request: ImageRequest) = this
        override fun withSize(size: Size) = this

        override suspend fun proceed(): ImageResult {
            tries++
            return failure()?.let { ErrorResult(null, request, it) } ?: SuccessResult(ColorImage(), request)
        }
    }
}
