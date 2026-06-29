package com.example.streamsharehost.data

import android.net.Uri

data class StreamInfo(
    val uri: Uri,
    val title: String,
    val fileName: String,
    val size: Long,
    val deviceName: String,
    val startedAt: Long = System.currentTimeMillis()
)

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
    return String.format(java.util.Locale.US, "%.1f %s", bytes / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
}

fun formatUptime(startedAt: Long): String {
    val elapsed = System.currentTimeMillis() - startedAt
    if (elapsed < 0) return "00:00"
    val totalSeconds = elapsed / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
    }
}
