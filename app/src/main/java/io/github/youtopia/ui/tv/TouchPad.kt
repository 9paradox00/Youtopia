package io.github.youtopia.ui.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.outlinedGlass
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.play
import kotlin.math.abs
import kotlinx.coroutines.launch

enum class Way { Up, Down, Left, Right }

/** Counts the steps a finger makes over the pad: one for each [step] it goes, in the direction it goes the most. */
internal class PadSteps(private val step: Float) {
    private var left = Offset.Zero
    var hasMoved = false
        private set

    /** @return null until there's enough of it for a step */
    fun move(by: Offset): Way? {
        left += by
        // The first comes sooner, for a short swipe to be enough.
        if (maxOf(abs(left.x), abs(left.y)) < if (hasMoved) step else step / 2) return null
        val way = if (abs(left.x) > abs(left.y)) (if (left.x > 0) Way.Right else Way.Left) else if (left.y > 0) Way.Down else Way.Up
        // What it has strayed to the side doesn't add up.
        left = Offset.Zero
        hasMoved = true
        return way
    }
}

/**
 * In place of the ring of arrows, so as not to look at the phone: each step of the finger moves, a tap is OK.
 *
 * @param ways what each of them does, for those who can't see
 */
@Composable
fun TouchPad(
    description: String,
    ways: Map<Way, String>,
    onWay: (Way) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val way by rememberUpdatedState(onWay)
    val tap by rememberUpdatedState(onTap)
    val scope = rememberCoroutineScope()
    val glow = remember { Animatable(0f) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    GlassSurface(
        modifier
            .semantics {
                contentDescription = description
                onClick { tap(); true }
                customActions = ways.map { (to, name) -> CustomAccessibilityAction(name) { way(to); true } }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    finger = down.position
                    scope.launch { glow.snapTo(1f) }
                    val steps = PadSteps(STEP.toPx())
                    var far = Offset.Zero
                    var isLifted = false
                    while (true) {
                        val change = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        if (!change.pressed) {
                            isLifted = true
                            break
                        }
                        finger = change.position
                        far += change.positionChange()
                        steps.move(change.positionChange())?.let {
                            haptic.play(Touch.Choice)
                            way(it)
                        }
                        change.consume()
                    }
                    scope.launch { glow.animateTo(0f) }
                    if (isLifted && !steps.hasMoved && far.getDistance() < viewConfiguration.touchSlop) {
                        haptic.play(Touch.Key)
                        tap()
                    }
                }
            },
        shape = panelShape(36.dp),
        style = outlinedGlass(),
    ) {
        Box(
            Modifier.matchParentSize().drawBehind {
                if (glow.value > 0f) drawRect(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f * glow.value), Color.Transparent), finger, 90.dp.toPx()),
                )
            },
            Alignment.Center,
        ) { content() }
    }
}

private val STEP = 44.dp
