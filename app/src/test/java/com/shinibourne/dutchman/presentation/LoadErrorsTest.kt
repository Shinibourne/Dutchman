package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.presentation.state.LoadErrors
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class LoadErrorsTest {
    private fun map(error: Throwable) = LoadErrors.message(error, "TMDB", "fallback")

    @Test fun networkFailuresGetPlainMessages() {
        assertEquals("No internet connection", map(UnknownHostException("api.themoviedb.org")))
        assertEquals("Couldn't reach TMDB", map(ConnectException("refused")))
        assertEquals("Couldn't reach TMDB", map(SocketTimeoutException("timeout")))
        assertEquals("No internet connection", map(IOException("wrapped", UnknownHostException("x"))))
    }

    @Test fun otherErrorsKeepTheirText() {
        assertEquals("HTTP 404", map(IOException("HTTP 404")))
        assertEquals("fallback", map(IOException()))
    }
}
