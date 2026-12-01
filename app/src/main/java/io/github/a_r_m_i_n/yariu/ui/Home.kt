package io.github.a_r_m_i_n.yariu.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.SpaceBar
import androidx.compose.material.icons.outlined.Settings as SettingsIcon
import androidx.compose.material.icons.outlined.StayCurrentPortrait
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.core.graphics.drawable.toBitmap
import io.github.a_r_m_i_n.yariu.Dictation
import io.github.a_r_m_i_n.yariu.R
import io.github.a_r_m_i_n.yariu.Report
import io.github.a_r_m_i_n.yariu.Settings
import io.github.a_r_m_i_n.yariu.ThemeMode
import io.github.a_r_m_i_n.yariu.TranscriptEntry
import io.github.a_r_m_i_n.yariu.WINDOWS_UNDO_SECONDS
import io.github.a_r_m_i_n.yariu.WindowsSync
import io.github.a_r_m_i_n.yariu.recording

class HomeActions(
    val update: ((Settings) -> Settings) -> Unit,
    val openUrl: (String) -> Unit,
    val reportProblem: () -> Unit,
    val copy: (String) -> Unit = {},
    val closeReport: () -> Unit = {},
    val toggleDictation: () -> Unit = {},
    val holdDictation: () -> ((Dictation.ReleaseAction) -> Unit)? = { null },
    val discardDictation: () -> Unit = {},
    val copyTranscript: (String) -> Unit = {},
    val toggleSync: (Boolean) -> Unit = {},
    val pressWindowsKey: (WindowsSync.KeyStroke) -> Unit = {},
    val resendTranscript: (String) -> Unit = {},
    val finishDictationWithEnter: () -> Unit = {},
    val saveEditedTranscript: (String) -> Boolean = { false },
    val selectTranscript: (String) -> Boolean = { false },
    val sendClipboard: (String) -> Unit = {},
    val pickWindowsFiles: () -> Unit = {},
) {
    companion object {
        val None = HomeActions({}, {}, {})
    }
}

internal const val SOURCE = "https://github.com/a-r-m-i-n/yariu"

/** Home and the pages under it, each opened from the one before it in the stack. */
enum class Page { HOME, SETTINGS, LANGUAGES, RECOGNITION, ABOUT, LICENCES, LICENCE, REPORT, SYNC, TRACKPAD, HISTORY }

private val PagesSaver = listSaver<List<Page>, String>(
    save = { it.map(Page::name) },
    restore = { names ->
        val pages = names.mapNotNull { name ->
            when (name) {
                "BUBBLE_SETTINGS" -> Page.SETTINGS
                "ADVANCED" -> Page.RECOGNITION
                else -> Page.entries.find { it.name == name }
            }
        }.ifEmpty { listOf(Page.HOME) }
        // Older builds opened the settings pages directly from Home.
        if (pages.size > 1 && pages[1] !in listOf(Page.SETTINGS, Page.SYNC, Page.TRACKPAD, Page.HISTORY)) {
            listOf(Page.HOME, Page.SETTINGS) + pages.drop(1)
        } else {
            pages
        }
    },
)

