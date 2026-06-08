package com.example.streamsharehost.streaming

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.streamsharehost.data.StreamInfo
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

class VideoServer(
    private val context: Context,
    private val port: Int,
    private val getStreamInfo: () -> StreamInfo?,
    private val onConnectionsChanged: (Int) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private val threadPool = Executors.newCachedThreadPool()
    @Volatile private var isRunning = false
    private var activeConnections = 0

    fun start() {
        if (isRunning) return
        isRunning = true
        try {
            serverSocket = ServerSocket(port)
            threadPool.execute {
                while (isRunning) {
                    try {
                        val socket = serverSocket?.accept() ?: break
                        threadPool.execute {
                            handleClient(socket)
                        }
                    } catch (e: Exception) {
                        // socket closed or other error
                    }
                }
            }
            Log.d("VideoServer", "Server started successfully on port $port")
        } catch (e: Exception) {
            Log.e("VideoServer", "Error starting server on port $port", e)
        }
    }

    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e("VideoServer", "Error closing server socket", e)
        }
        serverSocket = null
        threadPool.shutdownNow()
        Log.d("VideoServer", "Server stopped")
    }

    private fun handleClient(socket: Socket) {
        synchronized(this) {
            activeConnections++
            onConnectionsChanged(activeConnections)
        }
        try {
            socket.use { s ->
                s.soTimeout = 15000 // 15 seconds read timeout
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val out = BufferedOutputStream(s.getOutputStream())

                // Read request line
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1]

                // Read headers to find Range header
                var rangeHeader: String? = null
                var line: String?
                while (true) {
                    line = reader.readLine()
                    if (line == null || line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substring(6).trim()
                    }
                }

                if (method.equals("GET", ignoreCase = true)) {
                    when {
                        path == "/ping" -> handlePing(out)
                        path == "/info" -> handleInfo(out)
                        path.startsWith("/video") -> handleVideo(out, rangeHeader)
                        else -> handleNotFound(out)
                    }
                } else {
                    handleMethodNotAllowed(out)
                }
            }
        } finally {
            synchronized(this) {
                if (activeConnections > 0) {
                    activeConnections--
                }
                onConnectionsChanged(activeConnections)
            }
        }
    }

    private fun handlePing(out: OutputStream) {
        val json = "{\"status\": \"online\"}"
        val response = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${json.length}\r\n" +
                "Connection: close\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "\r\n" +
                json
        out.write(response.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun handleInfo(out: OutputStream) {
        val info = getStreamInfo()
        val json = if (info != null) {
            "{\"title\":\"${info.title.escapeJson()}\",\"size\":${info.size},\"device_name\":\"${info.deviceName.escapeJson()}\"}"
        } else {
            "{\"status\":\"no_active_stream\"}"
        }
        val response = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${json.length}\r\n" +
                "Connection: close\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "\r\n" +
                json
        out.write(response.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun handleVideo(out: OutputStream, rangeHeader: String?) {
        val info = getStreamInfo()
        if (info == null) {
            handleNotFound(out)
            return
        }

        val fileLength = info.size
        val mimeType = context.contentResolver.getType(info.uri) ?: "video/mp4"
        var rangeStart = 0L
        var rangeEnd = fileLength - 1
        var isRangeRequest = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            isRangeRequest = true
            val rangeStr = rangeHeader.substring(6).trim()
            val dashIdx = rangeStr.indexOf('-')
            if (dashIdx != -1) {
                val startStr = rangeStr.substring(0, dashIdx).trim()
                val endStr = rangeStr.substring(dashIdx + 1).trim()
                if (startStr.isNotEmpty()) {
                    rangeStart = startStr.toLongOrNull() ?: 0L
                }
                if (endStr.isNotEmpty()) {
                    rangeEnd = endStr.toLongOrNull() ?: (fileLength - 1)
                }
            }
        }

        if (rangeEnd >= fileLength) {
            rangeEnd = fileLength - 1
        }
        if (rangeStart > rangeEnd) {
            rangeStart = rangeEnd
        }

        try {
            if (isRangeRequest) {
                val chunkLength = rangeEnd - rangeStart + 1
                val header = "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Type: $mimeType\r\n" +
                        "Content-Length: $chunkLength\r\n" +
                        "Content-Range: bytes $rangeStart-$rangeEnd/$fileLength\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Connection: keep-alive\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "\r\n"
                out.write(header.toByteArray(Charsets.UTF_8))
                out.flush()
                serveFileRange(info.uri, rangeStart, chunkLength, out)
            } else {
                val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: $mimeType\r\n" +
                        "Content-Length: $fileLength\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Connection: keep-alive\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "\r\n"
                out.write(header.toByteArray(Charsets.UTF_8))
                out.flush()
                serveFileRange(info.uri, 0L, fileLength, out)
            }
        } catch (e: Exception) {
            Log.e("VideoServer", "Error sending video range: start=$rangeStart, end=$rangeEnd", e)
        }
    }

    private fun serveFileRange(uri: Uri, start: Long, length: Long, out: OutputStream) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return
        pfd.use {
            val fis = java.io.FileInputStream(pfd.fileDescriptor)
            fis.use {
                val channel = fis.channel
                channel.position(start)
                val buffer = ByteArray(64 * 1024) // 64KB chunk size for smooth streaming
                var bytesToWrite = length
                while (bytesToWrite > 0) {
                    val toRead = minOf(buffer.size.toLong(), bytesToWrite).toInt()
                    val read = fis.read(buffer, 0, toRead)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    bytesToWrite -= read
                }
                out.flush()
            }
        }
    }

    private fun handleNotFound(out: OutputStream) {
        val body = "Not Found"
        val response = "HTTP/1.1 404 Not Found\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.length}\r\n" +
                "Connection: close\r\n" +
                "\r\n" +
                body
        out.write(response.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun handleMethodNotAllowed(out: OutputStream) {
        val body = "Method Not Allowed"
        val response = "HTTP/1.1 405 Method Not Allowed\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.length}\r\n" +
                "Connection: close\r\n" +
                "\r\n" +
                body
        out.write(response.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun String.escapeJson(): String {
        return this.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }
}
