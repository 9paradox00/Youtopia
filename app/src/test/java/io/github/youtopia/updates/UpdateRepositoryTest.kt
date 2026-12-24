package io.github.youtopia.updates

import android.app.Application
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateRepositoryTest {
    private val next = AppUpdate(versionCode = 3, versionName = "0.3.0", sizeBytes = 10)
    private val clock = TestTimeSource()
    private var checks = 0
    private var latest: suspend () -> AppUpdate = { next }
    private var installer: suspend ((UpdateState) -> Unit) -> Unit = {}

    private val updates = UpdateRepository(
        installed = 2,
        scope = CoroutineScope(Dispatchers.Unconfined),
        latest = { checks++; latest() },
        installer = { _, onStep -> installer(onStep) },
        clock = clock,
    )

    @Test
    fun onlyNewerVersionIsOffered() {
        for ((code, state) in listOf(1 to UpdateState.UpToDate, 2 to UpdateState.UpToDate, 3 to UpdateState.Available(next))) {
            latest = { next.copy(versionCode = code) }
            updates.check()
            assertEquals(state, updates.state.value)
        }
    }

    @Test
    fun isCheckedOnceInAWhile() {
        updates.checkIfDue()
        updates.checkIfDue()
        assertEquals(1, checks)
        clock += 7.hours
        updates.checkIfDue()
        assertEquals(2, checks)
    }

    @Test
    fun failedCheckIsRepeatedAndForgetsNothing() {
        latest = { throw IOException() }
        updates.checkIfDue()
        assertEquals(UpdateState.Unknown(isFailed = true), updates.state.value)
        latest = { next }
        updates.checkIfDue()
        assertEquals(UpdateState.Available(next), updates.state.value)
        latest = { throw IOException() }
        updates.check()
        assertEquals(UpdateState.Available(next), updates.state.value)
    }

    @Test
    fun isDownloadedAndInstalled() {
        val gate = CompletableDeferred<Unit>()
        installer = { onStep ->
            onStep(UpdateState.Downloading(next, 0.5f))
            assertEquals(UpdateState.Downloading(next, 0.5f), updates.state.value)
            onStep(UpdateState.Installing(next))
            gate.await()
        }
        updates.check()
        updates.install()
        assertEquals(UpdateState.Installing(next), updates.state.value)
        // Too late.
        updates.cancel()
        assertEquals(UpdateState.Installing(next), updates.state.value)
        gate.complete(Unit)
    }

    @Test
    fun cancelledDownloadIsOfferedAgain() {
        var late: (UpdateState) -> Unit = {}
        installer = { onStep -> late = onStep; awaitCancellation() }
        updates.check()
        updates.install()
        updates.cancel()
        late(UpdateState.Downloading(next, 0.9f))
        assertEquals(UpdateState.Available(next), updates.state.value)
    }

    @Test
    fun questionLeftUnansweredCanBeCancelled() {
        installer = { onStep -> onStep(UpdateState.Asking(next)); awaitCancellation() }
        updates.check()
        updates.install()
        assertEquals(UpdateState.Asking(next), updates.state.value)
        updates.cancel()
        assertEquals(UpdateState.Available(next), updates.state.value)
        installer = {}
        updates.install()
        assertEquals(UpdateState.UpToDate, updates.state.value)
    }

    @Test
    fun failureIsToldAndRefusalIsNot() {
        updates.check()
        installer = { throw IOException() }
        updates.install()
        assertEquals(UpdateState.Available(next, isFailed = true), updates.state.value)
        installer = { throw InstallDeclinedException() }
        updates.install()
        assertEquals(UpdateState.Available(next), updates.state.value)
    }

    @Test
    fun versionIsReadAsPublished() {
        val text = """{"versionCode": 3, "versionName": "0.3.0", "sizeBytes": 10, "notes": "a\nb", "later": 1}"""
        assertEquals(next.copy(notes = "a\nb"), ReleaseSource.parse(text))
        assertEquals("a\nb", ReleaseSource.parse(text).notesIn("ru"))
        val inTwo = ReleaseSource.parse(text.replace("\"later\": 1", "\"notesByLanguage\": {\"ru\": \"а\", \"en\": \"b\"}"))
        assertEquals(listOf("а", "b", "b"), listOf("ru", "en", "de").map(inTwo::notesIn))
    }

    @Test
    fun profileIsReadWhenThere() {
        val text = """{"versionCode": 3, "versionName": "0.3.0", "sizeBytes": 10, "profileSizeBytes": 7}"""
        assertEquals(next.copy(profileSizeBytes = 7), ReleaseSource.parse(text))
    }

    @Test
    fun onlyChangesAreDownloadedWhenThereIsAPatch() {
        val text = """{"versionCode": 3, "versionName": "0.3.0", "sizeBytes": 10, "patches": [{"from": 2, "sizeBytes": 4}]}"""
        val update = ReleaseSource.parse(text)
        assertEquals(AppUpdate.Patch(from = 2, sizeBytes = 4), update.patchFrom(installed = 2))
        assertEquals(4, update.downloadBytes(installed = 2))
        assertEquals(null, update.patchFrom(installed = 1))
        assertEquals(10, update.downloadBytes(installed = 1))
    }
}
