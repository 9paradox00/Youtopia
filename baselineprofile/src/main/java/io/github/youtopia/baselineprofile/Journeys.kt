package io.github.youtopia.baselineprofile

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

/*
 * What people do most in the app, for the profiles and the measurements. The words are those of the Russian and the
 * English interface.
 */

const val PACKAGE = "io.github.youtopia"

private const val TAG = "Journeys"

private const val WAIT_MS = 20_000L

/** A video anyone can watch, with comments, chapters and a long list of others. */
const val VIDEO_LINK = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"

private fun words(vararg words: String): Pattern = Pattern.compile(words.joinToString("|") { Pattern.quote(it) })

/** The line under a card's title: the channel, the views and how long ago, apart. */
private val CardLine = By.textContains(" • ")

/** From the home screen to the first videos of the feed. */
fun MacrobenchmarkScope.startToFeed() {
    pressHome()
    startActivityAndWait()
    device.wait(Until.hasObject(CardLine), WAIT_MS)
}

/** From a link to the video playing. */
fun MacrobenchmarkScope.startFromLink() {
    pressHome()
    startActivityAndWait(
        Intent(Intent.ACTION_VIEW, Uri.parse(VIDEO_LINK)).setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    device.wait(Until.hasObject(By.text(words("Комментарии", "Comments"))), WAIT_MS)
}

private fun MacrobenchmarkScope.list(): UiObject2? = device.wait(Until.findObject(By.scrollable(true)), WAIT_MS)

/** The list is found anew each time: Compose may replace what UI Automator sees of it. */
private fun MacrobenchmarkScope.fling(direction: Direction, times: Int) {
    repeat(times) {
        val list = list() ?: run { Log.w(TAG, "No list to fling"); return }
        // Away from the edges, where the system takes swipes for its gestures.
        list.setGestureMargin(device.displayWidth / 5)
        val started = System.currentTimeMillis()
        list.fling(direction)
        device.waitForIdle()
        Log.i(TAG, "Flung $direction in ${System.currentTimeMillis() - started} ms")
    }
}

fun MacrobenchmarkScope.scrollFeed() {
    fling(Direction.DOWN, 4)
    fling(Direction.UP, 2)
}

/** Opens the first video of the feed, its controls and its settings, and goes through the videos under it. */
fun MacrobenchmarkScope.watchFromFeed() {
    device.wait(Until.findObject(CardLine), WAIT_MS)?.click() ?: return
    device.wait(Until.hasObject(By.text(words("Комментарии", "Comments"))), WAIT_MS)
    Thread.sleep(3_000)
    // The picture is at the top: a touch shows the controls.
    device.click(device.displayWidth / 2, device.displayWidth * 9 / 32)
    device.wait(Until.findObject(By.desc(words("Настройки воспроизведения", "Playback settings"))), 3_000)?.let {
        it.click()
        Thread.sleep(1_500)
        device.pressBack()
        Thread.sleep(800)
    }
    fling(Direction.DOWN, 3)
    device.wait(Until.findObject(By.text(words("Комментарии", "Comments"))), 2_000)?.let {
        it.click()
        Thread.sleep(2_500)
        device.pressBack()
    }
    device.pressBack()
    device.waitForIdle()
}

fun MacrobenchmarkScope.watchShorts() {
    device.wait(Until.findObject(By.text("Shorts")), WAIT_MS)?.click() ?: return
    Thread.sleep(4_000)
    repeat(3) {
        device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 20)
        Thread.sleep(2_500)
    }
    // Any of them opens the way through all.
    device.click(device.displayWidth / 6, device.displayHeight / 2)
    if (device.wait(Until.hasObject(By.desc(words("Комментарии", "Comments"))), WAIT_MS)) {
        repeat(4) {
            Thread.sleep(3_000)
            device.swipe(device.displayWidth / 2, device.displayHeight * 2 / 3, device.displayWidth / 2, device.displayHeight / 3, 8)
        }
        Thread.sleep(3_000)
        device.findObject(By.desc(words("Комментарии", "Comments")))?.click()
        Thread.sleep(2_500)
        device.pressBack()
        Thread.sleep(1_000)
        device.pressBack()
        device.waitForIdle()
    }
    device.wait(Until.findObject(By.text(words("Главная", "Home"))), WAIT_MS)?.click()
    device.waitForIdle()
}

fun MacrobenchmarkScope.search() {
    device.wait(Until.findObject(By.desc(words("Поиск", "Search"))), WAIT_MS)?.click() ?: return
    device.wait(Until.findObject(By.focused(true)), WAIT_MS)?.text = "blender open movie"
    device.pressEnter()
    device.wait(Until.hasObject(CardLine), WAIT_MS)
    fling(Direction.DOWN, 3)
    device.pressBack()
    device.pressBack()
    device.waitForIdle()
}

fun MacrobenchmarkScope.openAccount() {
    device.wait(Until.findObject(By.desc(words("Аккаунт и настройки", "Account and settings"))), WAIT_MS)?.click() ?: return
    Thread.sleep(1_500)
    fling(Direction.DOWN, 2)
    device.pressBack()
    device.waitForIdle()
}
