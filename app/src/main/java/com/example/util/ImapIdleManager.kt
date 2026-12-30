package com.example.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

sealed class ImapConnectionState {
    data object Disconnected : ImapConnectionState()
    data class NotAuthenticated(val host: String) : ImapConnectionState()
    data class Connecting(val host: String) : ImapConnectionState()
    data class IdleActive(val host: String, val supportsIdle: Boolean, val lastHeartbeatMs: Long) : ImapConnectionState()
    data class Error(val message: String) : ImapConnectionState()
}

/**
 * Lightweight TLS IMAP4rev1 connection & IDLE capability manager using standard Java SSLSocket
 * with strict TLS hostname verification (RFC 2818 / HTTPS endpoint identification).
 */
class ImapIdleManager(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<ImapConnectionState>(ImapConnectionState.Disconnected)
    val state: StateFlow<ImapConnectionState> = _state.asStateFlow()

    private var idleJob: Job? = null

    fun start(rawHost: String, port: Int = 993, isAuthenticated: Boolean = false) {
        stop()
        val hostCheck = UrlValidator.validatePublicHost(rawHost)
        if (hostCheck.isFailure) {
            _state.value = ImapConnectionState.Error(
                hostCheck.exceptionOrNull()?.localizedMessage ?: "Ungültiger IMAP-Host"
            )
            return
        }
        if (port !in 1..65535) {
            _state.value = ImapConnectionState.Error("Ungültiger IMAP-Port: $port")
            return
        }
        val host = hostCheck.getOrThrow()

        if (!isAuthenticated) {
            _state.value = ImapConnectionState.NotAuthenticated(host)
            return
        }

        idleJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                var plainSocket: Socket? = null
                var socket: SSLSocket? = null
                try {
                    _state.value = ImapConnectionState.Connecting(host)
                    val safeAddr = InetAddress.getAllByName(host)
                        .firstOrNull { !UrlValidator.isPrivateOrReserved(it) }
                        ?: throw UnknownHostException("Zieladresse ist aus Sicherheitsgründen blockiert.")

                    plainSocket = Socket().apply {
                        connect(InetSocketAddress(safeAddr, port), 10_000)
                        soTimeout = 25_000
                    }

                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    socket = (factory.createSocket(plainSocket, host, port, true) as SSLSocket).apply {
                        val params = sslParameters
                        params.endpointIdentificationAlgorithm = "HTTPS"
                        params.serverNames = listOf(SNIHostName(host))
                        sslParameters = params
                        soTimeout = 25_000
                        startHandshake()
                    }

                    val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
                    if (!verifier.verify(host, socket.session)) {
                        throw SSLPeerUnverifiedException("TLS-Zertifikat passt nicht zum Host $host.")
                    }

                    val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                    val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))

                    val greeting = reader.readLine().orEmpty()
                    if (!greeting.startsWith("* OK", ignoreCase = true)) {
                        throw IllegalStateException("Unerwartete IMAP-Antwort.")
                    }

                    writer.write("A001 CAPABILITY\r\n")
                    writer.flush()

                    var supportsIdle = false
                    var linesRead = 0
                    while (isActive && linesRead < 32) {
                        val line = reader.readLine() ?: break
                        linesRead++
                        if (line.contains("IDLE", ignoreCase = true)) {
                            supportsIdle = true
                        }
                        if (line.startsWith("A001 ")) break
                    }

                    _state.value = ImapConnectionState.IdleActive(
                        host = host,
                        supportsIdle = supportsIdle,
                        lastHeartbeatMs = System.currentTimeMillis()
                    )

                    while (isActive && !socket.isClosed) {
                        delay(60_000)
                        writer.write("A002 NOOP\r\n")
                        writer.flush()
                        var noopOk = false
                        var noopLines = 0
                        while (isActive && noopLines < 32) {
                            val resp = reader.readLine() ?: break
                            noopLines++
                            if (resp.startsWith("A002 OK", ignoreCase = true)) {
                                noopOk = true
                                break
                            }
                            if (resp.startsWith("A002 ")) break
                        }
                        if (noopOk) {
                            _state.value = ImapConnectionState.IdleActive(
                                host = host,
                                supportsIdle = supportsIdle,
                                lastHeartbeatMs = System.currentTimeMillis()
                            )
                        } else {
                            break
                        }
                    }
                } catch (e: Exception) {
                    if (isActive) {
                        _state.value = ImapConnectionState.Error(
                            e.localizedMessage ?: "Verbindung zu $host:$port fehlgeschlagen"
                        )
                        delay(30_000)
                    }
                } finally {
                    runCatching { socket?.close() }
                    runCatching { plainSocket?.close() }
                }
            }
        }
    }

    fun stop() {
        idleJob?.cancel()
        idleJob = null
        _state.value = ImapConnectionState.Disconnected
    }
}
