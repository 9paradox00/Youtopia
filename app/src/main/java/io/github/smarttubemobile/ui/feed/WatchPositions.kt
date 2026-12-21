package io.github.smarttubemobile.ui.feed

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.smarttubemobile.data.WatchPosition

/** Where videos were left on this device, by their ids. Read as late as possible: they change while a video plays. */
val LocalWatchPositions = staticCompositionLocalOf<State<Map<String, WatchPosition>>> { mutableStateOf(emptyMap()) }
