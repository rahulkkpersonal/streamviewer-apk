package com.example.streamsharehost.data

import android.net.Uri

data class StreamInfo(
    val uri: Uri,
    val title: String,
    val size: Long,
    val deviceName: String
)
