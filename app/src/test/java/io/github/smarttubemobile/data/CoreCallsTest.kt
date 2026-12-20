package io.github.smarttubemobile.data

import io.reactivex.Observable
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.net.UnknownHostException

class CoreCallsTest {
    @Test
    fun valueIsReturned() = runTest {
        assertEquals("a", Observable.just("a").awaitCore())
    }

    @Test
    fun nothingIsNull() = runTest {
        assertNull(Observable.error<String>(IllegalStateException("Result is null")).awaitCore())
    }

    @Test
    fun connectionErrorIsNetwork() = runTest {
        assertError(AppError.Network) {
            Observable.error<String>(IllegalStateException(UnknownHostException())).awaitCore()
        }
    }

    @Test
    fun otherErrorIsUnknown() = runTest {
        assertError(AppError.Unknown) { Observable.error<String>(NullPointerException()).awaitCore() }
    }

    @Test
    fun flowEndsWhereCoreHasNothingMore() = runTest {
        val values = Observable.just("a", "b")
            .concatWith(Observable.error(IllegalStateException("Result is null")))
            .asCoreFlow().toList()
        assertEquals(listOf("a", "b"), values)
    }

    @Test
    fun flowReportsConnectionError() = runTest {
        assertError(AppError.Network) {
            Observable.error<String>(RuntimeException(UnknownHostException())).asCoreFlow().toList()
        }
    }

    @Test
    fun errorIsFoundAmongCauses() {
        val error = RuntimeException(AppException(AppError.VideoUnavailable("Private")))
        assertEquals(AppError.VideoUnavailable("Private"), error.toAppError())
        assertEquals(AppError.Network, RuntimeException(UnknownHostException()).toAppError())
        assertEquals("RuntimeException <- UnknownHostException", RuntimeException(UnknownHostException("x")).safeDescription)
    }

    private suspend fun assertError(expected: AppError, block: suspend () -> Unit) {
        try {
            block()
            fail("No error")
        } catch (e: AppException) {
            assertEquals(expected, e.error)
        }
    }
}
