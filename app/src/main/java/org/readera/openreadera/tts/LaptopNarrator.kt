package org.readera.openreadera.tts

import android.content.Context
import android.util.Base64
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.*
import org.json.JSONObject

/** The local build includes only the laptop public certificate, never the private key. */
internal class LaptopNarrator(private val context: Context, private val speaker: String) : AutoCloseable {
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var closed = false
    private val certificate by lazy {
        context.assets.open("narrator.pem").use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }
    }

    private fun connect(): SSLSocket {
        val ip = certificate.subjectAlternativeNames!!.first { it.first() == 7 }[1] as String
        val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("laptop", certificate)
        }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
        val tls = SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }
        val client = tls.socketFactory.createSocket() as SSLSocket
        socket = client
        check(!closed)
        client.soTimeout = 240000
        client.connect(InetSocketAddress(ip, 18443), 6000)
        client.startHandshake()
        check(client.session.peerCertificates.first() == certificate)
        return client
    }

    @Synchronized fun synthesize(text: String): FloatArray {
        check(!closed)
        val client = socket ?: connect()
        val style = when {
            text.contains('?') -> "Expressive, curious question, natural pace."
            text.contains('!') -> "Lively expressive dialogue with emphasis."
            else -> "Warm audiobook narration, natural rhythm. Preserve the mood and punctuation."
        }
        val request = JSONObject().put("text", text).put("speaker", speaker)
            .put("style", "Speak fluent native Spanish from Spain. $style").toString().toByteArray()
        DataOutputStream(client.outputStream).apply {
            writeInt(request.size)
            write(request)
            flush()
        }
        val input = DataInputStream(client.inputStream)
        val size = input.readInt()
        check(size in 1..8000000)
        val reply = JSONObject(String(ByteArray(size).also { input.readFully(it) }, Charsets.UTF_8))
        val buffer = ByteBuffer.wrap(Base64.decode(reply.getString("pcm"), Base64.DEFAULT))
            .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        check(buffer.remaining() > 0)
        return FloatArray(buffer.remaining()) { buffer.get() / 32768f }
    }

    override fun close() {
        closed = true
        val old = socket
        socket = null
        if (old != null) kotlin.concurrent.thread(isDaemon = true) { runCatching { old.close() } }
    }
}
