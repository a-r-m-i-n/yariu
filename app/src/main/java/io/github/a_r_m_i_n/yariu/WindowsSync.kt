package io.github.a_r_m_i_n.yariu

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume

/** The QR code authenticates a Windows receiver's certificate and expires on the PC. */
object WindowsSync {
    internal enum class TrackpadEvent(val code: Int) {
        HEARTBEAT(0), MOVE(1), WHEEL(2), LEFT_DOWN(3), LEFT_UP(4), RIGHT_DOWN(5), RIGHT_UP(6),
        LEFT_CLICK(7), RIGHT_CLICK(8), SWIPE_UP(9), SWIPE_DOWN(10), SWIPE_LEFT(11), SWIPE_RIGHT(12),
        PINCH_START(14), PINCH_UPDATE(15), PINCH_END(16), PAN_START(17), PAN_UPDATE(18), PAN_END(19),
    }

    internal sealed interface TrackpadState {
        data object Connecting : TrackpadState
        data class Failed(val message: Int, val canFallback: Boolean = false) : TrackpadState

        class Connected(
            private val socket: WebSocket,
            val pinchError: Int? = null,
            val nativePan: Boolean = false,
            private val isCurrent: () -> Boolean,
        ) : TrackpadState {
            fun send(event: TrackpadEvent, x: Int = 0, y: Int = 0) {
                if (!isCurrent()) return
                // Don't replay a backlog of pointer input over a stalled connection.
                if (socket.queueSize() > 512) {
                    socket.cancel()
                    return
                }
                val packet = ByteBuffer.allocate(5).put(event.code.toByte())
                    .putShort(x.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                    .putShort(y.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                socket.send(packet.array().toByteString())
            }
        }
    }

    data class KeyStroke(val key: WindowsKey, val modifiers: Set<WindowsModifier> = emptySet()) {
        internal val token: String
            get() = WindowsModifier.entries.filter { it in modifiers }
                .joinToString("", postfix = key.token) { "${it.token}-" }

        internal val endpoint: String
            get() = when (this) {
                ENTER -> "enter"
                SHIFT_ENTER -> "enter/shift"
                CTRL_ENTER -> "enter/ctrl"
                SHIFT_CTRL_ENTER -> "enter/shift-ctrl"
                else -> "keys/$token"
            }

        companion object {
            val ENTER = KeyStroke(WindowsKey.ENTER)
            val SHIFT_ENTER = KeyStroke(WindowsKey.ENTER, setOf(WindowsModifier.SHIFT))
            val CTRL_ENTER = KeyStroke(WindowsKey.ENTER, setOf(WindowsModifier.CTRL))
            val SHIFT_CTRL_ENTER = KeyStroke(WindowsKey.ENTER, setOf(WindowsModifier.CTRL, WindowsModifier.SHIFT))

            internal fun fromToken(token: String): KeyStroke? {
                val parts = token.split('-')
                val key = WindowsKey.entries.firstOrNull { it.token == parts.last() } ?: return null
                val modifiers = parts.dropLast(1).map { part ->
                    WindowsModifier.entries.firstOrNull { it.token == part } ?: return null
                }.toSet()
                if (modifiers.isNotEmpty() && WindowsModifier.entries.any { it.key == key }) return null
                return KeyStroke(key, modifiers).takeIf { it.token == token }
            }
        }
    }

    enum class Transport(val label: Int) {
        NETWORK(R.string.sync_transport_network),
        BLUETOOTH(R.string.sync_transport_bluetooth),
    }

    internal enum class Mode { NETWORK, BLUETOOTH, AUTO }

    internal data class Connections(val selected: Mode, val network: Boolean, val bluetooth: Boolean)
    internal data class Target(val id: String, val name: String, val address: String, val connections: Connections)
    internal data class Targets(val saved: List<Target> = emptyList(), val activeId: String? = null, val revision: Long = 0) {
        val active get() = saved.firstOrNull { it.id == activeId }
    }

    private const val PORT = 47371
    private const val MAX_BYTES = 64 * 1024
    private val plainText = "text/plain; charset=utf-8".toMediaType()
    private val secretFormat = Regex("[A-Za-z0-9_-]{43}")
    private val fingerprintFormat = Regex("[0-9a-f]{64}")
    private val bluetoothAddressFormat = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

    private data class NetworkEndpoint(val address: String, val port: Int)

    private data class Receiver(
        val network: NetworkEndpoint?,
        val bluetooth: String?,
        val name: String,
        val fingerprint: String,
        val secret: String,
        val preferredMode: Mode? = null,
    ) {
        val mode: Mode
            get() = preferredMode ?: when {
                supports(Mode.AUTO) -> Mode.AUTO
                network != null -> Mode.NETWORK
                else -> Mode.BLUETOOTH
            }

        fun supports(mode: Mode) = when (mode) {
            Mode.NETWORK -> network != null
            Mode.BLUETOOTH -> bluetooth != null
            Mode.AUTO -> network != null && bluetooth != null
        }
    }

    private data class Route(val transport: Transport, val wifi: Network? = null)

    private lateinit var context: Context
    private lateinit var connectivity: ConnectivityManager
    private val wifiNetworks = MutableStateFlow<List<Network>>(emptyList())
    private lateinit var preferences: SharedPreferences
    @Volatile
    private var receiver: Receiver? = null
    private var receivers: List<Receiver> = emptyList()
    private val _targets = MutableStateFlow(Targets())
    internal val targets = _targets.asStateFlow()

    fun init(context: Context) {
        this.context = context.applicationContext
        connectivity = this.context.getSystemService(ConnectivityManager::class.java)
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = wifiNetworks.update { it + network }
                override fun onLost(network: Network) = wifiNetworks.update { it - network }
            },
        )
        preferences = context.getSharedPreferences("windows_pairing", Context.MODE_PRIVATE)
        val records = preferences.getString("receivers", null)
        if (records != null) {
            try {
                val saved = JSONObject(records)
                val items = saved.getJSONArray("items")
                val list = (0 until items.length()).mapNotNull { index ->
                    val item = items.getJSONObject(index)
                    // The old "transport" field also stored implicit defaults.
                    readReceiver(item.getString("record"), item.optString("preferredTransport"))
                }
                updateReceivers(list, saved.optString("active"))
            } catch (_: JSONException) {
                updateReceivers(emptyList(), null)
            }
            return
        }
        val legacy = preferences.getString("receiver", null)?.let(::parse)
        if (legacy != null) saveReceivers(listOf(legacy), legacy.fingerprint)
    }

