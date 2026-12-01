package io.github.a_r_m_i_n.yariu

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Where finished text goes. */
enum class Output {
    /** Shown on Yariu's home screen, without copying automatically. */
    IN_APP,
    /** Sent to the paired Windows app. */
    WINDOWS,
}

enum class RecognitionMode {
    AUTOMATIC, RAMBLER, OFFLINE,
}

internal const val DEFAULT_WINDOWS_UNDO_SECONDS = 8
internal val WINDOWS_UNDO_SECONDS = 1..30
internal const val DEFAULT_TRANSCRIPT_HISTORY_LIMIT = 20
internal val TRANSCRIPT_HISTORY_LIMIT = 1..100

data class TranscriptEntry(val id: String, val text: String, val createdAt: Long?)

data class Settings(
    /** BCP-47 tag sent to the server. */
    val language: String = "en-US",
    val onboarded: Boolean = false,
    /** BCP-47 tags the user chose; the first is [language], the others go as secondary locales. */
    val languages: List<String> = listOf(language),
    /** Dictate in the keyboard's languages, read at each start, rather than [languages]. */
    val languagesFromKeyboard: Boolean = true,
    val syncTranscript: Boolean = false,
    val keepScreenOn: Boolean = false,
    val windowsUndoSeconds: Int = DEFAULT_WINDOWS_UNDO_SECONDS,
    val windowsAutoSpacing: Boolean = true,
    val transcriptHistoryLimit: Int = DEFAULT_TRANSCRIPT_HISTORY_LIMIT,
    val windowsKeyFavorites: List<WindowsKeyFavorite> =
        listOf(WindowsKey.TAB, WindowsKey.ESCAPE, WindowsKey.BACKSPACE).map { WindowsKeyFavorite(WindowsSync.KeyStroke(it)) },
    val showWindowsKeyFavorites: Boolean = true,
    val windowsKeyboardInFront: Boolean = false,
    val recognitionMode: RecognitionMode = RecognitionMode.AUTOMATIC,
)

/** App settings in SharedPreferences, mirrored in a StateFlow every screen and service reads. */
object Prefs {
    private const val FILE = "settings"
    private const val TRANSCRIPT_HISTORY = "transcriptHistory"
    private const val LEGACY_TRANSCRIPT = "latestTranscript"
    private lateinit var sp: SharedPreferences
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    private val _transcriptHistory = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcriptHistory: StateFlow<List<TranscriptEntry>> = _transcriptHistory.asStateFlow()

