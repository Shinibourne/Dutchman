package com.shinibourne.dutchman.data.addon

enum class VideoCodec { UNKNOWN, H264, HEVC, AV1 }

data class MediaTraits(val videoCodec: VideoCodec, val isHdr: Boolean, val is10Bit: Boolean)