    private fun readReceiver(record: String?, transport: String?): Receiver? {
        val saved = record?.let(::parse) ?: return null
        val mode = Mode.entries.firstOrNull { it.name == transport && saved.supports(it) }
        return saved.copy(preferredMode = mode)
    }

    internal fun isBluetoothOffer(qr: String): Boolean = parse(qr)?.bluetooth != null

    /** A failed or cancelled attempt leaves all existing Android pairings in place. */
    suspend fun pair(qr: String): Dictation.ErrorKind? {
        val offer = parse(qr) ?: return Dictation.ErrorKind.WINDOWS_INVALID_QR
        val previous = receivers.firstOrNull { it.fingerprint == offer.fingerprint }
        val transport = if (offer.bluetooth != null) Transport.BLUETOOTH else Transport.NETWORK
        val reply = request(offer, Route(transport), "pair", ByteArray(0), previous?.secret)
        if (reply.error != null) return reply.error
        if (reply.code == 403) return Dictation.ErrorKind.WINDOWS_INVALID_QR
        val token = reply.token?.takeIf(secretFormat::matches) ?: return Dictation.ErrorKind.WINDOWS_FAILED
        val updated = offer.copy(
            network = offer.network ?: previous?.network,
            bluetooth = offer.bluetooth ?: previous?.bluetooth,
            secret = token,
            preferredMode = previous?.preferredMode,
        )
        if (updated == previous) return null
        val activeId = if (receivers.isEmpty()) updated.fingerprint else _targets.value.activeId
        val list = if (previous == null) receivers + updated else receivers.map {
            if (it.fingerprint == updated.fingerprint) updated else it
        }
        saveReceivers(list, activeId)
        return null
    }

