package com.shinibourne.dutchman.data.torrent

/** "3.4 MB/s" */
fun formatDownloadSpeed(bytesPerSec: Long): String = when {
    bytesPerSec >= 1_048_576 -> String.format("%.1f MB/s", bytesPerSec / 1_048_576.0)
    else -> String.format("%d KB/s", bytesPerSec / 1024)
}
