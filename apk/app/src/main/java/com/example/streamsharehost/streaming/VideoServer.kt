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
import java.net.SocketException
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
    private val connectionLock = Any()
    private var totalRequestsServed = 0L

    fun start() {
        if (isRunning) return
        isRunning = true
        try {
            serverSocket = ServerSocket(port)
            serverSocket?.reuseAddress = true
            serverSocket?.soTimeout = 0 // No timeout on accept - run indefinitely
            threadPool.execute {
                while (isRunning) {
                    try {
                        val socket = serverSocket?.accept() ?: break
                        threadPool.execute {
                            handleClient(socket)
                        }
                    } catch (e: Exception) {
                        if (isRunning) {
                            Log.w(TAG, "Error accepting connection", e)
                        }
                    }
                }
            }
            Log.d(TAG, "Server started successfully on port $port")
        } catch (e: Exception) {
            Log.e(TAG, "Error starting server on port $port", e)
            isRunning = false
        }
    }

    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing server socket", e)
        }
        serverSocket = null
        threadPool.shutdownNow()
        Log.d(TAG, "Server stopped")
    }

    private fun handleClient(socket: Socket) {
        synchronized(connectionLock) {
            activeConnections++
            onConnectionsChanged(activeConnections)
        }
        try {
            socket.use { s ->
                s.soTimeout = 30000 // 30s timeout for inactivity (increased for slow connections)
                try {
                    s.sendBufferSize = 2 * 1024 * 1024     // 2MB kernel send buffer for high-throughput 4K streaming
                    s.receiveBufferSize = 256 * 1024   // 256KB receive buffer for requests
                    s.tcpNoDelay = true                // Disable Nagle's algorithm to prevent micro-stutters
                    s.keepAlive = true                 // Enable TCP keepalive for long streams
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to optimize socket buffers", e)
                }
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val out = BufferedOutputStream(s.getOutputStream(), WRITE_BUFFER_SIZE)

                // Read request line
                val requestLine = reader.readLine()
                if (requestLine == null || requestLine.isBlank()) {
                    sendBadRequest(out)
                    return
                }
                val parts = requestLine.split(" ")
                if (parts.size < 2) {
                    sendBadRequest(out)
                    return
                }
                val method = parts[0].uppercase()
                val fullPath = parts[1]
                var path = if (fullPath.contains('?')) fullPath.substringBefore('?') else fullPath
                if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
                    val withoutProto = path.substringAfter("://")
                    path = if (withoutProto.contains('/')) {
                        "/" + withoutProto.substringAfter('/')
                    } else {
                        "/"
                    }
                }

                // Read all headers
                var rangeHeader: String? = null
                while (true) {
                    val line = reader.readLine()
                    if (line == null || line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substring(6).trim()
                    }
                }

                totalRequestsServed++

                when (method) {
                    "GET" -> {
                        when {
                            path == "/ping" -> handlePing(out)
                            path == "/info" -> handleInfo(out)
                            path == "/status" -> handleStatus(out)
                            path.startsWith("/video") -> handleVideo(out, rangeHeader)
                            else -> handleNotFound(out)
                        }
                    }
                    "HEAD" -> {
                        when {
                            path == "/ping" -> handlePingHead(out)
                            path == "/info" -> handleInfoHead(out)
                            path == "/status" -> handleStatusHead(out)
                            path.startsWith("/video") -> handleVideoHead(out)
                            else -> handleNotFound(out)
                        }
                    }
                    "OPTIONS" -> handleOptions(out)
                    else -> handleMethodNotAllowed(out)
                }
            }
        } catch (e: SocketException) {
            Log.d(TAG, "Client disconnected: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Error handling client", e)
        } finally {
            synchronized(connectionLock) {
                if (activeConnections > 0) {
                    activeConnections--
                }
                onConnectionsChanged(activeConnections)
            }
        }
    }

    private fun handlePing(out: OutputStream) {
        val json = """{"status": "online"}"""
        sendJsonResponse(out, 200, "OK", json)
    }

    private fun handlePingHead(out: OutputStream) {
        val json = """{"status": "online"}"""
        sendHeadResponse(out, 200, "OK", "application/json", json.toByteArray(Charsets.UTF_8).size.toLong())
    }

    private fun handleInfo(out: OutputStream) {
        val info = getStreamInfo()
        val json = if (info != null) {
            """{"title":"${info.title.escapeJson()}","size":${info.size},"device_name":"${info.deviceName.escapeJson()}"}"""
        } else {
            """{"status":"no_active_stream"}"""
        }
        sendJsonResponse(out, 200, "OK", json)
    }

    private fun handleInfoHead(out: OutputStream) {
        val info = getStreamInfo()
        val json = if (info != null) {
            """{"title":"${info.title.escapeJson()}","size":${info.size},"device_name":"${info.deviceName.escapeJson()}"}"""
        } else {
            """{"status":"no_active_stream"}"""
        }
        sendHeadResponse(out, 200, "OK", "application/json", json.toByteArray(Charsets.UTF_8).size.toLong())
    }

    private fun handleStatus(out: OutputStream) {
        val info = getStreamInfo()
        val uptime = if (info != null) System.currentTimeMillis() - info.startedAt else 0L
        val json = """{"status":"${if (info != null) "streaming" else "idle"}","active_connections":$activeConnections,"total_requests":$totalRequestsServed,"uptime_ms":$uptime}"""
        sendJsonResponse(out, 200, "OK", json)
    }

    private fun handleStatusHead(out: OutputStream) {
        val json = """{"status":"streaming","active_connections":$activeConnections,"total_requests":$totalRequestsServed}"""
        sendHeadResponse(out, 200, "OK", "application/json", json.toByteArray(Charsets.UTF_8).size.toLong())
    }

    /**
     * HEAD handler for /video — ExoPlayer sends this first to check Accept-Ranges and Content-Length.
     * Without this, ExoPlayer gets 405 and falls back to non-seekable streaming or fails.
     */
    private fun handleVideoHead(out: OutputStream) {
        val info = getStreamInfo()
        if (info == null) {
            handleNotFound(out)
            return
        }
        val mimeType = getMimeType(info.fileName, info.uri)
        val header = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: $mimeType\r\n" +
                "Content-Length: ${info.size}\r\n" +
                "Accept-Ranges: bytes\r\n" +
                "Cache-Control: no-cache, no-store\r\n" +
                "Connection: close\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                "Access-Control-Allow-Headers: Range\r\n" +
                "\r\n"
        out.write(header.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun handleVideo(out: OutputStream, rangeHeader: String?) {
        val info = getStreamInfo()
        if (info == null) {
            handleNotFound(out)
            return
        }

        val fileLength = info.size
        if (fileLength <= 0) {
            handleNotFound(out)
            return
        }

        val mimeType = getMimeType(info.fileName, info.uri)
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
                } else if (startStr.isNotEmpty()) {
                    // Open-ended range: "bytes=12345-"
                    // Serve the rest of the file
                    rangeEnd = fileLength - 1
                }
            }
        }

        // Validate range bounds
        if (rangeStart < 0) rangeStart = 0
        if (rangeEnd >= fileLength) rangeEnd = fileLength - 1
        if (rangeStart > rangeEnd) {
            // Send 416 Range Not Satisfiable
            val header = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                    "Content-Range: bytes */$fileLength\r\n" +
                    "Connection: close\r\n" +
                    "\r\n"
            out.write(header.toByteArray(Charsets.UTF_8))
            out.flush()
            return
        }

        try {
            val chunkLength = rangeEnd - rangeStart + 1

            if (isRangeRequest) {
                val header = "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Type: $mimeType\r\n" +
                        "Content-Length: $chunkLength\r\n" +
                        "Content-Range: bytes $rangeStart-$rangeEnd/$fileLength\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Cache-Control: no-cache, no-store\r\n" +
                        "Connection: close\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                        "Access-Control-Allow-Headers: Range\r\n" +
                        "\r\n"
                out.write(header.toByteArray(Charsets.UTF_8))
                out.flush()
                serveFileRange(info.uri, rangeStart, chunkLength, out)
            } else {
                val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: $mimeType\r\n" +
                        "Content-Length: $fileLength\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Cache-Control: no-cache, no-store\r\n" +
                        "Connection: close\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                        "Access-Control-Allow-Headers: Range\r\n" +
                        "\r\n"
                out.write(header.toByteArray(Charsets.UTF_8))
                out.flush()
                serveFileRange(info.uri, 0L, fileLength, out)
            }
        } catch (e: SocketException) {
            Log.d(TAG, "Client closed connection during video transfer: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Error sending video range: start=$rangeStart, end=$rangeEnd", e)
        }
    }

    private fun serveFileRange(uri: Uri, start: Long, length: Long, out: OutputStream) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return
        pfd.use {
            val fis = java.io.FileInputStream(pfd.fileDescriptor)
            fis.use {
                val channel = fis.channel
                channel.position(start)
                val buffer = ByteArray(READ_BUFFER_SIZE) // 256KB for smooth streaming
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

    private fun handleOptions(out: OutputStream) {
        val header = "HTTP/1.1 204 No Content\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                "Access-Control-Allow-Headers: Range\r\n" +
                "Access-Control-Max-Age: 86400\r\n" +
                "Connection: close\r\n" +
                "\r\n"
        out.write(header.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun sendJsonResponse(out: OutputStream, code: Int, status: String, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val response = "HTTP/1.1 $code $status\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "\r\n"
        out.write(response.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun sendHeadResponse(out: OutputStream, code: Int, status: String, contentType: String, contentLength: Long) {
        val response = "HTTP/1.1 $code $status\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: $contentLength\r\n" +
                "Connection: close\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "\r\n"
        out.write(response.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun sendBadRequest(out: OutputStream) {
        val body = "Bad Request"
        val response = "HTTP/1.1 400 Bad Request\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.length}\r\n" +
                "Connection: close\r\n" +
                "\r\n" +
                body
        try {
            out.write(response.toByteArray(Charsets.UTF_8))
            out.flush()
        } catch (_: Exception) {
            // Client may have already disconnected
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
                "Allow: GET, HEAD, OPTIONS\r\n" +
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

    private fun getMimeType(fileName: String, uri: Uri): String {
        val extension = fileName.substringAfterLast('.', "").lowercase(java.util.Locale.US)
        return when (extension) {
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "m4v" -> "video/x-m4v"
            "3gp" -> "video/3gpp"
            "ts" -> "video/mp2t"
            "flv" -> "video/x-flv"
            "wmv" -> "video/x-ms-wmv"
            "asf" -> "video/x-ms-asf"
            "mpeg", "mpg" -> "video/mpeg"
            "ogv", "ogg" -> "video/ogg"
            else -> {
                try {
                    context.contentResolver.getType(uri) ?: "video/mp4"
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to resolve MIME type for URI: $uri", e)
                    "video/mp4"
                }
            }
        }
    }

    companion object {
        private const val TAG = "VideoServer"
        private const val READ_BUFFER_SIZE = 256 * 1024  // 256KB read chunks
        private const val WRITE_BUFFER_SIZE = 128 * 1024 // 128KB write buffer
        private const val RANGE_CHUNK_SIZE = 64 * 1024 * 1024L // 64MB default chunk for open-ended ranges (optimized for 4K)
    }
}