    internal fun selectTarget(id: String) {
        if (id != _targets.value.activeId && receivers.any { it.fingerprint == id }) saveReceivers(receivers, id)
    }

    internal fun selectMode(id: String, mode: Mode) {
        val pc = receiver?.takeIf { it.fingerprint == id } ?: return
        if (mode == pc.mode || !pc.supports(mode)) return
        val updated = pc.copy(preferredMode = mode.takeUnless { it == Mode.AUTO })
        saveReceivers(receivers.map { if (it === pc) updated else it }, id)
    }

    private fun encodeReceiver(pc: Receiver): String =
        Uri.Builder().scheme("yariu").authority("pair").appendPath("v1")
            .appendQueryParameter("name", pc.name)
            .appendQueryParameter("pin", pc.fingerprint)
            .appendQueryParameter("code", pc.secret)
            .apply {
                pc.network?.let {
                    appendQueryParameter("ip", it.address)
                    appendQueryParameter("port", it.port.toString())
                }
                pc.bluetooth?.let { appendQueryParameter("bt", it) }
            }
            .build().toString()

    private fun saveReceivers(list: List<Receiver>, activeId: String?) {
        val items = JSONArray()
        list.forEach { pc ->
            items.put(JSONObject().put("record", encodeReceiver(pc)).put("preferredTransport", pc.preferredMode?.name))
        }
        val saved = JSONObject().put("items", items).put("active", activeId)
        preferences.edit().putString("receivers", saved.toString()).remove("receiver").remove("transport").apply()
        updateReceivers(list, activeId)
    }

    private fun updateReceivers(list: List<Receiver>, activeId: String?) {
        val pc = list.firstOrNull { it.fingerprint == activeId }
        val changed = receiver !== pc
        receivers = list
        receiver = pc
        val revision = _targets.value.revision + if (changed) 1 else 0
        _targets.value = Targets(list.map {
            val address = when (it.mode) {
                Mode.NETWORK -> checkNotNull(it.network).address
                Mode.BLUETOOTH -> checkNotNull(it.bluetooth)
                Mode.AUTO -> "${checkNotNull(it.network).address} · ${checkNotNull(it.bluetooth)}"
            }
            Target(it.fingerprint, it.name, address, Connections(it.mode, it.network != null, it.bluetooth != null))
        }, pc?.fingerprint, revision)
        if (changed) Dictation.stopWindowsDelivery()
    }

    internal fun forget(id: String) {
        saveReceivers(receivers.filterNot { it.fingerprint == id }, _targets.value.activeId?.takeUnless { it == id })
    }

    internal class UndoOffer(val id: UUID, val count: Int, val expiresAt: Long, val revision: Long)

    data class DeliveryError(
        val kind: Dictation.ErrorKind,
        val transport: Transport? = null,
        val firstTransport: Transport? = null,
    ) {
        fun message(context: Context): String {
            val detail = context.getString(kind.message())
            val connection = transport ?: return detail
            val label = context.getString(connection.label)
            return if (firstTransport == null) context.getString(R.string.sync_error_transport, label, detail)
            else context.getString(R.string.sync_error_fallback, context.getString(firstTransport.label), label, detail)
        }
    }

    internal data class TranscriptDelivery(val error: DeliveryError? = null, val undo: UndoOffer? = null)

