package io.github.youtopia.data

import android.app.Application
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NetworkRetryTest {
    private val isOnline = MutableStateFlow(true)
    private var tries = 0
    private var told = 0

    private suspend fun load(isThere: () -> Boolean) = retryingNetwork(isOnline, onOffline = { told++ }) {
        tries++
        if (isThere()) "details" else throw AppException(AppError.Network, IOException())
    }

    @Test
    fun waitsForTheNetwork() = runTest {
        isOnline.value = false
        val result = async { load { isOnline.value } }
        advanceTimeBy(3_600_000)
        assertFalse(result.isCompleted)
        assertEquals(1 to 1, tries to told)
        isOnline.value = true
        assertEquals("details", result.await())
        assertEquals(2 to 1, tries to told)
    }

    @Test
    fun triesAFewTimesInAWeakNetwork() = runTest {
        val result = async { load { tries == 4 } }
        advanceTimeBy(20_000)
        assertTrue(result.isCompleted)
    }

    @Test
    fun thenWaitsForItToComeBack() = runTest {
        var isThere = false
        val result = async { load { isThere } }
        advanceTimeBy(3_600_000)
        assertEquals(6, tries)
        isThere = true
        isOnline.value = false
        advanceTimeBy(1_000)
        assertFalse(result.isCompleted)
        isOnline.value = true
        assertEquals("details", result.await())
    }

    @Test(expected = AppException::class)
    fun anotherFailureIsThrown() = runTest {
        retryingNetwork(isOnline) { throw AppException(AppError.Unknown) }
    }
}
