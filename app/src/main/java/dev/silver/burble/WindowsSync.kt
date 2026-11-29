package dev.silver.burble

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume

/** One paired Windows receiver. The QR code authenticates its certificate and expires on the PC. */
object WindowsSync {
    enum class KeyStroke(internal val endpoint: String) {
        ENTER("enter"),
        SHIFT_ENTER("enter/shift"),
        CTRL_ENTER("enter/ctrl"),
        SHIFT_CTRL_ENTER("enter/shift-ctrl"),
        TAB("keys/tab"),
        SPACE("keys/space"),
        BACKSPACE("keys/backspace"),
        ESCAPE("keys/escape"),
        WINDOWS("keys/windows"),
        LEFT("keys/left"),
        UP("keys/up"),
        DOWN("keys/down"),
        RIGHT("keys/right"),
        SHIFT_TAB("keys/shift-tab"),
        CTRL_TAB("keys/ctrl-tab"),
        WIN_TAB("keys/win-tab"),
        ALT_TAB("keys/alt-tab"),
    }

    private const val PORT = 47371
    private const val MAX_BYTES = 64 * 1024
    private val plainText = "text/plain; charset=utf-8".toMediaType()
    private val secretFormat = Regex("[A-Za-z0-9_-]{43}")
    private val fingerprintFormat = Regex("[0-9a-f]{64}")

    private class Receiver(val address: String, val port: Int, val name: String, val fingerprint: String, val secret: String)

    private lateinit var preferences: SharedPreferences
    private var receiver: Receiver? = null
    private val _pairedPc = MutableStateFlow<String?>(null)
    val pairedPc = _pairedPc.asStateFlow()

    fun init(context: Context) {
        preferences = context.getSharedPreferences("windows_pairing", Context.MODE_PRIVATE)
        val qr = preferences.getString("receiver", null)
        receiver = qr?.let(::parse)
        _pairedPc.value = receiver?.name
    }

    /** A failed or cancelled attempt leaves the existing Android pairing in place. */
    suspend fun pair(qr: String): Dictation.ErrorKind? {
        val offer = parse(qr) ?: return Dictation.ErrorKind.WINDOWS_INVALID_QR
        val reply = request(offer, "pair", ByteArray(0))
        if (reply.error != null) return reply.error
        if (reply.code == 403) return Dictation.ErrorKind.WINDOWS_INVALID_QR
        val token = reply.token?.takeIf(secretFormat::matches) ?: return Dictation.ErrorKind.WINDOWS_FAILED
        val paired = Receiver(offer.address, offer.port, offer.name, offer.fingerprint, token)
        val record = Uri.Builder().scheme("burble").authority("pair").appendPath("v1")
            .appendQueryParameter("ip", paired.address)
            .appendQueryParameter("port", paired.port.toString())
            .appendQueryParameter("name", paired.name)
            .appendQueryParameter("pin", paired.fingerprint)
            .appendQueryParameter("code", paired.secret)
            .build()
        preferences.edit().putString("receiver", record.toString()).apply()
        receiver = paired
        _pairedPc.value = paired.name
        return null
    }

    fun forget() {
        preferences.edit().clear().apply()
        receiver = null
        _pairedPc.value = null
    }