    fun init(context: Context) {
        if (::sp.isInitialized) return
        val app = context.applicationContext
        sp = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        app.deleteSharedPreferences("overlay")
        app.deleteSharedPreferences("access")
        val obsoleteKeys = listOf(
            "output", "triggers", "shape", "bubbleSize", "bubbleSizeDp", "hideKeyboard",
            "bubbleOn", "bubbleShow", "idleOpacity", "whenIdle",
        ).filter(sp::contains)
        if (obsoleteKeys.isNotEmpty()) {
            sp.edit().also { editor -> obsoleteKeys.forEach { editor.remove(it) } }.apply()
        }
        _settings.value = read()
        val saved = sp.getString(TRANSCRIPT_HISTORY, null)
        val history = if (saved != null) {
            runCatching { JSONArray(saved) }.getOrNull()?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    val id = item.optString("id")
                    val text = item.optString("text")
                    if (id.isBlank() || text.isBlank()) return@mapNotNull null
                    TranscriptEntry(id, text, item.optLong("createdAt").takeIf { it > 0 })
                }
            }.orEmpty()
        } else {
            sp.getString(LEGACY_TRANSCRIPT, null)?.takeIf { it.isNotBlank() }?.let { text ->
                listOf(TranscriptEntry(UUID.randomUUID().toString(), text, createdAt = null))
            }.orEmpty()
        }
        val limited = history.take(_settings.value.transcriptHistoryLimit)
        if (sp.contains(LEGACY_TRANSCRIPT) || limited != history) {
            sp.edit().putHistory(limited).remove(LEGACY_TRANSCRIPT).apply()
        }
        _transcriptHistory.value = limited
    }

    fun update(change: (Settings) -> Settings) {
        // languages leads: the first is the primary language every reader of language gets.
        val next = change(_settings.value).let {
            it.copy(
                language = it.languages.firstOrNull() ?: it.language,
                transcriptHistoryLimit = it.transcriptHistoryLimit.coerceIn(TRANSCRIPT_HISTORY_LIMIT),
            )
        }
        val history = _transcriptHistory.value
        val limited = history.take(next.transcriptHistoryLimit)
        val editor = sp.edit()
            .putString("language", next.language)
            .putBoolean("onboarded", next.onboarded)
            .putString("languages", next.languages.joinToString(","))
            .putBoolean("languagesFromKeyboard", next.languagesFromKeyboard)
            .putString("recognitionMode", next.recognitionMode.name)
            .putBoolean("syncTranscript", next.syncTranscript)
            .putBoolean("keepScreenOn", next.keepScreenOn)
            .putInt("windowsUndoSeconds", next.windowsUndoSeconds)
            .putBoolean("windowsAutoSpacing", next.windowsAutoSpacing)
            .putInt("transcriptHistoryLimit", next.transcriptHistoryLimit)
            .putString("windowsKeyFavorites", next.windowsKeyFavorites.joinToString(",") { favorite ->
                val display = if (favorite.showSymbols) "symbols" else "names"
                "${favorite.stroke.token}:$display:${favorite.horizontalPaddingDp}"
            })
            .remove("showFavoriteKeySymbols")
            .remove("showWindowsKeyboardButton")
            .putBoolean("showWindowsKeyFavorites", next.showWindowsKeyFavorites)
            .putBoolean("windowsKeyboardInFront", next.windowsKeyboardInFront)
        if (limited != history) editor.putHistory(limited)
        editor.apply()
        _transcriptHistory.value = limited
        _settings.value = next
    }

    internal fun addTranscript(text: String) {
        val entry = TranscriptEntry(UUID.randomUUID().toString(), text, System.currentTimeMillis())
        val history = (listOf(entry) + _transcriptHistory.value).take(_settings.value.transcriptHistoryLimit)
        sp.edit().putHistory(history).apply()
        _transcriptHistory.value = history
    }

    private fun SharedPreferences.Editor.putHistory(history: List<TranscriptEntry>): SharedPreferences.Editor {
        val array = JSONArray()
        for (entry in history) {
            array.put(JSONObject().put("id", entry.id).put("text", entry.text).put("createdAt", entry.createdAt))
        }
        return putString(TRANSCRIPT_HISTORY, array.toString())
    }

    private fun read(): Settings {
        val d = Settings()
        val language = sp.getString("language", null) ?: d.language
        val recognitionMode = sp.getString("recognitionMode", null)
        // Older favorites only stored the stroke and shared one display preference.
        val legacySymbols = sp.getBoolean("showFavoriteKeySymbols", false)
        val favorites = sp.getString("windowsKeyFavorites", null)?.split(',')?.mapNotNull { entry ->
            val fields = entry.split(':', limit = 3)
            val stroke = WindowsSync.KeyStroke.fromToken(fields.first()) ?: return@mapNotNull null
            val showSymbols = when (fields.getOrNull(1)) {
                "symbols" -> true
                "names" -> false
                else -> legacySymbols
            }
            val horizontalPaddingDp = fields.getOrNull(2)?.toIntOrNull()
                ?.coerceIn(WindowsKeyFavorite.HORIZONTAL_PADDING_RANGE)
                ?: WindowsKeyFavorite.DEFAULT_HORIZONTAL_PADDING_DP
            WindowsKeyFavorite(stroke, showSymbols, horizontalPaddingDp)
        }?.distinctBy { it.stroke } ?: d.windowsKeyFavorites.map { it.copy(showSymbols = legacySymbols) }
        return Settings(
            language = language,
            onboarded = sp.getBoolean("onboarded", d.onboarded),
            languages = sp.getString("languages", null)?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
                ?: listOf(language),
            languagesFromKeyboard = sp.getBoolean("languagesFromKeyboard", d.languagesFromKeyboard),
            recognitionMode = RecognitionMode.entries.find { it.name == recognitionMode } ?: d.recognitionMode,
            syncTranscript = sp.getBoolean("syncTranscript", d.syncTranscript),
            keepScreenOn = sp.getBoolean("keepScreenOn", d.keepScreenOn),
            windowsUndoSeconds = sp.getInt("windowsUndoSeconds", d.windowsUndoSeconds).coerceIn(WINDOWS_UNDO_SECONDS),
            windowsAutoSpacing = sp.getBoolean("windowsAutoSpacing", d.windowsAutoSpacing),
            transcriptHistoryLimit = sp.getInt("transcriptHistoryLimit", d.transcriptHistoryLimit).coerceIn(TRANSCRIPT_HISTORY_LIMIT),
            windowsKeyFavorites = favorites,
            showWindowsKeyFavorites = sp.getBoolean("showWindowsKeyFavorites", d.showWindowsKeyFavorites),
            windowsKeyboardInFront = sp.getBoolean("windowsKeyboardInFront", d.windowsKeyboardInFront),
        )
    }
}
