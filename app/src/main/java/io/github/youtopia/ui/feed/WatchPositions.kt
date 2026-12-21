package io.github.youtopia.ui.feed

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.youtopia.data.WatchPosition

/** Where videos were left on this device, by their ids. Read as late as possible: they change while a video plays. */
val LocalWatchPositions = staticCompositionLocalOf<State<Map<String, WatchPosition>>> { mutableStateOf(emptyMap()) }
