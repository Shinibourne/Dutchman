package com.shinibourne.dutchman.data.device

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

/** Probes [MediaCodecList] once per process. */
object DeviceCodecSupport {
    private const val HEVC = "video/hevc"
    private const val AVC = "video/avc"
    private const val AV1 = "video/av01"

    val caps: DeviceCodecCaps by lazy {
        try {
            probe()
        } catch (e: Throwable) {
            DeviceCodecCaps.OPTIMISTIC
        }
    }

    private fun probe(): DeviceCodecCaps {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        fun supports(
            mime: String,
            width: Int,
            height: Int,
            main10: Boolean = false,
            hardwareOnly: Boolean = false
        ): Boolean = decoders.any { info ->
            info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                (!hardwareOnly || !isSoftware(info)) &&
                runCatching {
                    val c = info.getCapabilitiesForType(mime)
                    val video = c.videoCapabilities
                    video != null &&
                        video.areSizeAndRateSupported(width, height, 30.0) &&
                        (!main10 || c.profileLevels.any {
                            it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                        })
                }.getOrDefault(false)
        }

        val h264Max = when {
            supports(AVC, 3840, 2160, hardwareOnly = true) -> 2160
            supports(AVC, 1920, 1080) -> 1080
            supports(AVC, 1280, 720) -> 720
            else -> 0
        }
        return DeviceCodecCaps(
            hevc2160p10Bit = supports(HEVC, 3840, 2160, main10 = true, hardwareOnly = true),
            hevc1080p = supports(HEVC, 1920, 1080),
            av11080p = supports(AV1, 1920, 1080, hardwareOnly = true),
            h264MaxHeight = h264Max,
            hevc1080p10Bit = supports(HEVC, 1920, 1080, main10 = true)
        )
    }

    private fun isSoftware(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) info.isSoftwareOnly
        else info.name.startsWith("OMX.google.") || info.name.startsWith("c2.android.")
}
