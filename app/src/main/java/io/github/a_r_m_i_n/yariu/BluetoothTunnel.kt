package io.github.a_r_m_i_n.yariu

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID

/** Carries unmodified TLS bytes between OkHttp and the PC's RFCOMM service. */
internal object BluetoothTunnel {
    const val HOST = "127.0.0.1"
    private val service = UUID.fromString("8fa11287-6e9f-48cf-a6ae-4b49ba018f4a")
    private val trackpadService = UUID.fromString("b626ef14-fb94-41d9-91dc-087eda45068d")

    class Unavailable(val error: Dictation.ErrorKind) : IOException()

    suspend fun <T> withConnection(
        context: Context, address: String, trackpad: Boolean = false, request: suspend (Int) -> T,
    ): T =
        coroutineScope {
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                throw Unavailable(Dictation.ErrorKind.WINDOWS_BLUETOOTH_PERMISSION)
            }
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            val radio = try {
                if (adapter == null || !adapter.isEnabled) throw Unavailable(Dictation.ErrorKind.WINDOWS_BLUETOOTH_OFF)
                adapter.getRemoteDevice(address)
                    .createRfcommSocketToServiceRecord(if (trackpad) trackpadService else service)
            } catch (_: SecurityException) {
                throw Unavailable(Dictation.ErrorKind.WINDOWS_BLUETOOTH_PERMISSION)
            }
            radio.use {
                ServerSocket(0, 1, InetAddress.getByName(HOST)).use { listener ->
                    val bridge = launch(Dispatchers.IO) {
                        try {
                            listener.accept().use { client ->
                                listener.close()
                                // The TLS client waits for the handshake while RFCOMM connects.
                                radio.connect()
                                fun disconnect() {
                                    runCatching { radio.close() }
                                    runCatching { client.close() }
                                }
                                coroutineScope {
                                    launch {
                                        try {
                                            client.getInputStream().copyTo(radio.outputStream)
                                        } catch (_: IOException) {
                                            // The other direction may have already closed the tunnel.
                                        } finally {
                                            disconnect()
                                        }
                                    }
                                    try {
                                        radio.inputStream.copyTo(client.getOutputStream())
                                    } finally {
                                        disconnect()
                                    }
                                }
                            }
                        } catch (_: IOException) {
                            // OkHttp reports whether the request was sent before the link failed.
                        } catch (_: SecurityException) {
                            // The system may revoke the permission while the connection opens.
                        }
                    }
                    try {
                        request(listener.localPort)
                    } finally {
                        runCatching { radio.close() }
                        runCatching { listener.close() }
                        bridge.cancel()
                    }
                }
            }
        }
}
