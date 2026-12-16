package com.soundscape.app.core.domain.model

sealed interface DomainResult<out T> {
    data class Success<T>(val value: T) : DomainResult<T>

    data class Failure(val error: DomainError, val requestId: String? = null) : DomainResult<Nothing>
}

internal inline fun <T, R> DomainResult<T>.flatMap(transform: (T) -> DomainResult<R>): DomainResult<R> = when (this) {
    is DomainResult.Failure -> this
    is DomainResult.Success -> transform(value)
}
