package com.example.streamsharehost.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamsharehost.StreamShareApplication
import com.example.streamsharehost.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.net.NetworkInterface

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settingsRepo = remember { StreamShareApplication.instance.settingsRepository }
    val scope = rememberCoroutineScope()

    val deviceNameState = settingsRepo.deviceName.collectAsState()
    val supabaseUrlState = settingsRepo.supabaseUrl.collectAsState()
    val supabaseKeyState = settingsRepo.supabaseKey.collectAsState()
    val viewerWebsiteUrlState = settingsRepo.viewerWebsiteUrl.collectAsState()

    var deviceName by remember { mutableStateOf(deviceNameState.value) }
    var supabaseUrl by remember { mutableStateOf(supabaseUrlState.value) }
    var supabaseKey by remember { mutableStateOf(supabaseKeyState.value) }
    var viewerWebsiteUrl by remember { mutableStateOf(viewerWebsiteUrlState.value) }

    var isCheckingDiagnostics by remember { mutableStateOf(false) }
    var wifiConnected by remember { mutableStateOf<Boolean?>(null) }
    var detectedIp by remember { mutableStateOf("") }
    var dnsResolvable by remember { mutableStateOf<Boolean?>(null) }
    var interfacesList by remember { mutableStateOf<List<String>>(emptyList()) }
    var showResetDialog by remember { mutableStateOf(false) }

    fun runDiagnostics() {
        isCheckingDiagnostics = true
        scope.launch(Dispatchers.IO) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val activeNetwork = cm.activeNetwork
            val capabilities = cm.getNetworkCapabilities(activeNetwork)

            val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            wifiConnected = isWifi

            val ipList = mutableListOf<String>()
            var primaryIp = "None"
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val networkInterface = interfaces.nextElement()
                    if (!networkInterface.isUp || networkInterface.isLoopback) continue
                    val addresses = networkInterface.inetAddresses
                    while (addresses.hasMoreElements()) {
                        val address = addresses.nextElement()
                        if (address is java.net.Inet4Address) {
                            val ip = address.hostAddress ?: ""
                            ipList.add("${networkInterface.displayName}: $ip")
                            if (ip.isNotEmpty() && !ip.startsWith("127.")) {
                                primaryIp = ip
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
            detectedIp = primaryIp
            interfacesList = ipList

            val resolved = try {
                val address = InetAddress.getByName("one.one.one.one")
                val hostIp = address?.hostAddress
                hostIp != null && hostIp.isNotEmpty()
            } catch (_: Exception) {
                false
            }
            dnsResolvable = resolved
            isCheckingDiagnostics = false
        }
    }

    LaunchedEffect(Unit) {
        runDiagnostics()
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = {
                Text("Reset Settings", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This will reset all settings to defaults. Supabase credentials and device name will be restored to their initial values.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        settingsRepo.saveDeviceName(android.os.Build.MODEL ?: "StreamShare Host")
                        settingsRepo.saveSupabaseUrl("")
                        settingsRepo.saveSupabaseKey("")
                        settingsRepo.saveViewerWebsiteUrl("https://streamviewer-psi.vercel.app/")
                        deviceName = settingsRepo.getDeviceName()
                        supabaseUrl = settingsRepo.getSupabaseUrl()
                        supabaseKey = settingsRepo.getSupabaseKey()
                        viewerWebsiteUrl = settingsRepo.getViewerWebsiteUrl()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed)
                ) {
                    Text("Reset", color = TextPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = DarkSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        "Settings",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Go Back",
                            tint = TextPrimary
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
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            SectionHeader("General Settings")

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = deviceName,
                        onValueChange = {
                            deviceName = it
                            settingsRepo.saveDeviceName(it)
                        },
                        label = { Text("Device Name") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryNeon,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = PrimaryNeon,
                            unfocusedLabelColor = TextSecondary
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = viewerWebsiteUrl,
                        onValueChange = {
                            viewerWebsiteUrl = it
                            settingsRepo.saveViewerWebsiteUrl(it)
                        },
                        label = { Text("Viewer Website URL") },
                        placeholder = { Text("https://streamviewer-psi.vercel.app/") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryNeon,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = PrimaryNeon,
                            unfocusedLabelColor = TextSecondary
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            SectionHeader("Supabase Integration")

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = supabaseUrl,
                        onValueChange = {
                            supabaseUrl = it
                            settingsRepo.saveSupabaseUrl(it)
                        },
                        label = { Text("Supabase URL") },
                        placeholder = { Text("https://your-project.supabase.co") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryNeon,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = PrimaryNeon,
                            unfocusedLabelColor = TextSecondary
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = supabaseKey,
                        onValueChange = {
                            supabaseKey = it
                            settingsRepo.saveSupabaseKey(it)
                        },
                        label = { Text("Supabase Anon Key") },
                        placeholder = { Text("your-anon-key-here") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryNeon,
                            unfocusedBorderColor = CardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = PrimaryNeon,
                            unfocusedLabelColor = TextSecondary
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            SectionHeader("Network Diagnostics")

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DiagnosticRow(
                        label = "Wi-Fi Status",
                        value = when (wifiConnected) {
                            null -> "Checking..."
                            true -> "Connected"
                            false -> "Not Wi-Fi"
                        },
                        valueColor = when (wifiConnected) {
                            null -> TextSecondary
                            true -> AccentEmerald
                            false -> ErrorRed
                        },
                        isSuccess = wifiConnected == true
                    )

                    DiagnosticRow(
                        label = "Detected IP",
                        value = detectedIp.ifEmpty { "None" },
                        valueColor = TextPrimary
                    )

                    DiagnosticRow(
                        label = "Internet Ping",
                        value = when (dnsResolvable) {
                            null -> "Checking..."
                            true -> "Reachable"
                            false -> "Failed"
                        },
                        valueColor = when (dnsResolvable) {
                            null -> TextSecondary
                            true -> AccentEmerald
                            false -> ErrorRed
                        },
                        isSuccess = dnsResolvable == true
                    )

                    if (interfacesList.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Active Interfaces:", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        interfacesList.forEach { iface ->
                            Text("- $iface", color = TextPrimary, fontSize = 12.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = { runDiagnostics() },
                        enabled = !isCheckingDiagnostics,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryNeon),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (isCheckingDiagnostics) Icons.Default.Refresh else Icons.Default.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (isCheckingDiagnostics) "Running..." else "Run Diagnostics",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            SectionHeader("About")

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = PrimaryNeon,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                "StreamShare Host",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                "Version 1.0",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    HorizontalDivider(color = CardBorder, thickness = 1.dp)

                    Text(
                        "Local Wi-Fi video streaming. Host or discover video streams on your network. Supports MP4, MKV, AVI, MOV, and more.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )

                    Button(
                        onClick = { showResetDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed.copy(alpha = 0.15f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = null,
                            tint = ErrorRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reset All Settings", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        color = PrimaryNeon,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        letterSpacing = 0.5.sp
    )
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    valueColor: Color,
    isSuccess: Boolean? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextSecondary, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isSuccess != null) {
                Icon(
                    imageVector = if (isSuccess) Icons.Default.CheckCircle else Icons.Default.Error,
                    contentDescription = null,
                    tint = valueColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(value, color = valueColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}