/**
 * Home shows transcript sync and in-app dictation. [keyboard] is the keyboard's
 * languages, which dictation follows by default. A [report] opens over About until
 * [HomeActions.closeReport]. [pages] opens pages over Home for screenshots.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Home(
    settings: Settings,
    actions: HomeActions,
    version: String,
    keyboard: List<String> = emptyList(),
    pages: List<Page> = emptyList(),
    report: Report.Draft? = null,
    test: TestAudio.State = TestAudio.State.Idle,
    dictation: Dictation.State = Dictation.State.Idle,
    transcript: String? = null,
    pairedPc: String? = null,
    syncError: WindowsSync.DeliveryError? = null,
    manualWindowsInputSending: Boolean = false,
    transcriptHistory: List<TranscriptEntry> = emptyList(),
) {
    var stack by rememberSaveable(stateSaver = PagesSaver) { mutableStateOf(listOf(Page.HOME) + pages) }
    var licence by rememberSaveable { mutableIntStateOf(0) }
    // The report stays on its page while the page slides away.
    var draft by remember { mutableStateOf(report) }
    LaunchedEffect(report) {
        if (report == null) return@LaunchedEffect
        draft = report
        if (Page.REPORT !in stack) stack = stack + Page.REPORT
    }
    val open = { p: Page -> if (p !in stack) stack = stack + p }
    val back = {
        val closed = stack.last()
        stack = stack.dropLast(1)
        if (closed == Page.REPORT) actions.closeReport()
    }
    // A page's own back arrow, ignored while it slides away under another tap.
    val close = { p: Page -> { if (stack.last() == p) back() } }
    val transcriptActionsEnabled = !dictation.recording && !manualWindowsInputSending
    val set = actions.update
    val context = LocalContext.current
    var screenToast by remember { mutableStateOf<Toast?>(null) }
    val setKeepScreenOn = { on: Boolean ->
        set { it.copy(keepScreenOn = on) }
        val message = if (on) R.string.keep_screen_on_enabled else R.string.keep_screen_on_disabled
        screenToast?.cancel()
        screenToast = Toast.makeText(context, message, Toast.LENGTH_SHORT).also { it.show() }
    }
    @Composable fun HomeMain() {
        val colors = MaterialTheme.colorScheme
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge) },
                    actions = {
                        FilledTonalIconToggleButton(
                            checked = settings.keepScreenOn,
                            onCheckedChange = setKeepScreenOn,
                            colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = colors.onSurfaceVariant,
                                checkedContainerColor = colors.primary,
                                checkedContentColor = colors.onPrimary,
                            ),
                        ) {
                            Icon(
                                Icons.Outlined.StayCurrentPortrait,
                                contentDescription = stringResource(R.string.keep_screen_on),
                            )
                        }
                        IconButton(onClick = { open(Page.SETTINGS) }) {
                            Icon(
                                Icons.Outlined.SettingsIcon,
                                contentDescription = stringResource(R.string.settings),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
                )
            },
        ) { padding ->
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(padding),
            ) {
                val viewportHeight = constraints.maxHeight
                val panelGap = 24.dp
                val minCardHeight = (if (settings.syncTranscript) 152.dp else 128.dp) *
                    LocalDensity.current.fontScale.coerceAtLeast(1f)
                val minPanelHeight = minCardHeight + panelGap * 2
                Layout(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    content = {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            MainSwitch(
                                label = R.string.sync_transcript,
                                settingsLabel = R.string.sync_settings,
                                on = settings.syncTranscript,
                                enabled = true,
                                onOpenSettings = { open(Page.SYNC) },
                                onChange = { on ->
                                    actions.toggleSync(on)
                                    if (on && pairedPc == null) open(Page.SYNC)
                                },
                            )
                        }
                        Box(Modifier.padding(horizontal = 16.dp, vertical = panelGap)) {
                            TranscriptPanel(
                                transcript = transcript,
                                onCopy = actions.copyTranscript,
                                onResend = actions.resendTranscript,
                                onSendClipboard = actions.sendClipboard,
                                onSaveEdit = actions.saveEditedTranscript,
                                onOpenHistory = { open(Page.HISTORY) },
                                editEnabled = transcriptActionsEnabled,
                                syncEnabled = settings.syncTranscript,
                                resendEnabled = pairedPc != null && transcriptActionsEnabled,
                                modifier = Modifier.fillMaxSize(),
                                syncError = syncError,
                            )
                        }
                        Box {
                            PushToTalk(
                                dictation = dictation,
                                onToggle = actions.toggleDictation,
                                onHold = actions.holdDictation,
                                onDiscard = actions.discardDictation,
                                onFinishWithEnter = actions.finishDictationWithEnter,
                                modifier = Modifier.padding(bottom = 8.dp),
                                syncError = syncError,
                                syncEnabled = settings.syncTranscript,
                                manualWindowsInputSending = manualWindowsInputSending,
                                onWindowsKey = actions.pressWindowsKey,
                                onOpenTrackpad = { open(Page.TRACKPAD) },
                                 onOpenFiles = actions.pickWindowsFiles,
                                windowsKeyFavorites = settings.windowsKeyFavorites,
                                showWindowsKeyFavorites = settings.showWindowsKeyFavorites,
                                onChangeWindowsKeyFavorites = { change ->
                                    set { it.copy(windowsKeyFavorites = change(it.windowsKeyFavorites)) }
                                },
                            )
                        }
                    },
                ) { (switch, panel, controls), constraints ->
                    val wrapHeight = constraints.copy(minHeight = 0)
                    val switchPlaceable = switch.measure(wrapHeight)
                    val controlsPlaceable = controls.measure(wrapHeight)
                    // The panel gets all remaining space. If it would be too short, the page scrolls.
                    val panelHeight = (viewportHeight - switchPlaceable.height - controlsPlaceable.height)
                        .coerceAtLeast(minPanelHeight.roundToPx())
                    val panelPlaceable = panel.measure(wrapHeight.copy(minHeight = panelHeight, maxHeight = panelHeight))
                    layout(constraints.maxWidth, switchPlaceable.height + panelHeight + controlsPlaceable.height) {
                        switchPlaceable.placeRelative(0, 0)
                        panelPlaceable.placeRelative(0, switchPlaceable.height)
                        controlsPlaceable.placeRelative(0, switchPlaceable.height + panelHeight)
                    }
                }
            }
        }
    }
    PageStack(stack, onBack = back, Modifier.fillMaxSize()) { p ->
        when (p) {
            Page.HOME -> HomeMain()
            Page.HISTORY -> TranscriptHistory(
                entries = transcriptHistory,
                enabled = transcriptActionsEnabled,
                onSelect = { id -> if (stack.last() == p && actions.selectTranscript(id)) back() },
                onBack = close(p),
            )
            Page.SETTINGS -> AppSettings(settings, actions, version, open, setKeepScreenOn, onBack = close(p))
            Page.SYNC -> SyncSettings(onBack = close(p))
            Page.TRACKPAD -> WindowsTrackpad(
                active = stack.last() == p && settings.syncTranscript,
                onBack = close(p),
            )
            Page.RECOGNITION -> RecognitionSettings(
                settings, keyboard, actions, onLanguages = { open(Page.LANGUAGES) }, onBack = close(p),
            )
            Page.LANGUAGES -> LanguagesScreen(
                current = settings.languages,
                onDone = { tags -> set { it.copy(languages = tags, languagesFromKeyboard = false) }; close(p)() },
                onDismiss = close(p),
            )
            Page.ABOUT -> About(version, actions, onLicences = { open(Page.LICENCES) }, onBack = close(p))
            Page.LICENCES -> Licences(onOpen = { licence = it; open(Page.LICENCE) }, onBack = close(p))
            Page.LICENCE -> LicenceText(licence, onBack = close(p))
            Page.REPORT -> draft?.let { d ->
                ReportScreen(d, test, actions.copy, onOpen = { body -> actions.openUrl(Report.issueUrl(SOURCE, body)) }, onBack = close(p))
            }
        }
    }
}

/** The label opens the settings independently of the switch. */
@Composable
private fun MainSwitch(
    @StringRes label: Int,
    @StringRes settingsLabel: Int,
    on: Boolean,
    enabled: Boolean,
    onOpenSettings: () -> Unit,
    onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = stringResource(label)
    val settingsTitle = stringResource(settingsLabel)
    val active = enabled && on
    Surface(
        color = if (active) colors.primaryContainer else colors.surfaceContainerHighest,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Row(
            Modifier.padding(end = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 80.dp)
                    .clickable(role = Role.Button, onClickLabel = settingsTitle, onClick = onOpenSettings)
                    .padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
            }
            Switch(
                checked = on,
                onCheckedChange = onChange,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = title },
            )
        }
    }
}

