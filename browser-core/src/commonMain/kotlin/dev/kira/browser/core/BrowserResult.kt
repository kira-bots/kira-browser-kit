package dev.kira.browser.core

/** Typed error surface for standalone browser operations, decoupled from host app error types. */
sealed interface BrowserError {
    val message: String

    data class Policy(override val message: String) : BrowserError

    data class InvalidRequest(override val message: String) : BrowserError

    data class Network(override val message: String) : BrowserError

    data class Storage(override val message: String) : BrowserError

    data class Unavailable(override val message: String) : BrowserError

    data class Timeout(override val message: String) : BrowserError

    data class Permission(override val message: String) : BrowserError

    data object Cancelled : BrowserError {
        override val message: String = "Cancelled"
    }

    data class Unknown(override val message: String) : BrowserError
}

/** Explicit result wrapper for browser operations. */
sealed interface BrowserResult<out T> {
    data class Success<out T>(val value: T) : BrowserResult<T>

    data class Failure(val error: BrowserError) : BrowserResult<Nothing>
}

inline fun <T, R> BrowserResult<T>.map(transform: (T) -> R): BrowserResult<R> = when (this) {
    is BrowserResult.Success -> BrowserResult.Success(transform(value))
    is BrowserResult.Failure -> this
}

inline fun <T> BrowserResult<T>.getOrNull(): T? = (this as? BrowserResult.Success)?.value
