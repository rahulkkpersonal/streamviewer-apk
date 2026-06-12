package com.example.streamsharehost

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Home : NavKey
@Serializable data object HostSetup : NavKey
@Serializable data object Sharing : NavKey
@Serializable data object JoinStream : NavKey
@Serializable data class Player(val streamUrl: String, val title: String, val subtitleUrl: String? = null) : NavKey
@Serializable data object Settings : NavKey

