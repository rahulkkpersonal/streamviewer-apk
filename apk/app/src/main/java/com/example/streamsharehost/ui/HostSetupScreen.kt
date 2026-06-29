package com.example.streamsharehost.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.streamsharehost.StreamShareApplication
import com.example.streamsharehost.streaming.StreamService
import com.example.streamsharehost.data.formatFileSize
import com.example.streamsharehost.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostSetupScreen(
    onNavigateToSharing: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settingsRepo = remember { StreamShareApplication.instance.settingsRepository }
    val deviceName by settingsRepo.deviceName.collectAsState()
    val isStreaming by StreamService.isRunningState.collectAsState()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf("") }
    var fileSize by remember { mutableStateOf(0L) }
    var streamTitle by remember { mutableStateOf("") }

    // Automatic redirection if streaming is already active
    LaunchedEffect(isStreaming) {
        if (isStreaming) {
            onNavigateToSharing()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            val meta = getFileMetadata(context, uri)
            fileName = meta.first
            fileSize = meta.second
            if (streamTitle.isEmpty()) {
                streamTitle = meta.first.substringBeforeLast(".")
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        startSharingService(context, selectedUri, streamTitle, fileName, fileSize, deviceName)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        "Set Up Host Stream",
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            // Device Banner
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CardBorder, RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .padding(14.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(SecondaryTeal, RoundedCornerShape(5.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Hosting from: $deviceName",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Video will be streamed on your local network",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Video File Picker Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .border(
                        width = if (selectedUri != null) 1.5.dp else 1.dp,
                        color = if (selectedUri != null) SecondaryTeal.copy(alpha = 0.4f) else CardBorder,
                        shape = RoundedCornerShape(16.dp)
                    ),
                colors = CardDefaults.cardColors(
                    containerColor = if (selectedUri != null) DarkSurface.copy(alpha = 0.8f) else DarkSurface
                ),
                shape = RoundedCornerShape(16.dp),
                onClick = {
                    try {
                        filePicker.launch("video/*")
                    } catch (e: Exception) {
                        android.widget.Toast.makeText(
                            context,
                            "File picker not supported on this device.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoFile,
                        contentDescription = "Pick Video File",
                        tint = if (selectedUri != null) SecondaryTeal else TextSecondary,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (selectedUri != null) {
                        Text(
                            text = fileName,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            maxLines = 3,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = formatFileSize(fileSize),
                            color = SecondaryTeal,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Tap to change file",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    } else {
                        Text(
                            text = "Choose Local Video File",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "MP4, MKV, AVI, MOV, WEBM, etc.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = {
                                try {
                                    filePicker.launch("video/*")
                                } catch (e: Exception) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "File picker not supported on this device.",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            border = ButtonDefaults.outlinedButtonBorder.copy(width = 1.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Browse Files", fontSize = 13.sp)
                        }
                    }
                }
            }

            // Title TextField
            if (selectedUri != null) {
                OutlinedTextField(
                    value = streamTitle,
                    onValueChange = { streamTitle = it },
                    label = { Text("Stream Display Title") },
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

            // Action Button
            val buttonBrush = if (selectedUri != null) {
                Brush.horizontalGradient(listOf(PrimaryNeon, SecondaryTeal))
            } else {
                Brush.horizontalGradient(listOf(Color.DarkGray, Color.Gray))
            }

            Button(
                onClick = {
                    if (selectedUri != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            if (ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                startSharingService(context, selectedUri, streamTitle, fileName, fileSize, deviceName)
                            }
                        } else {
                            startSharingService(context, selectedUri, streamTitle, fileName, fileSize, deviceName)
                        }
                    }
                },
                enabled = selectedUri != null,
                contentPadding = PaddingValues(),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(buttonBrush, RoundedCornerShape(12.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Start Stream",
                        tint = TextPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Go Live",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

private fun startSharingService(
    context: Context,
    uri: Uri?,
    title: String,
    fileName: String,
    size: Long,
    deviceName: String
) {
    if (uri == null) return
    val intent = Intent(context, StreamService::class.java).apply {
        action = StreamService.ACTION_START_STREAM
        putExtra(StreamService.EXTRA_URI, uri)
        putExtra(StreamService.EXTRA_TITLE, title)
        putExtra(StreamService.EXTRA_FILE_NAME, fileName)
        putExtra(StreamService.EXTRA_SIZE, size)
        putExtra(StreamService.EXTRA_DEVICE_NAME, deviceName)
    }
    ContextCompat.startForegroundService(context, intent)
}

private fun getFileMetadata(context: Context, uri: Uri): Pair<String, Long> {
    var name = "Unknown video"
    var size = 0L
    try {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1) {
                    name = it.getString(nameIndex)
                }
                val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex != -1) {
                    size = it.getLong(sizeIndex)
                }
            }
        }
    } catch (e: Exception) {
        // Fallback
    }
    return Pair(name, size)
}
