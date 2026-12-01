package io.github.a_r_m_i_n.yariu

import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException

internal class TransferSourceException(cause: Throwable? = null) : IOException(cause)

internal data class TransferFile(val uri: Uri, val name: String, val size: Long?) {
    fun body(resolver: ContentResolver, progress: (Long) -> Unit): RequestBody = object : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = size ?: -1
        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) {
            val input = read { resolver.openInputStream(uri) } ?: throw TransferSourceException()
            try {
                val buffer = ByteArray(64 * 1024)
                var sent = 0L
                var lastUpdate = 0L
                while (true) {
                    val count = read { input.read(buffer) }
                    if (count < 0) break
                    sink.write(buffer, 0, count)
                    sent += count
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastUpdate >= 200L) {
                        progress(sent)
                        lastUpdate = now
                    }
                }
                progress(sent)
            } finally {
                runCatching { input.close() }
            }
        }
    }

    companion object {
        fun resolve(resolver: ContentResolver, uri: Uri, fallbackName: String): TransferFile {
            var name: String? = null
            var size: Long? = null
            runCatching {
                val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                resolver.query(uri, columns, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameColumn >= 0) name = cursor.getString(nameColumn)
                        if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn).takeIf { it >= 0 }
                    }
                }
            }
            return TransferFile(uri, name?.takeIf { it.isNotBlank() } ?: fallbackName, size)
        }

        private inline fun <T> read(block: () -> T): T = try {
            block()
        } catch (error: IOException) {
            throw TransferSourceException(error)
        } catch (error: SecurityException) {
            throw TransferSourceException(error)
        } catch (error: IllegalArgumentException) {
            throw TransferSourceException(error)
        }
    }
}
