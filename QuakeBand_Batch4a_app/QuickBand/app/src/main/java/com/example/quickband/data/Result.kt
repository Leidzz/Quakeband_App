package com.example.quickband.data

import com.example.quickband.data.model.DeviceDoc

/**
 * A simple Result type for repository operations.
 * Use [getOrNull()] to safely extract the data.
 */
sealed class Result<T> {

    /** Creates a success result with the given data. */
    data class Success<T>(val data: T) : Result<T>()

    /** Creates a failure result with the given exception. */
    data class Failure(val exception: Exception) : Result<Throwable>()

    /** Returns the data if this is a success, or null if failure. */
    internal val getOrNull: T?
        get() = when (this) {
            is Result.Success -> (this as Result.Success).data
            is Result.Failure -> null
        }
}