package com.shinibourne.dutchman.presentation.state

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Text for a failed detail load: network failures get a plain message instead of the exception's. */
object LoadErrors {
    const val NO_INTERNET = "No internet connection"

    fun message(error: Throwable, service: String, fallback: String): String {
        for (cause in generateSequence(error) { it.cause }.take(5)) {
            when (cause) {
                is UnknownHostException -> return NO_INTERNET
                is ConnectException, is SocketTimeoutException -> return "Couldn't reach $service"
            }
        }
        return error.localizedMessage ?: fallback
    }
}
