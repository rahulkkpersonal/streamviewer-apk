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
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Save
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
import kotlinx.coroutines.withContext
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

    // Diagnostics State
    var isCheckingDiagnostics by remember { mutableStateOf(false) }
    var wifiConnected by remember { mutableStateOf<Boolean?>(null) }
    var detectedIp by remember { mutableStateOf("") }
    var dnsResolvable by remember { mutableStateOf<Boolean?>(null) }
    var interfacesList by remember { mutableStateOf<List<String>>(emptyList()) }

    fun runDiagnostics() {
        isCheckingDiagnostics = true
        scope.launch(Dispatchers.IO) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val activeNetwork = cm.activeNetwork
            val capabilities = cm.getNetworkCapabilities(activeNetwork)
            
            val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            wifiConnected = isWifi

            // Get local IPs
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
                            ipList.add("${networkInterface.name}: $ip")
                            if (ip.isNotEmpty() && !ip.startsWith("127.")) {
                                primaryIp = ip
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            detectedIp = primaryIp
            interfacesList = ipList

            // DNS Resolve check
            val resolved = try {
                val address = InetAddress.getByName("one.one.one.one")
                val hostIp = address?.hostAddress
                hostIp != null && hostIp.isNotEmpty()
            } catch (e: Exception) {
                false
            }
            dnsResolvable = resolved
            isCheckingDiagnostics = false
        }
    }

    // Run diagnostics initially
    LaunchedEffect(Unit) {
        runDiagnostics()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        "Settings & Diagnostics",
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
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // Section 1: Device Settings
            Text("General Settings", color = PrimaryNeon, fontWeight = FontWeight.Bold, fontSize = 16.sp)

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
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
                        modifier = Modifier.fillMaxWidth()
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
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Section 2: Supabase Credentials
            Text("Supabase Integration", color = PrimaryNeon, fontWeight = FontWeight.Bold, fontSize = 16.sp)

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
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
                        modifier = Modifier.fillMaxWidth()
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
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Section 3: Network Diagnostics
            Text("Network Diagnostics", color = PrimaryNeon, fontWeight = FontWeight.Bold, fontSize = 16.sp)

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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Wi-Fi Status", color = TextSecondary, fontSize = 14.sp)
                        val connected = wifiConnected
                        if (connected == null) {
                            Text("Checking...", color = TextSecondary)
                        } else if (connected) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "OK", tint = AccentEmerald, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Connected", color = AccentEmerald, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Error, contentDescription = "Error", tint = ErrorRed, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Not Wi-Fi", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Detected IP", color = TextSecondary, fontSize = 14.sp)
                        Text(detectedIp.ifEmpty { "None" }, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Internet Ping", color = TextSecondary, fontSize = 14.sp)
                        val dns = dnsResolvable
                        if (dns == null) {
                            Text("Checking...", color = TextSecondary)
                        } else if (dns) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "OK", tint = AccentEmerald, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Success", color = AccentEmerald, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Error, contentDescription = "Error", tint = ErrorRed, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Failed", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (interfacesList.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Active Interfaces:", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        interfacesList.forEach { iface ->
                            Text("- $iface", color = TextPrimary, fontSize = 13.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = { runDiagnostics() },
                        enabled = !isCheckingDiagnostics,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryNeon),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.NetworkCheck, contentDescription = "Run")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isCheckingDiagnostics) "Running..." else "Run Diagnostics")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
