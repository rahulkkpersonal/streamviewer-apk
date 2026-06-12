package com.example.streamsharehost.supabase

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Manages Supabase REST API interactions for stream registration,
 * heartbeat, viewer count updates, and deregistration.
 *
 * Uses the PostgREST API directly via OkHttp (no Supabase SDK needed).
 */
class SupabaseManager(
    private val supabaseUrl: String,
    private val supabaseKey: String
) {
    companion object {
        private const val TAG = "SupabaseManager"
        private const val TABLE = "streams"
        private const val HEARTBEAT_INTERVAL_MS = 30_000L // 30 seconds
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    // The ID of the current stream row in Supabase
    private var currentStreamId: String? = null
    private var heartbeatJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /** Whether Supabase is properly configured */
    val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()

    /**
     * Registers a new stream in the Supabase `streams` table.
     * Returns the stream ID on success, null on failure.
     */
    suspend fun registerStream(
        deviceName: String,
        title: String,
        localIp: String,
        port: Int
    ): String? = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            Log.w(TAG, "Supabase not configured, skipping registration")
            return@withContext null
        }

        try {
            val streamUrl = "http://$localIp:$port/video"
            val body = StreamPayload(
                device_name = deviceName,
                title = title,
                local_ip = localIp,
                port = port,
                stream_url = streamUrl,
                status = "online",
                viewer_count = 0
            )

            val jsonBody = json.encodeToString(body)
            Log.d(TAG, "Registering stream: $jsonBody")

            val request = Request.Builder()
                .url("${supabaseUrl.trimEnd('/')}/rest/v1/$TABLE")
                .addHeader("apikey", supabaseKey)
                .addHeader("Authorization", "Bearer $supabaseKey")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()

            if (response.isSuccessful && responseBody != null) {
                // Parse the returned array to get the stream ID
                val arr = json.parseToJsonElement(responseBody)
                val id = if (arr is JsonArray && arr.size > 0) {
                    arr[0].jsonObject["id"]?.jsonPrimitive?.content
                } else {
                    null
                }
                currentStreamId = id
                Log.d(TAG, "Stream registered successfully, ID: $id")
                startHeartbeat()
                return@withContext id
            } else {
                Log.e(TAG, "Failed to register stream: ${response.code} - $responseBody")
                return@withContext null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error registering stream", e)
            return@withContext null
        }
    }

    /**
     * Updates the viewer count for the current stream.
     */
    suspend fun updateViewerCount(count: Int) = withContext(Dispatchers.IO) {
        val streamId = currentStreamId ?: return@withContext
        if (!isConfigured) return@withContext

        try {
            val jsonBody = """{"viewer_count": $count}"""

            val request = Request.Builder()
                .url("${supabaseUrl.trimEnd('/')}/rest/v1/$TABLE?id=eq.$streamId")
                .addHeader("apikey", supabaseKey)
                .addHeader("Authorization", "Bearer $supabaseKey")
                .addHeader("Content-Type", "application/json")
                .patch(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                Log.w(TAG, "Failed to update viewer count: ${response.code}")
            }
            response.body?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error updating viewer count", e)
        }
    }

    /**
     * Sends a heartbeat by updating last_heartbeat and status.
     */
    private suspend fun sendHeartbeat() = withContext(Dispatchers.IO) {
        val streamId = currentStreamId ?: return@withContext
        if (!isConfigured) return@withContext

        try {
            val jsonBody = """{"status": "online", "last_heartbeat": "${getCurrentTimestamp()}"}"""

            val request = Request.Builder()
                .url("${supabaseUrl.trimEnd('/')}/rest/v1/$TABLE?id=eq.$streamId")
                .addHeader("apikey", supabaseKey)
                .addHeader("Authorization", "Bearer $supabaseKey")
                .addHeader("Content-Type", "application/json")
                .patch(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                Log.d(TAG, "Heartbeat sent for stream $streamId")
            } else {
                Log.w(TAG, "Heartbeat failed: ${response.code}")
            }
            response.body?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error sending heartbeat", e)
        }
    }

    /**
     * Starts periodic heartbeat updates.
     */
    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                sendHeartbeat()
            }
        }
    }

    /**
     * Stops heartbeat and sets stream status to "offline" in Supabase.
     */
    suspend fun deregisterStream() = withContext(Dispatchers.IO) {
        heartbeatJob?.cancel()
        heartbeatJob = null

        val streamId = currentStreamId ?: return@withContext
        if (!isConfigured) return@withContext

        try {
            val jsonBody = """{"status": "offline", "viewer_count": 0}"""

            val request = Request.Builder()
                .url("${supabaseUrl.trimEnd('/')}/rest/v1/$TABLE?id=eq.$streamId")
                .addHeader("apikey", supabaseKey)
                .addHeader("Authorization", "Bearer $supabaseKey")
                .addHeader("Content-Type", "application/json")
                .patch(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                Log.d(TAG, "Stream $streamId deregistered (set to offline)")
            } else {
                Log.e(TAG, "Failed to deregister stream: ${response.code}")
            }
            response.body?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error deregistering stream", e)
        }

        currentStreamId = null
    }

    /**
     * Fetches all active streams from the Supabase `streams` table.
     */
    suspend fun fetchActiveStreams(): List<StreamPayload> = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            Log.w(TAG, "Supabase not configured, skipping fetch")
            return@withContext emptyList()
        }

        try {
            val request = Request.Builder()
                .url("${supabaseUrl.trimEnd('/')}/rest/v1/$TABLE?status=eq.online")
                .addHeader("apikey", supabaseKey)
                .addHeader("Authorization", "Bearer $supabaseKey")
                .get()
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()

            if (response.isSuccessful && responseBody != null) {
                val list = json.decodeFromString<List<StreamPayload>>(responseBody)
                Log.d(TAG, "Successfully fetched ${list.size} active streams")
                return@withContext list
            } else {
                Log.e(TAG, "Failed to fetch active streams: ${response.code} - $responseBody")
                return@withContext emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching active streams", e)
            return@withContext emptyList()
        }
    }

    /**
     * Cleans up resources.
     */
    fun shutdown() {
        heartbeatJob?.cancel()
        scope.cancel()
    }

    private fun getCurrentTimestamp(): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(java.util.Date())
    }

    /**
     * Data class matching the Supabase `streams` table columns.
     */
    @Serializable
    data class StreamPayload(
        val id: String? = null,
        val device_name: String,
        val title: String,
        val local_ip: String,
        val port: Int,
        val stream_url: String,
        val status: String,
        val viewer_count: Int,
        val last_heartbeat: String? = null,
        val created_at: String? = null
    )
}
