package com.example.streamsharehost.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    var searchQuery by remember { mutableStateOf("") }
    
    // For joining details dialog
    var selectedStreamForDialog by remember { mutableStateOf<SupabaseManager.StreamPayload?>(null) }
    var subtitleUri by remember { mutableStateOf<Uri?>(null) }
    var subtitleFileName by remember { mutableStateOf("") }

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            subtitleUri = uri
            subtitleFileName = getFileName(context, uri)
        }
    }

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

    val filteredCloudStreams = streamsList.filter {
        it.title.contains(searchQuery, ignoreCase = true) ||
        it.device_name.contains(searchQuery, ignoreCase = true)
    }

    val filteredLocalStreams = localStreams.filter {
        it.title.contains(searchQuery, ignoreCase = true) ||
        it.device_name.contains(searchQuery, ignoreCase = true)
    }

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

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search by title or device...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = TextSecondary
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PrimaryNeon,
                    unfocusedBorderColor = CardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = PrimaryNeon,
                    unfocusedLabelColor = TextSecondary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // Content Area
            if (filteredLocalStreams.isEmpty() && filteredCloudStreams.isEmpty()) {
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = PrimaryNeon)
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
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "No Active Streams Found",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Verify that the host has started sharing and",
                                color = TextSecondary,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "both devices are on the same local network.",
                                color = TextSecondary,
                                fontSize = 14.sp
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { loadStreams() },
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryNeon)
                            ) {
                                Text("Refresh Cloud")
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
                                selectedStreamForDialog = stream
                                subtitleUri = null
                                subtitleFileName = ""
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
                                selectedStreamForDialog = stream
                                subtitleUri = null
                                subtitleFileName = ""
                            }
                        }
                    }
                }
            }
        }
    }

    // Detail / Joining configuration dialog
    selectedStreamForDialog?.let { stream ->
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
        val videoUrl = "http://${stream.local_ip}:${stream.port}/video$cleanExtension"

        AlertDialog(
            onDismissRequest = { selectedStreamForDialog = null },
            title = {
                Text(
                    text = "Stream Details",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Title: ${stream.title}", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(text = "Source Device: ${stream.device_name}", color = TextSecondary, fontSize = 14.sp)
                    Text(text = "Local Endpoint: ${stream.local_ip}:${stream.port}", color = SecondaryTeal, fontSize = 14.sp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DarkSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, CardBorder, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(text = "Stream Link:", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = videoUrl,
                            color = SecondaryTeal,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("Stream Link", videoUrl)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Stream link copied!", Toast.LENGTH_SHORT).show()
                            },
                            border = ButtonDefaults.outlinedButtonBorder.copy(width = 1.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.height(32.dp).align(Alignment.End)
                        ) {
                            Text("Copy Link", fontSize = 11.sp)
                        }
                    }

                    HorizontalDivider(color = CardBorder, thickness = 1.dp)

                    // Optional subtitle selection
                    Text(
                        text = "Add External Subtitle (Optional)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    subtitlePicker.launch("*/*")
                                } catch (e: Exception) {
                                    Toast.makeText(context, "File picker not supported on this device.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            border = ButtonDefaults.outlinedButtonBorder.copy(width = 1.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ClosedCaption, contentDescription = "Subtitles", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Select File", fontSize = 12.sp)
                            }
                        }

                        if (subtitleUri != null) {
                            Text(
                                text = subtitleFileName,
                                color = AccentEmerald,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Text(
                                text = "No subtitle selected (.srt/.vtt)",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        PlayerUtils.launchExternalPlayer(context, videoUrl, stream.title, subtitleUri?.toString())
                        selectedStreamForDialog = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryNeon)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PlayCircle, contentDescription = "Play", modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Play in VLC", fontSize = 13.sp)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { selectedStreamForDialog = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary)
                ) {
                    Text("Cancel")
                }
            },
            containerColor = DarkSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

private fun getFileName(context: Context, uri: Uri): String {
    var name = "subtitle.srt"
    try {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1) {
                    name = it.getString(nameIndex)
                }
            }
        }
    } catch (e: Exception) {
        // Fallback
    }
    return name
}

@Composable
fun StreamCard(
    stream: SupabaseManager.StreamPayload,
    isLocal: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) PrimaryNeon else CardBorder,
                shape = RoundedCornerShape(16.dp)
            ),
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
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stream.title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Host: ${stream.device_name}",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Text(
                    text = "Endpoint: ${stream.local_ip}:${stream.port}",
                    color = SecondaryTeal,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            if (isLocal) SecondaryTeal.copy(alpha = 0.15f) else AccentEmerald.copy(alpha = 0.1f),
                            RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isLocal) "Direct Connect" else "${stream.viewer_count} watching",
                        color = if (isLocal) SecondaryTeal else AccentEmerald,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
