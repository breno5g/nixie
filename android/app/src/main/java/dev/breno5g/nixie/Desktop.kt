package dev.breno5g.nixie

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * The TLS connection to the paired desktop. Call [send] from one thread only.
 * The desktop's certificate is pinned to the fingerprint from the pairing link, so nobody else on the network can listen in.
 */
class Desktop(private val context: Context) {
    private var socket: SSLSocket? = null
    @Volatile private var open = false
    private var lastFailure = 0L

    /** Forget the back-off, so the next send dials at once ("Try again"). Network thread only. */
    fun retryNow() {
        lastFailure = 0L
        close()
    }

    fun send(line: String) {
        val pairing = Pairing.load(context) ?: return
        // A write into a connection the desktop already closed can look fine; the reader thread notices, and we redial once.
        repeat(2) {
            val s = socket?.takeIf { open } ?: connect(pairing) ?: return
            try {
                s.outputStream.write(line.toByteArray())
                s.outputStream.flush()
                return
            } catch (e: IOException) {
                close()
            }
        }
    }

    fun close() {
        open = false
        runCatching { socket?.close() }
        socket = null
    }

    private fun connect(p: Pairing): SSLSocket? {
        close()
        // Don't hammer a desktop that's off or away: a navigation app updates every second.
        if (SystemClock.elapsedRealtime() - lastFailure < RETRY_MS) return null
        Status.set(context, Link.CONNECTING)
        for (host in p.hosts) {
            try {
                val raw = Socket().apply { connect(InetSocketAddress(host, p.port), 3000) }
                val s = pinned(p.fingerprint).socketFactory.createSocket(raw, host, p.port, true) as SSLSocket
                s.startHandshake()
                val hello = JSONObject().put("type", "hello").put("v", 1).put("token", p.token).put("device", deviceName())
                s.outputStream.write("$hello\n".toByteArray())
                socket = s
                open = true
                listen(s, p.name)
                return s
            } catch (e: Exception) {
                // What happened and what to do (the family's writing rules); the exception goes to the log, not the person.
                android.util.Log.i("Nixie", "connect to $host failed", e)
            }
        }
        Status.set(context, Link.UNREACHABLE)
        lastFailure = SystemClock.elapsedRealtime()
        return null
    }

    /** The desktop only says hello back; reading until it hangs up is how we learn the connection is gone. */
    private fun listen(s: SSLSocket, name: String) = thread(isDaemon = true) {
        var welcomed = false
        try {
            s.inputStream.bufferedReader().forEachLine {
                if (runCatching { JSONObject(it).getString("type") }.getOrNull() == "welcome") {
                    welcomed = true
                    Status.set(context, Link.CONNECTED)
                }
            }
        } catch (_: IOException) {
        }
        if (socket === s) open = false
        // Closed right after the hello: the computer no longer knows this phone's token.
        Status.set(context, if (welcomed) Link.IDLE else Link.REFUSED)
    }

    private fun deviceName() =
        android.provider.Settings.Global.getString(context.contentResolver, "device_name") ?: android.os.Build.MODEL

    companion object {
        private const val RETRY_MS = 15_000L

        fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        private fun pinned(fingerprint: String): SSLContext {
            val trust = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException()
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    if (!MessageDigest.isEqual(sha256(chain[0].encoded).toByteArray(), fingerprint.toByteArray()))
                        throw CertificateException("not the paired desktop")
                }
                override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
            }
            return SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        }
    }
}

/** Where the connection to the paired computer stands; the home screen words it. */
enum class Link { PAIRED, CONNECTING, CONNECTED, IDLE, UNREACHABLE, REFUSED }

object Status {
    fun get(context: Context): Link =
        runCatching { Link.valueOf(Pairing.prefs(context).getString("link", null)!!) }.getOrDefault(Link.PAIRED)

    fun set(context: Context, link: Link) = Pairing.prefs(context).edit().putString("link", link.name).apply()
}
