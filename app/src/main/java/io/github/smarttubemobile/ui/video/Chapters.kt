package io.github.smarttubemobile.ui.video

import io.github.smarttubemobile.data.Chapter

/** Where to go from [positionMs], null if there's no such chapter. Back means to the beginning of the current one first. */
fun List<Chapter>.from(positionMs: Long, forward: Boolean): Chapter? =
    if (forward) firstOrNull { it.startMs > positionMs }
    else lastOrNull { it.startMs <= positionMs - JUST_STARTED_MS } ?: firstOrNull()

private const val JUST_STARTED_MS = 3_000L
