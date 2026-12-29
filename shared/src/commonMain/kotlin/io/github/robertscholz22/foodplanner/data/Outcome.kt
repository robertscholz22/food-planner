package io.github.robertscholz22.foodplanner.data

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val error: AppError) : Outcome<Nothing>
}

sealed interface AppError {
    /** [code] is the HTTP status, or null when there was no answer at all. */
    data class Network(val code: Int?, val detail: String?) : AppError
    data class Parse(val detail: String) : AppError
    data class Validation(val message: String) : AppError

    fun text(): String = when (this) {
        is Network -> when (code) {
            null -> "No connection. Check the internet and try again."
            401, 403 -> "The family library refused this. Check the connection code and the Firebase rules."
            404 -> "Not found."
            429 -> "Too many requests. Wait a minute and try again."
            else -> "The server answered with error $code. Try again later."
        }
        is Parse -> "The answer could not be read. Update the app and try again."
        is Validation -> message
    }
}

inline fun <T> Outcome<T>.orReturn(onErr: (Outcome.Err) -> Nothing): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Err -> onErr(this)
}