    internal suspend fun send(text: String, thenEnter: Boolean = false, clipboard: Boolean = false): TranscriptDelivery {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return TranscriptDelivery(DeliveryError(Dictation.ErrorKind.WINDOWS_TOO_LONG))
        val pc = receiver ?: return TranscriptDelivery(DeliveryError(Dictation.ErrorKind.WINDOWS_UNPAIRED))
        val revision = _targets.value.revision
        val settings = Prefs.settings.value
        val id = if (!thenEnter && settings.syncTranscript) UUID.randomUUID() else null
        val undoSeconds = settings.windowsUndoSeconds
        val query = buildList {
            if (id != null) add("undo=$id&undoSeconds=$undoSeconds")
            if (!clipboard && settings.windowsAutoSpacing) add("autoSpacing=1")
        }
        val path = if (clipboard) "clipboard-paste" else "transcript"
        val endpoint = if (query.isEmpty()) path else query.joinToString("&", prefix = "$path?")
        var input = requestInput(pc, endpoint, bytes)
        // An older receiver can still paste clipboard text with spacing disabled.
        if (clipboard && input.reply.code == 404 && text.isNotBlank()) {
            val legacy = endpoint.replaceFirst(path, "transcript")
            input = InputReply(input.route, request(pc, input.route, legacy, bytes), input.firstTransport)
        }
        input.error()?.let { return TranscriptDelivery(it) }
        if (thenEnter && (_targets.value.revision != revision ||
                request(pc, input.route, KeyStroke.ENTER.endpoint, ByteArray(0)).inputError() != null)) {
            return TranscriptDelivery(input.deliveryError(Dictation.ErrorKind.WINDOWS_FOLLOWUP_ENTER_FAILED))
        }
        val undo = if (id != null && _targets.value.revision == revision) {
            // Receivers that predate the setting always expire offers after eight seconds.
            val seconds = minOf(undoSeconds, input.reply.undoSeconds ?: DEFAULT_WINDOWS_UNDO_SECONDS)
            input.reply.undoCount?.let { UndoOffer(id, it, SystemClock.elapsedRealtime() + seconds * 1_000L, revision) }
        } else null
        return TranscriptDelivery(undo = undo)
    }

    internal suspend fun undo(offer: UndoOffer): DeliveryError? {
        if (offer.revision != _targets.value.revision) return DeliveryError(Dictation.ErrorKind.WINDOWS_UNDO_UNAVAILABLE)
        val pc = receiver ?: return DeliveryError(Dictation.ErrorKind.WINDOWS_UNPAIRED)
        val input = requestInput(pc, "undo/${offer.id}", ByteArray(0))
        return if (input.reply.code == 423) input.deliveryError(Dictation.ErrorKind.WINDOWS_UNDO_FAILED) else input.error()
    }

    internal suspend fun pressKey(key: KeyStroke): DeliveryError? {
        val pc = receiver ?: return DeliveryError(Dictation.ErrorKind.WINDOWS_UNPAIRED)
        return requestInput(pc, key.endpoint, ByteArray(0)).error()
    }

    internal data class FileDelivery(val message: Int? = null, val connectionError: DeliveryError? = null) {
        fun error(context: Context): String? = message?.let(context::getString) ?: connectionError?.message(context)
    }

    internal suspend fun sendFile(
        targetId: String, name: String, body: RequestBody, batch: UUID?, last: Boolean,
    ): FileDelivery {
        val pc = receivers.firstOrNull { it.fingerprint == targetId }
            ?: return FileDelivery(connectionError = DeliveryError(Dictation.ErrorKind.WINDOWS_UNPAIRED))
        val endpoint = "files?name=${Uri.encode(name)}" + if (batch == null) "" else "&batch=$batch&last=${if (last) 1 else 0}"
        val input = requestWithFallback(pc, endpoint, body, file = true)
        return when (input.reply.code) {
            204 -> FileDelivery()
            413 -> FileDelivery(message = R.string.transfer_too_large)
            507 -> FileDelivery(message = R.string.transfer_windows_save_failed)
            else -> FileDelivery(connectionError = input.error())
        }
    }

    internal suspend fun finishFileBatch(targetId: String, batch: UUID) {
        val pc = receivers.firstOrNull { it.fingerprint == targetId } ?: return
        requestInput(pc, "files/batch/$batch/finish", ByteArray(0))
    }

    internal fun trackpad() = flow<TrackpadState> {
        val pc = receiver
        val revision = _targets.value.revision
        if (pc == null) {
            emit(TrackpadState.Failed(R.string.sync_unpaired))
            return@flow
        }

        val routes = routes(pc)
        for ((index, route) in routes.withIndex()) {
            var fallback = false
            trackpadConnection(pc, route, revision).collect { state ->
                if (state is TrackpadState.Failed && state.canFallback && index < routes.lastIndex) {
                    fallback = true
                } else emit(state)
            }
            if (!fallback || revision != _targets.value.revision) break
        }
    }

