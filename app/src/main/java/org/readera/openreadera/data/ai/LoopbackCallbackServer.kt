package org.readera.openreadera.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/** Receives one OAuth redirect on 127.0.0.1. Requests with another path or state are ignored. */
internal class LoopbackCallbackServer : AutoCloseable {
    private val socket: ServerSocket = open()
    val redirectUri: String = "http://127.0.0.1:${socket.localPort}$PATH"

    suspend fun await(state: String, timeoutMs: Long): Map<String, String> = withContext(Dispatchers.IO) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        socket.soTimeout = POLL_MS
        while (System.nanoTime() < deadline) {
            currentCoroutineContext().ensureActive()
            val client = try { socket.accept() } catch (_: SocketTimeoutException) { continue }
            val parameters = try { client.use { answer(it, state) } } catch (_: IOException) { null }
            if (parameters != null) return@withContext parameters
        }
        throw AiException(AiErrorKind.GENERAL, "El inicio de sesión ha tardado demasiado. Inténtalo de nuevo.")
    }

    private fun answer(client: Socket, state: String): Map<String, String>? {
        client.soTimeout = READ_TIMEOUT_MS
        val requestLine = readLine(client) ?: return null
        val parts = requestLine.split(' ')
        val url = parts.getOrNull(1)?.takeIf { parts[0] == "GET" }?.let { "http://127.0.0.1$it".toHttpUrlOrNull() }
        val accepted = url != null && url.encodedPath == PATH && url.queryParameter("state") == state
        val body = if (accepted) SUCCESS_PAGE else "<!doctype html><title>Axiom</title>"
        val bytes = body.toByteArray()
        client.getOutputStream().apply {
            write(
                ("HTTP/1.1 ${if (accepted) "200 OK" else "404 Not Found"}\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                    "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray()
            )
            write(bytes)
            flush()
        }
        return url?.takeIf { accepted }?.let { valid ->
            valid.queryParameterNames.associateWith { valid.queryParameter(it).orEmpty() }
        }
    }

    private fun readLine(client: Socket): String? {
        val input = client.getInputStream()
        val line = StringBuilder()
        while (line.length < MAX_REQUEST_LINE) {
            val next = input.read()
            if (next < 0) return null
            if (next == '\n'.code) return line.toString().trimEnd('\r')
            line.append(next.toChar())
        }
        return null
    }

    override fun close() = socket.close()

    private companion object {
        const val PATH = "/auth/callback"
        const val PREFERRED_PORT = 1455
        const val POLL_MS = 500
        const val READ_TIMEOUT_MS = 5_000
        const val MAX_REQUEST_LINE = 16 * 1024
        const val SUCCESS_PAGE = "<!doctype html><html lang=\"es\"><meta name=\"viewport\" content=\"width=device-width\">" +
            "<title>Axiom</title><body style=\"font-family:sans-serif;padding:2rem\"><h1>Listo</h1>" +
            "<p>Cierra esta página para volver a Axiom.</p></body></html>"

        fun open(): ServerSocket {
            val address = InetAddress.getByName("127.0.0.1")
            return try { ServerSocket(PREFERRED_PORT, 8, address) } catch (_: IOException) { ServerSocket(0, 8, address) }
        }
    }
}
