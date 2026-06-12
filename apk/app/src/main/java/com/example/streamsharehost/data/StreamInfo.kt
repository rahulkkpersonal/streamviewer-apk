package com.example.streamsharehost.data

import android.net.Uri

data class StreamInfo(
    val uri: Uri,
    val title: String,
    val fileName: String,
    val size: Long,
    val deviceName: String
)

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
    return String.format(java.util.Locale.US, "%.2f %s", bytes / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
}