    private fun trackpadConnection(pc: Receiver, route: Route, revision: Long) = flow<TrackpadState> {
        if (route.transport == Transport.NETWORK) {
            val network = checkNotNull(pc.network)
            emitAll(trackpadSocket(pc, route, network.address, network.port, revision))
            return@flow
        }
        BluetoothTunnel.withConnection(context, checkNotNull(pc.bluetooth), trackpad = true) { port ->
            emitAll(trackpadSocket(pc, route, BluetoothTunnel.HOST, port, revision))
        }
    }.catch { error ->
        when (error) {
            is BluetoothTunnel.Unavailable -> emit(TrackpadState.Failed(error.error.message(), canFallback = true))
            is IOException -> emit(TrackpadState.Failed(R.string.sync_bluetooth_offline))
            else -> throw error
        }
    }

    private fun trackpadSocket(pc: Receiver, route: Route, host: String, port: Int, revision: Long) = callbackFlow<TrackpadState> {
        val isCurrent = { _targets.value.revision == revision }
        fun fail(message: Int, canFallback: Boolean = false) {
            trySend(TrackpadState.Failed(message, canFallback))
            close()
        }

        val bluetooth = route.transport == Transport.BLUETOOTH
        val offline = if (bluetooth) R.string.sync_bluetooth_offline else R.string.sync_offline
        val client = clientBuilder(pc, host, route.wifi).pingInterval(3, TimeUnit.SECONDS).apply {
            // The local socket can connect before RFCOMM is ready. Allow time for service discovery and TLS.
            if (bluetooth) readTimeout(20, TimeUnit.SECONDS)
        }.build()
        val request = Request.Builder().url("wss://$host:$port/v1/trackpad")
            .header("Authorization", "Bearer ${pc.secret}")
            .build()
        val opened = AtomicBoolean()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.set(true)
                val pinchError = when (response.header("Yariu-Native-Pinch")) {
                    "supported" -> null
                    "unavailable" -> R.string.trackpad_pinch_unavailable
                    else -> R.string.sync_update_required
                }
                val nativePan = response.header("Yariu-Native-Pan") == "supported"
                trySend(TrackpadState.Connected(webSocket, pinchError, nativePan, isCurrent))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                fail(when (code) {
                    1007 -> R.string.sync_update_required
                    1008 -> R.string.sync_unpaired
                    1011 -> R.string.trackpad_input_failed
                    else -> offline
                })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val identityChanged = t is IOException &&
                    networkError(t, headersStarted = false) == Dictation.ErrorKind.WINDOWS_IDENTITY_CHANGED
                val message = when (response?.code) {
                    403 -> R.string.sync_unpaired
                    404 -> R.string.sync_update_required
                    409 -> R.string.trackpad_in_use
                    else -> if (identityChanged) R.string.sync_identity_changed else offline
                }
                fail(message, canFallback = !opened.get() && response == null && t is IOException && !identityChanged)
            }
        })
        val heartbeat = launch {
            val connected = TrackpadState.Connected(socket, isCurrent = isCurrent)
            while (true) {
                delay(2_000)
                connected.send(TrackpadEvent.HEARTBEAT)
            }
        }
        awaitClose {
            heartbeat.cancel()
            if (opened.get() && isCurrent()) socket.close(1000, null) else socket.cancel()
            client.connectionPool.evictAll()
        }
    }

    private fun routes(pc: Receiver): List<Route> = when (pc.mode) {
        Mode.NETWORK -> listOf(Route(Transport.NETWORK))
        Mode.BLUETOOTH -> listOf(Route(Transport.BLUETOOTH))
        Mode.AUTO -> {
            val wifi = wifiNetworks.value
            val activeNetwork = connectivity.activeNetwork
            val network = wifi.firstOrNull { it == activeNetwork } ?: wifi.lastOrNull()
            val lan = Route(Transport.NETWORK, network)
            val bluetooth = Route(Transport.BLUETOOTH)
            if (network != null) listOf(lan, bluetooth) else listOf(bluetooth, lan)
        }
    }

    private data class InputReply(val route: Route, val reply: Reply, val firstTransport: Transport? = null) {
        fun deliveryError(kind: Dictation.ErrorKind) = DeliveryError(kind, route.transport, firstTransport)
        fun error() = reply.inputError()?.let(::deliveryError)
    }

    private suspend fun requestInput(pc: Receiver, endpoint: String, bytes: ByteArray): InputReply =
        requestWithFallback(pc, endpoint, bytes.toRequestBody(plainText))

    private suspend fun requestWithFallback(
        pc: Receiver, endpoint: String, body: RequestBody, file: Boolean = false,
    ): InputReply {
        val routes = routes(pc)
        val first = routes.first()
        val reply = request(pc, first, endpoint, body, file = file)
        val fallback = routes.getOrNull(1)
        // Input isn't idempotent. A lost response or a Windows rejection is not a connection failure.
        if (fallback != null && reply.canFallback()) {
            return InputReply(fallback, request(pc, fallback, endpoint, body, file = file), first.transport)
        }
        return InputReply(first, reply)
    }

    private fun Reply.inputError(): Dictation.ErrorKind? =
        error ?: when (code) {
            204 -> null
            403 -> Dictation.ErrorKind.WINDOWS_UNPAIRED
            404 -> Dictation.ErrorKind.WINDOWS_UPDATE_REQUIRED
            409 -> Dictation.ErrorKind.WINDOWS_NO_TARGET
            410 -> Dictation.ErrorKind.WINDOWS_UNDO_UNAVAILABLE
            412 -> Dictation.ErrorKind.WINDOWS_UPDATE_REQUIRED
            413 -> Dictation.ErrorKind.WINDOWS_TOO_LONG
            422 -> Dictation.ErrorKind.WINDOWS_UNSUPPORTED_TEXT
            423 -> Dictation.ErrorKind.WINDOWS_INPUT_FAILED
            503 -> Dictation.ErrorKind.WINDOWS_CLIPBOARD_BUSY
            else -> Dictation.ErrorKind.WINDOWS_FAILED
        }

    private fun parse(raw: String): Receiver? {
        if (raw.length > 1024) return null
        val uri = Uri.parse(raw)
        if (uri.scheme != "yariu" || uri.encodedAuthority != "pair" || uri.encodedPath != "/v1") return null
        val network = uri.getQueryParameter("ip")?.let { address ->
            val parts = address.split('.')
            if (parts.size != 4 || parts.any { it.toIntOrNull()?.takeIf { n -> n in 0..255 }?.toString() != it }) return null
            if (parts[0].toInt() !in 1..223 || parts[0] == "127") return null
            val port = uri.getQueryParameter("port")?.let {
                it.toIntOrNull()?.takeIf { number -> number in 1..65535 && number.toString() == it } ?: return null
            } ?: PORT
            NetworkEndpoint(address, port)
        }
        val bluetooth = uri.getQueryParameter("bt")?.let {
            it.takeIf(bluetoothAddressFormat::matches) ?: return null
        }
        if (network == null && bluetooth == null) return null
        val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() && it.length <= 64 } ?: return null
        val pin = uri.getQueryParameter("pin")?.takeIf(fingerprintFormat::matches) ?: return null
        val code = uri.getQueryParameter("code")?.takeIf(secretFormat::matches) ?: return null
        return Receiver(network, bluetooth, name, pin, code)
    }

    private class Reply(
        val code: Int = 0,
        val token: String? = null,
        val error: Dictation.ErrorKind? = null,
        val undoCount: Int? = null,
        val undoSeconds: Int? = null,
    ) {
        fun canFallback() = when (error) {
            Dictation.ErrorKind.WINDOWS_OFFLINE, Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFFLINE,
            Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFF, Dictation.ErrorKind.WINDOWS_BLUETOOTH_PERMISSION -> true
            else -> false
        }
    }

    private fun clientBuilder(pc: Receiver, host: String, wifi: Network?): OkHttpClient.Builder {
        val trust = PinnedCertificate(pc.fingerprint)
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return OkHttpClient.Builder()
            // A local Wi-Fi network without Internet need not be Android's default route.
            .apply { if (wifi != null) socketFactory(wifi.socketFactory) }
            .sslSocketFactory(tls.socketFactory, trust)
            // The exact leaf is authenticated by the QR pin, independently of its name.
            .hostnameVerifier { address, session ->
                address == host && trust.matches(session.peerCertificates.firstOrNull())
            }
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(3, TimeUnit.SECONDS)
    }

    private suspend fun request(
        pc: Receiver, route: Route, endpoint: String, bytes: ByteArray, previousKey: String? = null,
    ): Reply = request(pc, route, endpoint, bytes.toRequestBody(plainText), previousKey)

    private suspend fun request(
        pc: Receiver, route: Route, endpoint: String, body: RequestBody, previousKey: String? = null, file: Boolean = false,
    ): Reply {
        val headersStarted = AtomicBoolean()
        if (route.transport == Transport.NETWORK) {
            val network = checkNotNull(pc.network)
            return post(pc, route, network.address, network.port, endpoint, body, 7, previousKey, headersStarted, file)
        }
        return try {
            BluetoothTunnel.withConnection(context, checkNotNull(pc.bluetooth)) { port ->
                val reply = post(pc, route, BluetoothTunnel.HOST, port, endpoint, body, 20, previousKey, headersStarted, file)
                if (reply.error == Dictation.ErrorKind.WINDOWS_OFFLINE) {
                    Reply(error = Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFFLINE)
                } else reply
            }
        } catch (error: BluetoothTunnel.Unavailable) {
            Reply(error = error.error)
        } catch (_: IOException) {
            Reply(error = if (headersStarted.get()) Dictation.ErrorKind.WINDOWS_NO_CONFIRMATION
                else Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFFLINE)
        }
    }

    private suspend fun post(
        pc: Receiver, route: Route, host: String, port: Int, endpoint: String, body: RequestBody, timeoutSeconds: Long,
        previousKey: String?, headersStarted: AtomicBoolean, file: Boolean,
    ): Reply =
        suspendCancellableCoroutine { continuation ->
            val client = clientBuilder(pc, host, route.wifi)
                .callTimeout(if (file) 0 else timeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(if (file) 25 else timeoutSeconds, TimeUnit.SECONDS)
                .apply { if (file) writeTimeout(25, TimeUnit.SECONDS) }
                .eventListener(object : EventListener() {
                    override fun requestHeadersStart(call: Call) { headersStarted.set(true) }
                })
                .build()
            val call = client.newCall(
                Request.Builder().url("https://$host:$port/v1/$endpoint")
                    .header("Authorization", "Bearer ${pc.secret}")
                    .apply {
                        if (file) header("Expect", "100-continue")
                        if (endpoint == "pair") {
                            header("Yariu-Sender-Name", Uri.encode(Build.MODEL.take(64)))
                            previousKey?.let { header("Yariu-Existing-Key", it) }
                        }
                    }
                    .post(body)
                    .build(),
            )
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    client.connectionPool.evictAll()
                    val kind = if (e is TransferSourceException) Dictation.ErrorKind.WINDOWS_FILE_READ_FAILED
                        else networkError(e, headersStarted.get())
                    continuation.resume(Reply(error = kind))
                }

                override fun onResponse(call: Call, response: Response) {
                    val reply = try {
                        response.use {
                            val body = it.body?.source()
                            val token = if (endpoint == "pair" && it.code == 200 && body != null && !body.request(44)) {
                                body.readUtf8()
                            } else null
                            // Windows may add one space on each side of the transcript.
                            val undoCount = it.header("Yariu-Undo-Count")?.toIntOrNull()?.takeIf { n -> n in 1..(MAX_BYTES + 2) }
                            val undoSeconds = it.header("Yariu-Undo-Seconds")?.toIntOrNull()?.takeIf { n -> n in WINDOWS_UNDO_SECONDS }
                            Reply(it.code, token, undoCount = undoCount, undoSeconds = undoSeconds)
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
            val leaf = chain.firstOrNull() ?: throw CertificateException("Missing Yariu certificate")
            if (!matches(leaf)) throw CertificateException("Yariu certificate changed")
            leaf.checkValidity()
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            throw CertificateException("Client certificates are not supported")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
