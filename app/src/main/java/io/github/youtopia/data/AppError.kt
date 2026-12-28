package io.github.youtopia.data

import java.io.IOException

/** What went wrong, as far as the user is concerned. */
sealed interface AppError {
    /** No connection to YouTube. */
    data object Network : AppError

    /**
     * @property reason YouTube's explanation in the user's language, if it gave one
     * @property needsAccount whether YouTube asks to sign in: for the age, or since it takes the guest for a robot
     */
    data class VideoUnavailable(val reason: String?, val needsAccount: Boolean = false) : AppError

    /** YouTube has answered, but with nothing where there should be something. */
    data object NoVideos : AppError

    data object Unknown : AppError
}

/** An [IOException], so that a media source may report it as its own. */
class AppException(val error: AppError, cause: Throwable? = null) : IOException(error.toString(), cause)

/**
 * YouTube hasn't done what it was asked for.
 *
 * @property reason its explanation in the user's language, if it gave one
 */
class Refused(val reason: String?) : IOException()

fun Throwable.toAppError(): AppError {
    val chain = generateSequence(this) { it.cause }
    return chain.filterIsInstance<AppException>().firstOrNull()?.error
        ?: if (chain.any { it is IOException }) AppError.Network else AppError.Unknown
}

/**
 * For the log: the classes of the exception and its causes. Their messages stay out, the core puts tokens, codes and
 * signed addresses there.
 */
val Throwable.safeDescription: String
    get() = generateSequence(this) { it.cause }.joinToString(" <- ") { it.javaClass.simpleName }
