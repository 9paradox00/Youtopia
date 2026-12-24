package io.github.youtopia.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * For the player: its buttons and the seek bar stand for the way a video goes, which is the same in Arabic. The rest of
 * the app turns round. https://m2.material.io/design/usability/bidirectionality.html
 */
@Composable
fun LeftToRight(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
