package com.example.streamsharehost.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamsharehost.StreamShareApplication
import com.example.streamsharehost.supabase.SupabaseManager
import com.example.streamsharehost.theme.*
import com.example.streamsharehost.utils.PlayerUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinStreamScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { StreamShareApplication.instance.settingsRepository }
    val supabaseUrl by settingsRepo.supabaseUrl.collectAsState()
    val supabaseKey by settingsRepo.supabaseKey.collectAsState()

    var supabaseManager by remember { mutableStateOf(SupabaseManager(supabaseUrl, supabaseKey)) }

    // Cleanup old SupabaseManager when credentials change, preventing leak
    DisposableEffect(supabaseUrl, supabaseKey) {
        val manager = SupabaseManager(supabaseUrl, supabaseKey)
        supabaseManager = manager
        onDispose {
            manager.shutdown()
        }
    }

    var localStreams by remember { mutableStateOf<List<SupabaseManager.StreamPayload>>(emptyList()) }

    // NSD Discovery manager
    DisposableEffect(context) {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val discoveredServices = mutableMapOf<String, SupabaseManager.StreamPayload>()

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                android.util.Log.e("JoinStreamScreen", "Discovery start failed: ${errorCode}")
                try {
                    nsdManager.stopServiceDiscovery(this)
                } catch (_: Exception) {}
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                android.util.Log.e("JoinStreamScreen", "Discovery stop failed: ${errorCode}")
                try {
                    nsdManager.stopServiceDiscovery(this)
                } catch (_: Exception) {}
            }

            override fun onDiscoveryStarted(regType: String) {
                android.util.Log.d("JoinStreamScreen", "NSD Discovery started")
            }

            override fun onDiscoveryStopped(regType: String) {
                android.util.Log.d("JoinStreamScreen", "NSD Discovery stopped")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                android.util.Log.d("JoinStreamScreen", "NSD Service found: ${serviceInfo.serviceName}")
                try {
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(resolvedServiceInfo: NsdServiceInfo, errorCode: Int) {
                            android.util.Log.e("JoinStreamScreen", "Resolve failed: ${errorCode}")
                        }

                        override fun onServiceResolved(resolvedServiceInfo: NsdServiceInfo) {
                            val hostAddress = resolvedServiceInfo.host?.hostAddress ?: return
                            if (hostAddress == "127.0.0.1" || hostAddress.isBlank()) return

                            val port = resolvedServiceInfo.port
                            val attributes = resolvedServiceInfo.attributes
                            val title = attributes["title"]?.let { String(it, Charsets.UTF_8) }
                                ?: resolvedServiceInfo.serviceName.removePrefix("StreamShare_").replace("_", " ")
                            val deviceName = attributes["device_name"]?.let { String(it, Charsets.UTF_8) } ?: "Nearby Device"
                            val fileName = attributes["file_name"]?.let { String(it, Charsets.UTF_8) } ?: ""
                            val extension = fileName.substringAfterLast('.', "")
                            val urlExtension = if (extension.isNotEmpty() && extension.all { it.isLetterOrDigit() } && extension.length <= 4) {
                                ".$extension"
                            } else {
                                ""
                            }

                            val payload = SupabaseManager.StreamPayload(
                                id = "local_${resolvedServiceInfo.serviceName}",
                                device_name = deviceName,
                                title = title,
                                local_ip = hostAddress,
                                port = port,
                                stream_url = "http://${hostAddress}:${port}/video$urlExtension",
                                status = "online",
                                viewer_count = 0
                            )

                            synchronized(discoveredServices) {
                                discoveredServices[resolvedServiceInfo.serviceName] = payload
                                localStreams = discoveredServices.values.toList()
                            }
                        }
                    })
                } catch (e: Exception) {
                    android.util.Log.e("JoinStreamScreen", "Error launching resolve", e)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                android.util.Log.d("JoinStreamScreen", "NSD Service lost: ${serviceInfo.serviceName}")
                synchronized(discoveredServices) {
                    if (discoveredServices.containsKey(serviceInfo.serviceName)) {
                        discoveredServices.remove(serviceInfo.serviceName)
                        localStreams = discoveredServices.values.toList()
                    }
                }
            }
        }

        try {
            nsdManager.discoverServices("_streamshare._tcp", NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            android.util.Log.e("JoinStreamScreen", "Error starting discovery", e)
        }

        onDispose {
            try {
                nsdManager.stopServiceDiscovery(discoveryListener)
            } catch (e: Exception) {
                android.util.Log.w("JoinStreamScreen", "Error stopping discovery on dispose", e)
            }
        }
    }

    var streamsList by remember { mutableStateOf<List<SupabaseManager.StreamPayload>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var showVlcDialog by remember { mutableStateOf(false) }

    fun loadStreams() {
        isLoading = true
        scope.launch {
            try {
                streamsList = supabaseManager.fetchActiveStreams()
            } catch (e: Exception) {
                Toast.makeText(context, "Error fetching streams: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isLoading = false
            }
        }
    }

    // Initial load + auto-refresh every 15 seconds
    LaunchedEffect(supabaseManager) {
        loadStreams()
        while (true) {
            delay(15_000L)
            if (!isLoading) {
                try {
                    streamsList = supabaseManager.fetchActiveStreams()
                } catch (_: Exception) {
                    // Silently fail on background refresh
                }
            }
        }
    }

    val filteredCloudStreams = streamsList
    val filteredLocalStreams = localStreams

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        "Discover Live Streams",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { loadStreams() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh",
                            tint = PrimaryNeon
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = DarkBackground
                )
            )
        },
        containerColor = DarkBackground,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Wi-Fi Guidance Alert
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = "Wifi info",
                        tint = SecondaryTeal,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Must be on the same Wi-Fi network as the host.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }


            // Content Area
            if (filteredLocalStreams.isEmpty() && filteredCloudStreams.isEmpty()) {
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = PrimaryNeon)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Searching for streams...",
                                color = TextSecondary,
                                fontSize = 14.sp
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(32.dp)
                        ) {
                            Text(
                                text = "No Active Streams",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Make sure the host has started sharing and",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "both devices are on the same Wi-Fi network.",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { loadStreams() },
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryNeon),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Refresh", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (filteredLocalStreams.isNotEmpty()) {
                        item {
                            Text(
                                text = "Local Wi-Fi Streams (Offline)",
                                color = SecondaryTeal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                        items(filteredLocalStreams) { stream ->
                            StreamCard(stream = stream, isLocal = true) {
                                if (PlayerUtils.isVlcInstalled(context)) {
                                    PlayerUtils.launchExternalPlayer(context, buildStreamUrl(stream), stream.title)
                                } else {
                                    showVlcDialog = true
                                }
                            }
                        }
                    }

                    if (filteredCloudStreams.isNotEmpty()) {
                        item {
                            Text(
                                text = "Cloud Streams (Supabase)",
                                color = PrimaryNeon,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                        items(filteredCloudStreams) { stream ->
                            StreamCard(stream = stream, isLocal = false) {
                                if (PlayerUtils.isVlcInstalled(context)) {
                                    PlayerUtils.launchExternalPlayer(context, buildStreamUrl(stream), stream.title)
                                } else {
                                    showVlcDialog = true
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showVlcDialog) {
        AlertDialog(
            onDismissRequest = { showVlcDialog = false },
            title = {
                Text("VLC Player Required", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "VLC is required to play streams. Please install VLC from the Play Store to continue.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVlcDialog = false
                        PlayerUtils.openVlcInstallPage(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryNeon),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Install VLC", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showVlcDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = DarkSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

private fun buildStreamUrl(stream: SupabaseManager.StreamPayload): String {
    val extension = stream.stream_url.substringAfterLast('.', "")
    val cleanExtension = if (extension.isNotEmpty() && extension.all { it.isLetterOrDigit() } && extension.length <= 4) {
        ".$extension"
    } else if (stream.stream_url.contains("/video.mkv")) {
        ".mkv"
    } else if (stream.stream_url.contains("/video.mp4")) {
        ".mp4"
    } else {
        ""
    }
    return "http://${stream.local_ip}:${stream.port}/video$cleanExtension"
}

@Composable
fun StreamCard(
    stream: SupabaseManager.StreamPayload,
    isLocal: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, if (isLocal) SecondaryTeal.copy(alpha = 0.3f) else CardBorder, RoundedCornerShape(16.dp)),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        shape = RoundedCornerShape(16.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Status indicator
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        if (isLocal) SecondaryTeal.copy(alpha = 0.15f) else AccentEmerald.copy(alpha = 0.1f),
                        RoundedCornerShape(10.dp)
                    )
                    .border(1.dp, if (isLocal) SecondaryTeal.copy(alpha = 0.3f) else AccentEmerald.copy(alpha = 0.2f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isLocal) "LAN" else "CLOUD",
                    color = if (isLocal) SecondaryTeal else AccentEmerald,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stream.title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Host: ${stream.device_name}",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "${stream.local_ip}:${stream.port}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!isLocal) {
                    Box(
                        modifier = Modifier
                            .background(AccentEmerald.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "${stream.viewer_count} watching",
                            color = AccentEmerald,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .background(SecondaryTeal.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Direct",
                            color = SecondaryTeal,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
