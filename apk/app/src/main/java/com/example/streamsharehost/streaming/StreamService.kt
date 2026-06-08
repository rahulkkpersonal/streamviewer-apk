package com.example.streamsharehost.streaming

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.streamsharehost.MainActivity
import com.example.streamsharehost.StreamShareApplication
import com.example.streamsharehost.data.StreamInfo
import com.example.streamsharehost.supabase.SupabaseManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.NetworkInterface
import java.net.Inet4Address

class StreamService : Service() {

    private var videoServer: VideoServer? = null
    private var supabaseManager: SupabaseManager? = null
    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_STREAM -> {
                val uri = intent.getParcelableExtra<Uri>(EXTRA_URI)
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Unnamed Video"
                val size = intent.getLongExtra(EXTRA_SIZE, 0L)
                val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME) ?: "Android Device"

                if (uri != null) {
                    startStreaming(uri, title, size, deviceName)
                } else {
                    stopSelf()
                }
            }
            ACTION_STOP_STREAM -> {
                stopStreaming()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startStreaming(uri: Uri, title: String, size: Long, deviceName: String) {
        val ip = getLocalIpAddress() ?: "127.0.0.1"
        val port = 3000
        val url = "http://$ip:$port/video"

        val info = StreamInfo(uri, title, size, deviceName)
        _streamInfoState.value = info
        _localIpState.value = ip
        _serverPortState.value = port
        _serverUrlState.value = url

        // Initialize and start the local HTTP server
        videoServer = VideoServer(
            context = this,
            port = port,
            getStreamInfo = { _streamInfoState.value },
            onConnectionsChanged = { count ->
                _viewerCountState.value = count
                updateNotification(info, count)
                // Update Supabase viewer count
                serviceScope.launch {
                    supabaseManager?.updateViewerCount(count)
                }
            }
        ).apply {
            start()
        }

        _isRunningState.value = true

        // Start Foreground Service with notification
        val notification = buildNotification(info, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        // Register stream in Supabase & start heartbeat timer
        registerStreamInSupabase(info, ip, port)
    }

    private fun stopStreaming() {
        // De-register stream from Supabase
        deregisterStreamFromSupabase()

        videoServer?.stop()
        videoServer = null

        _isRunningState.value = false
        _streamInfoState.value = null
        _localIpState.value = null
        _serverUrlState.value = null
        _viewerCountState.value = 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Stream Share Host Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Running local video streaming server"
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(info: StreamInfo, viewers: Int): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val viewerText = if (viewers == 1) "1 active viewer" else "$viewers active viewers"
        val stopIntent = Intent(this, StreamService::class.java).apply {
            action = ACTION_STOP_STREAM
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Streaming: ${info.title}")
            .setContentText("URL: http://${_localIpState.value}:${_serverPortState.value}/video ($viewerText)")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Sharing", stopPendingIntent)
            .build()
    }

    private fun updateNotification(info: StreamInfo, viewers: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(info, viewers))
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (networkInterface.isLoopback || !networkInterface.isUp) continue
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address) {
                        val ip = address.hostAddress
                        if (!ip.startsWith("127.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (ex: Exception) {
            Log.e("StreamService", "Error detecting IP address", ex)
        }
        return null
    }

    // Supabase Integration
    private fun registerStreamInSupabase(info: StreamInfo, ip: String, port: Int) {
        val settingsRepo = StreamShareApplication.instance.settingsRepository
        val url = settingsRepo.getSupabaseUrl()
        val key = settingsRepo.getSupabaseKey()

        if (url.isBlank() || key.isBlank()) {
            Log.w("StreamService", "Supabase not configured, skipping registration")
            return
        }

        supabaseManager = SupabaseManager(url, key)
        serviceScope.launch {
            val streamId = supabaseManager?.registerStream(
                deviceName = info.deviceName,
                title = info.title,
                localIp = ip,
                port = port
            )
            if (streamId != null) {
                Log.d("StreamService", "Stream registered in Supabase: $streamId")
            } else {
                Log.w("StreamService", "Failed to register stream in Supabase")
            }
        }
    }

    private fun deregisterStreamFromSupabase() {
        serviceScope.launch {
            try {
                supabaseManager?.deregisterStream()
                Log.d("StreamService", "Stream deregistered from Supabase")
            } catch (e: Exception) {
                Log.e("StreamService", "Error deregistering from Supabase", e)
            } finally {
                supabaseManager?.shutdown()
                supabaseManager = null
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopStreaming()
        serviceJob.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START_STREAM = "com.example.streamsharehost.START_STREAM"
        const val ACTION_STOP_STREAM = "com.example.streamsharehost.STOP_STREAM"
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SIZE = "extra_size"
        const val EXTRA_DEVICE_NAME = "extra_device_name"

        private const val CHANNEL_ID = "stream_service_channel"
        private const val NOTIFICATION_ID = 101

        private val _isRunningState = MutableStateFlow(false)
        val isRunningState = _isRunningState.asStateFlow()

        private val _streamInfoState = MutableStateFlow<StreamInfo?>(null)
        val streamInfoState = _streamInfoState.asStateFlow()

        private val _localIpState = MutableStateFlow<String?>(null)
        val localIpState = _localIpState.asStateFlow()

        private val _serverPortState = MutableStateFlow(3000)
        val serverPortState = _serverPortState.asStateFlow()

        private val _serverUrlState = MutableStateFlow<String?>(null)
        val serverUrlState = _serverUrlState.asStateFlow()

        private val _viewerCountState = MutableStateFlow(0)
        val viewerCountState = _viewerCountState.asStateFlow()
    }
}
