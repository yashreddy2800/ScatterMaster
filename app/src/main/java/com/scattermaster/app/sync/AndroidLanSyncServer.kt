package com.scattermaster.app.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket

/**
 * Lightweight Android HTTP `/sync` receiver (`_scattermaster-android._tcp.`, port 8766)
 * so ScatterMasterMac can push new thoughts / deletions directly to Android over Wi-Fi
 * immediately on save (< 1 second latency).
 */
class AndroidLanSyncServer(
    private val context: Context,
    private val onMergeEnvelope: suspend (SyncEnvelope) -> SyncEnvelope,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsdManager = context.getSystemService(NsdManager::class.java)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null
    private var regListener: NsdManager.RegistrationListener? = null

    fun start() {
        if (running) return
        running = true
        scope.launch {
            runCatching {
                val ss = ServerSocket(PORT)
                serverSocket = ss
                registerNsdService(ss.localPort)
                while (running) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }.onFailure { err ->
                Log.w("AndroidLanSync", "Android peer server stopped: ${err.message}")
            }
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        regListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        regListener = null
    }

    private fun registerNsdService(port: Int) {
        val mgr = nsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "ScatterMaster ${Build.MODEL}"
            serviceType = "_scattermaster-android._tcp."
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        regListener = listener
        runCatching { mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 10_000
            val input = BufferedInputStream(sock.getInputStream())
            val headerBytes = ByteArrayOutputStream()
            var prev4 = 0
            while (true) {
                val b = input.read()
                if (b < 0) return
                headerBytes.write(b)
                prev4 = (prev4 shl 8) or (b and 0xFF)
                if (prev4 == 0x0D0A0D0A) break
                if (headerBytes.size() > 32_768) return
            }
            val headerText = headerBytes.toString(Charsets.UTF_8.name())
            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
            val contentLength = headerText.lines()
                .firstOrNull { it.startsWith("content-length:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
                ?.toIntOrNull()
                ?: 0

            val bodyBytes = ByteArray(contentLength.coerceAtLeast(0))
            var offset = 0
            while (offset < bodyBytes.size) {
                val n = input.read(bodyBytes, offset, bodyBytes.size - offset)
                if (n <= 0) break
                offset += n
            }

            val (status, respJson) = when {
                firstLine.startsWith("GET /health") -> "200 OK" to """{"status":"ok"}"""
                firstLine.startsWith("POST /sync") -> {
                    val result = runCatching {
                        val remote = json.decodeFromString<SyncEnvelope>(String(bodyBytes, 0, offset, Charsets.UTF_8))
                        val merged = onMergeEnvelope(remote)
                        json.encodeToString(merged)
                    }
                    result.fold(
                        onSuccess = { "200 OK" to it },
                        onFailure = { "400 Bad Request" to """{"error":"${it.message.orEmpty().replace("\"", "'")}"}""" },
                    )
                }
                else -> "404 Not Found" to """{"error":"Not found"}"""
            }

            val payloadBytes = respJson.toByteArray(Charsets.UTF_8)
            val responseHeader = "HTTP/1.1 $status\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${payloadBytes.size}\r\nConnection: close\r\n\r\n"
            val out = sock.getOutputStream()
            out.write(responseHeader.toByteArray(Charsets.UTF_8))
            out.write(payloadBytes)
            out.flush()
        }
    }

    companion object {
        const val PORT = 8766
    }
}
