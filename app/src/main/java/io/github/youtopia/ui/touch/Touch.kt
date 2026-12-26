package io.github.youtopia.ui.touch

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * What the finger feels, by what has happened: the same everywhere for the same thing, and the stronger the more it
 * matters. It comes along with what's seen, only in answer to the user, and never from scrolling.
 *
 * How each of them feels is up to the system, so it's like in other apps, and as good as the phone's motor can do.
 *
 * See https://developer.android.com/develop/ui/views/haptics/haptics-principles
 */
enum class Touch(val type: HapticFeedbackType) {
    /** Anything that opens, closes or does something. The most frequent one, so it's light. */
    Press(HapticFeedbackType.ContextClick),

    /** The main buttons of the player, firm like real ones: they're pressed without looking. */
    Key(HapticFeedbackType.VirtualKey),

    /** One of several has been chosen, or passed on the way: a tab, a speed, a chapter under the finger. */
    Choice(HapticFeedbackType.SegmentTick),

    /** One of very many has been passed, like a frame of the video. Hardly felt. */
    Notch(HapticFeedbackType.SegmentFrequentTick),
    On(HapticFeedbackType.ToggleOn),
    Off(HapticFeedbackType.ToggleOff),

    /** Something that matters is done: a like, a subscription, a download. */
    Done(HapticFeedbackType.Confirm),

    /** It hasn't worked. */
    Refused(HapticFeedbackType.Reject),

    /** Held long enough. */
    Hold(HapticFeedbackType.LongPress),

    /** Pulled far enough: let go now, and it happens. */
    Threshold(HapticFeedbackType.GestureThresholdActivate),
}

fun HapticFeedback.play(touch: Touch) = performHapticFeedback(touch.type)

/** The same action, felt when it's done by a press. */
@Composable
fun (() -> Unit).felt(touch: Touch = Touch.Press): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return {
        haptic.play(touch)
        this()
    }
}

/** The same change of a switch, felt when it's made by a press. */
@Composable
fun ((Boolean) -> Unit).feltAsSwitch(): (Boolean) -> Unit {
    val haptic = LocalHapticFeedback.current
    return {
        haptic.play(if (it) Touch.On else Touch.Off)
        this(it)
    }
}

/**
 * What everything inside is felt with. The system's own switch for it is heeded anyway.
 *
 * @param isEnabled the app's switch
 */
@Composable
fun TouchSettings(isEnabled: Boolean, content: @Composable () -> Unit) {
    val system = LocalHapticFeedback.current
    val context = LocalContext.current
    val isCrisp = remember { context.getSystemService(Vibrator::class.java).isCrisp() }
    val haptic = remember(system, isEnabled, isCrisp) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                if (isEnabled && (isCrisp || hapticFeedbackType in RARE)) system.performHapticFeedback(hapticFeedbackType)
            }
        }
    }
    // Switched on, it shows itself at once: the press was still made without it.
    var wasEnabled by remember { mutableStateOf(isEnabled) }
    LaunchedEffect(haptic) {
        if (isEnabled && !wasEnabled) haptic.play(Touch.On)
        wasEnabled = isEnabled
    }
    CompositionLocalProvider(LocalHapticFeedback provides haptic, content = content)
}

/** A simple motor only buzzes, and that at every press is worse than nothing. */
private fun Vibrator.isCrisp(): Boolean = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
        areEffectsSupported(VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_CLICK).none { it == Vibrator.VIBRATION_EFFECT_SUPPORT_NO }
    // The nearest that older ones tell.
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> hasAmplitudeControl()
    else -> false
}

/** What's worth even a buzz. */
private val RARE = setOf(Touch.Hold.type, Touch.Refused.type)
