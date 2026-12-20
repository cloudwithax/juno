package org.minerva.juno

import kotlin.coroutines.cancellation.CancellationException

/**
 * Like [runCatching], but never swallows cancellation.
 *
 * Compose cancels a screen's coroutine when the screen leaves the composition, and the
 * cancellation arrives as an exception. `runCatching` would catch it and hand it to
 * `onFailure`, which is how "The coroutine scope left the composition" used to end up
 * on screen as if it were a network error.
 */
inline fun <T> catching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (t: Throwable) {
    Result.failure(t)
}

/** A message worth showing a person, rather than a class name or a Compose internal. */
fun Throwable.readable(fallback: String): String {
    val raw = message?.trim().orEmpty()
    if (raw.isEmpty()) return fallback
    if (raw.contains("composition", ignoreCase = true)) return fallback
    return raw
}
