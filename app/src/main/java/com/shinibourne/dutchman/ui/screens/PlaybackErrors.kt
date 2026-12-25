package com.shinibourne.dutchman.ui.screens

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import com.shinibourne.dutchman.ui.player.FailureReason

object PlaybackErrors {
    const val UNSUPPORTED_FORMAT_MESSAGE = "This video's format isn't supported on this device"

    private val DECODER_CODES = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
    )

    /** ERROR_CODE_PARSING_* and ERROR_CODE_DECODING_*: the stream or its samples can't be handled by ExoPlayer. */
    private val FORMAT_CODES = setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FAILED
    )

    fun isDecoderErrorCode(errorCode: Int): Boolean = errorCode in DECODER_CODES

    /** DECODER and FORMAT both make the screen try the compatibility player; everything else is OTHER. */
    fun classify(errorCode: Int, cause: Throwable?): FailureReason = when {
        isDecoderFailure(errorCode, cause) -> FailureReason.DECODER
        errorCode in FORMAT_CODES -> FailureReason.FORMAT
        else -> FailureReason.OTHER
    }

    /**
     * True when the failure came from a MediaCodec decoder: a decoder error code, or a
     * [MediaCodecDecoderException] (parent of MediaCodecVideoDecoderException) / decoder-init failure in the cause chain.
     */
    @OptIn(UnstableApi::class)
    fun isDecoderFailure(errorCode: Int, cause: Throwable?): Boolean {
        if (isDecoderErrorCode(errorCode)) return true
        var t = cause
        var depth = 0
        while (t != null && depth++ < 8) {
            if (t is MediaCodecDecoderException || t is MediaCodecRenderer.DecoderInitializationException) return true
            t = t.cause
        }
        return false
    }
}
