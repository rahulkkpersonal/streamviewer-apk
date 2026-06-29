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
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.streamsharehost.MainActivity
import com.example.streamsharehost.StreamShareApplication
import com.example.streamsharehost.data.StreamInfo
import com.example.streamsharehost.data.formatUptime
import com.example.streamsharehost.supabase.SupabaseManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket

class StreamService : Service() {

    private var videoServer: VideoServer? = null
    private var supabaseManager: SupabaseManager? = null
    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var wakeLock: PowerManager.WakeLock? = null
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var uptimeUpdateJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_STREAM -> {
                if (_isRunningState.value) {
                    Log.w(TAG, "Stream already running, ignoring duplicate start")
                    return START_NOT_STICKY
                }
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_URI, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_URI)
                }
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Unnamed Video"
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME) ?: "video.mp4"
                val size = intent.getLongExtra(EXTRA_SIZE, 0L)
                val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME) ?: "Android Device"

                if (uri != null) {
                    startStreaming(uri, title, fileName, size, deviceName)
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

    private fun startStreaming(uri: Uri, title: String, fileName: String, size: Long, deviceName: String) {
        val ip = getLocalIpAddress() ?: "127.0.0.1"
        val port = findAvailablePort()
        val extension = fileName.substringAfterLast('.', "")
        val urlExtension = if (extension.isNotEmpty()) ".$extension" else ""
        val url = "http://$ip:$port/video$urlExtension"

        val info = StreamInfo(uri, title, fileName, size, deviceName)
        _streamInfoState.value = info
        _localIpState.value = ip
        _serverPortState.value = port
        _serverUrlState.value = url

        // Acquire wake lock to keep the server running
        acquireWakeLock()

        // Initialize and start the local HTTP server
        videoServer = VideoServer(
            context = this,
            port = port,
            getStreamInfo = { _streamInfoState.value },
            onConnectionsChanged = { count ->
                _viewerCountState.value = count
                updateNotification(info, count)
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

        // Register stream locally using NSD for local network discovery
        registerNsdService(info.title, info.fileName, port)

        // Start periodic notification updates to show live uptime
        startUptimeUpdater(info)
    }

    private fun startUptimeUpdater(info: StreamInfo) {
        uptimeUpdateJob?.cancel()
        uptimeUpdateJob = serviceScope.launch {
            while (isActive) {
                delay(30_000L) // Update notification every 30 seconds
                updateNotification(info, _viewerCountState.value)
            }
        }
    }

    private fun stopStreaming() {
        uptimeUpdateJob?.cancel()
        uptimeUpdateJob = null

        // Unregister from NSD first to let clients know we're stopping
        unregisterNsdService()

        // Deregister from Supabase SYNCHRONOUSLY before cancelling scope
        deregisterStreamFromSupabaseBlocking()

        videoServer?.stop()
        videoServer = null

        _isRunningState.value = false
        _streamInfoState.value = null
        _localIpState.value = null
        _serverUrlState.value = null
        _viewerCountState.value = 0

        releaseWakeLock()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    /**
     * Finds an available port, preferring 3000. Falls back to any available port.
     */
    private fun findAvailablePort(): Int {
        return try {
            val ss = ServerSocket(DEFAULT_PORT)
            ss.close()
            DEFAULT_PORT
        } catch (e: Exception) {
            Log.w(TAG, "Port $DEFAULT_PORT unavailable, finding alternative")
            try {
                val ss = ServerSocket(0)
                val port = ss.localPort
                ss.close()
                port
            } catch (e2: Exception) {
                Log.e(TAG, "Failed to find available port", e2)
                DEFAULT_PORT
            }
        }
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "StreamShare::StreamingWakeLock"
        ).apply {
            acquire(4 * 60 * 60 * 1000L) // 4 hour max
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing wake lock", e)
        }
        wakeLock = null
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

        val viewerText = if (viewers == 1) "1 viewer" else "$viewers viewers"
        val uptimeText = formatUptime(info.startedAt)
        val stopIntent = Intent(this, StreamService::class.java).apply {
            action = ACTION_STOP_STREAM
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Streaming: ${info.title}")
            .setContentText("$viewerText connected | Uptime: $uptimeText")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setUsesChronometer(false)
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
                // Prefer wlan interfaces for Wi-Fi
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address) {
                        val ip = address.hostAddress
                        if (ip != null && !ip.startsWith("127.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (ex: Exception) {
            Log.e(TAG, "Error detecting IP address", ex)
        }
        return null
    }

    // Supabase Integration
    private fun registerStreamInSupabase(info: StreamInfo, ip: String, port: Int) {
        val settingsRepo = StreamShareApplication.instance.settingsRepository
        val url = settingsRepo.getSupabaseUrl()
        val key = settingsRepo.getSupabaseKey()

        if (url.isBlank() || key.isBlank()) {
            Log.w(TAG, "Supabase not configured, skipping registration")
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
                Log.d(TAG, "Stream registered in Supabase: $streamId")
            } else {
                Log.w(TAG, "Failed to register stream in Supabase")
            }
        }
    }

    /**
     * Deregisters stream from Supabase using runBlocking with timeout
     * to ensure it completes before the service scope is cancelled.
     * This fixes the race condition where serviceJob.cancel() kills the
     * deregistration coroutine, leaving ghost streams in Supabase.
     */
    private fun deregisterStreamFromSupabaseBlocking() {
        val manager = supabaseManager ?: return
        try {
            runBlocking {
                withTimeoutOrNull(3000L) {
                    try {
                        manager.deregisterStream()
                        Log.d(TAG, "Stream deregistered from Supabase")
                    } catch (e: Exception) {
                        Log.e(TAG, "Error deregistering from Supabase", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in blocking deregistration", e)
        } finally {
            manager.shutdown()
            supabaseManager = null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopStreaming()
        serviceJob.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerNsdService(title: String, fileName: String, port: Int) {
        try {
            nsdManager = (getSystemService(Context.NSD_SERVICE) as NsdManager).apply {
                // Sanitize the service name to comply with mDNS specs
                val sanitizedTitle = title.replace(Regex("[^a-zA-Z0-9]"), "_")
                val serviceNameString = "StreamShare_$sanitizedTitle"

                val serviceInfo = NsdServiceInfo().apply {
                    serviceName = serviceNameString
                    serviceType = "_streamshare._tcp"
                    setPort(port)
                    // Set TXT records for details
                    setAttribute("title", title)
                    setAttribute("device_name", StreamShareApplication.instance.settingsRepository.getDeviceName())
                    setAttribute("file_name", fileName)
                }

                registrationListener = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(registeredInfo: NsdServiceInfo) {
                        Log.i(TAG, "NSD Service registered successfully: ${registeredInfo.serviceName}")
                    }

                    override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.e(TAG, "NSD Service registration failed: $errorCode")
                    }

                    override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                        Log.i(TAG, "NSD Service unregistered successfully: ${serviceInfo.serviceName}")
                    }

                    override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.e(TAG, "NSD Service unregistration failed: $errorCode")
                    }
                }

                registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize and register NSD service", e)
        }
    }

    private fun unregisterNsdService() {
        try {
            nsdManager?.let { manager ->
                registrationListener?.let { listener ->
                    manager.unregisterService(listener)
                    Log.d(TAG, "Unregistering NSD service...")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error unregistering NSD service", e)
        } finally {
            nsdManager = null
            registrationListener = null
        }
    }

    companion object {
        private const val TAG = "StreamService"
        const val ACTION_START_STREAM = "com.example.streamsharehost.START_STREAM"
        const val ACTION_STOP_STREAM = "com.example.streamsharehost.STOP_STREAM"
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_FILE_NAME = "extra_file_name"
        const val EXTRA_SIZE = "extra_size"
        const val EXTRA_DEVICE_NAME = "extra_device_name"

        private const val CHANNEL_ID = "stream_service_channel"
        private const val NOTIFICATION_ID = 101
        private const val DEFAULT_PORT = 3000

        private val _isRunningState = MutableStateFlow(false)
        val isRunningState = _isRunningState.asStateFlow()

        private val _streamInfoState = MutableStateFlow<StreamInfo?>(null)
        val streamInfoState = _streamInfoState.asStateFlow()

        private val _localIpState = MutableStateFlow<String?>(null)
        val localIpState = _localIpState.asStateFlow()

        private val _serverPortState = MutableStateFlow(DEFAULT_PORT)
        val serverPortState = _serverPortState.asStateFlow()

        private val _serverUrlState = MutableStateFlow<String?>(null)
        val serverUrlState = _serverUrlState.asStateFlow()

        private val _viewerCountState = MutableStateFlow(0)
        val viewerCountState = _viewerCountState.asStateFlow()
    }
}
