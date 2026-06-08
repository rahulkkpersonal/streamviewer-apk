package com.example.streamsharehost.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("streamshare_prefs", Context.MODE_PRIVATE)

    private val _deviceName = MutableStateFlow(getDeviceName())
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    private val _supabaseUrl = MutableStateFlow(getSupabaseUrl())
    val supabaseUrl: StateFlow<String> = _supabaseUrl.asStateFlow()

    private val _supabaseKey = MutableStateFlow(getSupabaseKey())
    val supabaseKey: StateFlow<String> = _supabaseKey.asStateFlow()

    private val _viewerWebsiteUrl = MutableStateFlow(getViewerWebsiteUrl())
    val viewerWebsiteUrl: StateFlow<String> = _viewerWebsiteUrl.asStateFlow()

    fun getDeviceName(): String {
        return prefs.getString("device_name", null) ?: android.os.Build.MODEL ?: "StreamShare Host"
    }

    fun saveDeviceName(name: String) {
        prefs.edit().putString("device_name", name).apply()
        _deviceName.value = name
    }

    fun getSupabaseUrl(): String {
        return prefs.getString("supabase_url", null) ?: "https://gtjgpdgpjjjxhflgytrx.supabase.co"
    }

    fun saveSupabaseUrl(url: String) {
        prefs.edit().putString("supabase_url", url).apply()
        _supabaseUrl.value = url
    }

    fun getSupabaseKey(): String {
        return prefs.getString("supabase_key", null) ?: "sb_publishable_mIFgm2tFvxhLz9pllA828A_Vlqf3lOZ"
    }

    fun saveSupabaseKey(key: String) {
        prefs.edit().putString("supabase_key", key).apply()
        _supabaseKey.value = key
    }

    fun getViewerWebsiteUrl(): String {
        return prefs.getString("viewer_website_url", null) ?: "https://streamviewer-psi.vercel.app/"
    }

    fun saveViewerWebsiteUrl(url: String) {
        prefs.edit().putString("viewer_website_url", url).apply()
        _viewerWebsiteUrl.value = url
    }
}
