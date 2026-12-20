package io.github.smarttubemobile.data

import java.io.IOException

/** The core wraps connection errors into others. */
val Throwable.isNetworkError: Boolean
    get() = generateSequence(this) { it.cause }.any { it is IOException }
