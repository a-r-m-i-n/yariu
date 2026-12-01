package io.github.a_r_m_i_n.yariu.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.Settings

/**
 * Dictation follows the keyboard languages unless the user picks their own on [LanguagesScreen].
 */
@Composable
fun LanguageSettings(
    settings: Settings,
    keyboard: List<String>,
    actions: HomeActions,
    onLanguages: () -> Unit,
    onBack: () -> Unit,
) {
    val set = actions.update
    val names = { tags: List<String> -> tags.joinToString(", ") { languageName(it) } }
    SubScreen(stringResource(R.string.languages), onBack) {
        item {
            Group(listOf(
                radioRow(stringResource(R.string.languages_keyboard), names(keyboard), settings.languagesFromKeyboard) {
                    set { it.copy(languagesFromKeyboard = true) }
                },
                radioRow(stringResource(R.string.languages_custom), names(settings.languages), !settings.languagesFromKeyboard) {
                    set { it.copy(languagesFromKeyboard = false) }
                    onLanguages()
                },
            ))
        }
    }
}