    suspend fun send(text: String, thenEnter: Boolean = false): Dictation.ErrorKind? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return Dictation.ErrorKind.WINDOWS_TOO_LONG
        val pc = receiver ?: return Dictation.ErrorKind.WINDOWS_UNPAIRED
        val error = sendInput(pc, "transcript", bytes)
        if (error != null || !thenEnter) return error
        if (receiver !== pc || sendInput(pc, KeyStroke.ENTER.endpoint, ByteArray(0)) != null) {
            return Dictation.ErrorKind.WINDOWS_FOLLOWUP_ENTER_FAILED
        }
        return null
    }

    suspend fun pressKey(key: KeyStroke): Dictation.ErrorKind? {
        val pc = receiver ?: return Dictation.ErrorKind.WINDOWS_UNPAIRED
        return sendInput(pc, key.endpoint, ByteArray(0))
    }

    private suspend fun sendInput(pc: Receiver, endpoint: String, bytes: ByteArray): Dictation.ErrorKind? {
        val reply = request(pc, endpoint, bytes)
        return reply.error ?: when (reply.code) {
            204 -> null
            403 -> Dictation.ErrorKind.WINDOWS_UNPAIRED
            404 -> Dictation.ErrorKind.WINDOWS_UPDATE_REQUIRED
            409 -> Dictation.ErrorKind.WINDOWS_NO_TARGET
            412 -> Dictation.ErrorKind.WINDOWS_UPDATE_REQUIRED
            413 -> Dictation.ErrorKind.WINDOWS_TOO_LONG
            422 -> Dictation.ErrorKind.WINDOWS_UNSUPPORTED_TEXT
            423 -> Dictation.ErrorKind.WINDOWS_INPUT_FAILED
            503 -> Dictation.ErrorKind.WINDOWS_CLIPBOARD_BUSY
            else -> Dictation.ErrorKind.WINDOWS_FAILED
        }
    }

    private fun parse(raw: String): Receiver? {
        if (raw.length > 1024) return null
        val uri = Uri.parse(raw)
        if (uri.scheme != "burble" || uri.encodedAuthority != "pair" || uri.encodedPath != "/v1") return null
        val address = uri.getQueryParameter("ip") ?: return null
        val parts = address.split('.')
        if (parts.size != 4 || parts.any { it.toIntOrNull()?.takeIf { n -> n in 0..255 }?.toString() != it }) return null
        if (parts[0].toInt() !in 1..223 || parts[0] == "127") return null
        val port = uri.getQueryParameter("port")?.let {
            it.toIntOrNull()?.takeIf { number -> number in 1..65535 && number.toString() == it } ?: return null
        } ?: PORT
        val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() && it.length <= 64 } ?: return null
        val pin = uri.getQueryParameter("pin")?.takeIf(fingerprintFormat::matches) ?: return null
        val code = uri.getQueryParameter("code")?.takeIf(secretFormat::matches) ?: return null
        return Receiver(address, port, name, pin, code)
    }

    private class Reply(val code: Int = 0, val token: String? = null, val error: Dictation.ErrorKind? = null)

    private suspend fun request(pc: Receiver, endpoint: String, bytes: ByteArray): Reply =
        suspendCancellableCoroutine { continuation ->
            val trust = PinnedCertificate(pc.fingerprint)
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            val headersStarted = AtomicBoolean()
            val client = OkHttpClient.Builder()
                .sslSocketFactory(tls.socketFactory, trust)
                // The exact leaf is authenticated by the QR pin, independently of its name.
                .hostnameVerifier { ip, session ->
                    ip == pc.address && trust.matches(session.peerCertificates.firstOrNull())
                }
                .proxy(Proxy.NO_PROXY)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(3, TimeUnit.SECONDS)
                .callTimeout(7, TimeUnit.SECONDS)
                .eventListener(object : EventListener() {
                    override fun requestHeadersStart(call: Call) { headersStarted.set(true) }
                })
                .build()
            val call = client.newCall(
                Request.Builder().url("https://${pc.address}:${pc.port}/v1/$endpoint")
                    .header("Authorization", "Bearer ${pc.secret}")
                    .post(bytes.toRequestBody(plainText))
                    .build(),
            )
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resume(Reply(error = networkError(e, headersStarted.get())))
                }

                override fun onResponse(call: Call, response: Response) {
                    val reply = try {
                        response.use {
                            val body = it.body?.source()
                            val token = if (endpoint == "pair" && it.code == 200 && body != null && !body.request(44)) {
                                body.readUtf8()
                            } else null
                            Reply(it.code, token)
                        }
                    } catch (e: IOException) {
                        Reply(error = networkError(e, headersStarted.get()))
                    } finally {
                        client.connectionPool.evictAll()
                    }
                    continuation.resume(reply)
                }
            })
        }

    private fun networkError(e: IOException, headersStarted: Boolean) = when {
        e is SSLPeerUnverifiedException || e.cause is CertificateException -> Dictation.ErrorKind.WINDOWS_IDENTITY_CHANGED
        headersStarted -> Dictation.ErrorKind.WINDOWS_NO_CONFIRMATION
        else -> Dictation.ErrorKind.WINDOWS_OFFLINE
    }

    private class PinnedCertificate(fingerprint: String) : X509TrustManager {
        private val expected = fingerprint.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        fun matches(leaf: Certificate?): Boolean {
            if (leaf !is X509Certificate) return false
            val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
            return MessageDigest.isEqual(expected, actual)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            val leaf = chain.firstOrNull() ?: throw CertificateException("Missing Burble certificate")
            if (!matches(leaf)) throw CertificateException("Burble certificate changed")
            leaf.checkValidity()
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            throw CertificateException("Client certificates are not supported")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
