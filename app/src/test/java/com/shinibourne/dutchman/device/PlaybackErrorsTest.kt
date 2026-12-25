package com.shinibourne.dutchman.device

import androidx.media3.common.PlaybackException
import com.shinibourne.dutchman.ui.player.FailureReason
import com.shinibourne.dutchman.ui.screens.PlaybackErrors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackErrorsTest {
    @Test
    fun decoderCodesAreDecoderFailures() {
        assertTrue(PlaybackErrors.isDecoderFailure(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, null))
        assertTrue(PlaybackErrors.isDecoderFailure(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, null))
        assertTrue(PlaybackErrors.isDecoderFailure(PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, null))
    }

    @Test
    fun otherCodesAreNot() {
        assertFalse(PlaybackErrors.isDecoderFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertFalse(
            PlaybackErrors.isDecoderFailure(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                RuntimeException(IllegalStateException())
            )
        )
    }

    @Test
    fun classifiesDecoderParsingAndDecodingErrors() {
        assertEquals(
            FailureReason.DECODER,
            PlaybackErrors.classify(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, null)
        )
        assertEquals(
            FailureReason.DECODER,
            PlaybackErrors.classify(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, null)
        )
        listOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED
        ).forEach { assertEquals(FailureReason.FORMAT, PlaybackErrors.classify(it, null)) }
    }

    @Test
    fun networkAndUnknownErrorsAreOther() {
        assertEquals(
            FailureReason.OTHER,
            PlaybackErrors.classify(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null)
        )
        assertEquals(FailureReason.OTHER, PlaybackErrors.classify(PlaybackException.ERROR_CODE_UNSPECIFIED, null))
    }
}
