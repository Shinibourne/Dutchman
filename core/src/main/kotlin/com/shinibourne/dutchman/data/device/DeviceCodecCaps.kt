package com.shinibourne.dutchman.data.device

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.VideoCodec

/** What the device's decoders can handle. Built by [DeviceCodecSupport]; plain data so it is unit-testable. */
data class DeviceCodecCaps(
    val hevc2160p10Bit: Boolean,
    val hevc1080p: Boolean,
    val av11080p: Boolean,
    /** Largest H.264 height the device decodes (2160, 1080, 720 or 0). */
    val h264MaxHeight: Int,
    val hevc1080p10Bit: Boolean = hevc2160p10Bit
) {
    fun canPlay(option: TorrentOption): Boolean {
        val height = heightOf(option.quality)
        val needs10Bit = option.is10Bit || option.isHdr
        return when (option.videoCodec) {
            VideoCodec.HEVC -> when {
                height >= 2160 -> hevc2160p10Bit
                needs10Bit -> hevc1080p10Bit
                else -> hevc1080p
            }
            VideoCodec.AV1 -> height <= 1080 && av11080p
            // 10-bit H.264 (Hi10P) has no hardware decoders on phones.
            VideoCodec.H264 -> !option.is10Bit && h264MaxHeight >= height
            VideoCodec.UNKNOWN -> when {
                height >= 2160 -> hevc2160p10Bit // 4K releases are almost always HEVC
                needs10Bit -> hevc1080p10Bit
                else -> true
            }
        }
    }

    companion object {
        /** Used when probing fails: don't penalise anything. */
        val OPTIMISTIC = DeviceCodecCaps(
            hevc2160p10Bit = true, hevc1080p = true, av11080p = true, h264MaxHeight = 2160
        )

        fun heightOf(quality: String): Int = when (quality.lowercase()) {
            "2160p" -> 2160
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            else -> 0
        }
    }
}