@Composable
private fun AppSettings(
    settings: Settings,
    actions: HomeActions,
    version: String,
    open: (Page) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var showHistoryLimit by rememberSaveable { mutableStateOf(false) }
    var showThemeMode by rememberSaveable { mutableStateOf(false) }
    SubScreen(stringResource(R.string.settings), onBack) {
        item("recognition") {
            GroupRow(
                row = linkRow(
                    Icons.Outlined.Mic,
                    stringResource(R.string.recognition_settings),
                    stringResource(settings.recognitionMode.label()),
                ) { open(Page.RECOGNITION) },
                index = 0,
                count = 1,
                modifier = listItemMotion(),
            )
        }
        item("transcript history") {
            GroupRow(
                row = linkRow(
                    Icons.Outlined.History,
                    stringResource(R.string.transcript_history_limit),
                    pluralStringResource(
                        R.plurals.transcript_history_entries, settings.transcriptHistoryLimit, settings.transcriptHistoryLimit,
                    ),
                ) { showHistoryLimit = true },
                index = 0,
                count = 1,
                modifier = listItemMotion().padding(top = 8.dp),
            )
        }
        item("display header") { SectionHeader(stringResource(R.string.section_display), listItemMotion()) }
        item("theme") {
            GroupRow(
                row = linkRow(
                    Icons.Outlined.Contrast,
                    stringResource(R.string.theme),
                    stringResource(settings.themeMode.label()),
                ) { showThemeMode = true },
                index = 0,
                count = 2,
                modifier = listItemMotion(),
            )
        }
        item("keep screen on") {
            GroupRow(
                row = switchRow(
                    icon = Icons.Outlined.StayCurrentPortrait,
                    title = stringResource(R.string.keep_screen_on),
                    hint = stringResource(R.string.keep_screen_on_hint),
                    checked = settings.keepScreenOn,
                    onChange = onKeepScreenOnChange,
                ),
                index = 1,
                count = 2,
                modifier = listItemMotion(),
            )
        }
        item("windows header") { SectionHeader(stringResource(R.string.section_sync_transcript), listItemMotion()) }
        item("windows auto spacing") {
            GroupRow(
                row = switchRow(
                    icon = Icons.Outlined.SpaceBar,
                    title = stringResource(R.string.sync_auto_spacing),
                    hint = stringResource(R.string.sync_auto_spacing_hint),
                    checked = settings.windowsAutoSpacing,
                    onChange = { enabled -> actions.update { it.copy(windowsAutoSpacing = enabled) } },
                ),
                index = 0,
                count = 2,
                modifier = listItemMotion(),
            )
        }
        item("windows undo") {
            GroupRow(
                row = contentRow(null, stringResource(R.string.sync_undo_duration)) {
                    Stepped(
                        value = settings.windowsUndoSeconds,
                        range = WINDOWS_UNDO_SECONDS,
                        step = 1,
                        label = stringResource(R.string.sync_undo_seconds, settings.windowsUndoSeconds),
                        onChange = { seconds -> actions.update { it.copy(windowsUndoSeconds = seconds) } },
                    )
                },
                index = 1,
                count = 2,
                modifier = listItemMotion(),
            )
        }
        item("keyboard favorites header") { SectionHeader(stringResource(R.string.sync_key_favorites), listItemMotion()) }
        item("keyboard favorites settings") {
            Group(listOf(
                switchRow(
                    Icons.Filled.Keyboard,
                    stringResource(R.string.sync_key_favorites_show),
                    stringResource(R.string.sync_key_favorites_show_hint),
                    settings.showWindowsKeyFavorites,
                ) { show -> actions.update { it.copy(showWindowsKeyFavorites = show) } },
            ))
        }
        item("gap") { Spacer(Modifier.size(24.dp)) }
        item("pages") {
            Group(listOf(
                linkRow(Icons.Outlined.Info, stringResource(R.string.section_about), stringResource(R.string.version, version)) { open(Page.ABOUT) },
            ))
        }
    }
    if (showThemeMode) {
        AlertDialog(
            onDismissRequest = { showThemeMode = false },
            title = { Text(stringResource(R.string.theme)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Group(ThemeMode.entries.map { mode ->
                        radioRow(stringResource(mode.label()), null, settings.themeMode == mode) {
                            showThemeMode = false
                            actions.update { it.copy(themeMode = mode) }
                        }
                    })
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeMode = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    if (showHistoryLimit) {
        TranscriptHistoryLimitDialog(
            currentLimit = settings.transcriptHistoryLimit,
            onSave = { limit ->
                actions.update { it.copy(transcriptHistoryLimit = limit) }
                showHistoryLimit = false
            },
            onDismiss = { showHistoryLimit = false },
        )
    }
}

private fun ThemeMode.label() = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
private fun About(version: String, actions: HomeActions, onLicences: () -> Unit, onBack: () -> Unit) {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val theme = LocalContext.current.theme
    val iconSize = 48.dp
    val iconPixels = with(LocalDensity.current) { iconSize.roundToPx() }
    val appIcon = remember(resources, configuration, theme, iconPixels) {
        resources.getDrawable(R.mipmap.ic_launcher, theme)?.toBitmap(iconPixels, iconPixels)?.asImageBitmap()
    }
    val rows = listOf(
        linkRow(Icons.Outlined.BugReport, stringResource(R.string.report_problem), stringResource(R.string.report_problem_hint)) {
            actions.reportProblem()
        },
        linkRow(Icons.Outlined.PrivacyTip, stringResource(R.string.privacy), stringResource(R.string.privacy_hint)) {
            actions.openUrl("$SOURCE#what-leaves-your-phone")
        },
        linkRow(Icons.Outlined.Gavel, stringResource(R.string.licence), null, onLicences),
    )
    SubScreen(stringResource(R.string.section_about), onBack) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (appIcon != null) {
                        Image(appIcon, contentDescription = null, modifier = Modifier.size(iconSize))
                    }
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(R.string.about_name_expansion), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.about_version, version), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(stringResource(R.string.about_credits), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium)
                val source = stringResource(R.string.about_source)
                val linkColor = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
                    Color(0xFFFF8A80)
                } else {
                    Color(0xFF930000)
                }
                val linkStyle = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                Text(
                    buildAnnotatedString {
                        withLink(LinkAnnotation.Url(SOURCE, linkStyle) { actions.openUrl(SOURCE) }) { append(source) }
                    },
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        item { Group(rows) }
        item {
            Text(
                stringResource(R.string.about_disclaimer),
                Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
