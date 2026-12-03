package dev.re7gog.b_sideloader.ui.feature.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.re7gog.b_sideloader.R
import dev.re7gog.b_sideloader.domain.model.AppSettings
import dev.re7gog.b_sideloader.domain.model.BackgroundMode
import dev.re7gog.b_sideloader.domain.model.InstallerMode
import dev.re7gog.b_sideloader.domain.model.TelegramAccount
import dev.re7gog.b_sideloader.domain.model.ThemeMode
import dev.re7gog.b_sideloader.ui.common.component.ExpandableOptionRow
import dev.re7gog.b_sideloader.ui.common.component.NavigationRow
import dev.re7gog.b_sideloader.ui.common.component.PasteIconButton
import dev.re7gog.b_sideloader.ui.common.component.SectionLabel
import dev.re7gog.b_sideloader.ui.common.component.SettingsGroup
import dev.re7gog.b_sideloader.ui.common.component.SnackbarMessages
import dev.re7gog.b_sideloader.ui.common.component.SwitchRow
import dev.re7gog.b_sideloader.ui.feature.aisettings.labelRes
import kotlinx.collections.immutable.toImmutableList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onTelegramLoginClick: () -> Unit,
    onBackgroundSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    onAiSettingsClick: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    SnackbarMessages(messages = viewModel.messages, hostState = snackbarHostState)

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.settings)) }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 24.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
        ) {
            SectionLabel(stringResource(R.string.settings_general), Modifier.padding(top = 16.dp))
            SettingsGroup {
                InstallerModeRow(
                    selected = uiState.settings.installerMode,
                    onSelect = viewModel::selectInstallerMode,
                )
                SwitchRow(
                    title = stringResource(R.string.settings_autoupdates),
                    subtitle = stringResource(R.string.settings_autoupdates_subtitle),
                    checked = uiState.settings.autoUpdate,
                    onCheckedChange = viewModel::setAutoUpdate,
                )
                if (uiState.settings.autoUpdate) {
                    SwitchRow(
                        title = stringResource(R.string.settings_metered),
                        subtitle = stringResource(R.string.settings_metered_subtitle),
                        checked = uiState.settings.allowMeteredNetwork,
                        onCheckedChange = viewModel::setAllowMeteredNetwork,
                    )
                    SwitchRow(
                        title = stringResource(R.string.settings_persistent_service),
                        subtitle = stringResource(R.string.settings_persistent_service_subtitle),
                        checked = uiState.settings.backgroundMode == BackgroundMode.Persistent,
                        onCheckedChange = { persistent ->
                            viewModel.setBackgroundMode(
                                if (persistent) BackgroundMode.Persistent else BackgroundMode.Periodic
                            )
                        },
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.settings_parallel_updates),
                    subtitle = pluralStringResource(
                        R.plurals.settings_parallel_updates_subtitle,
                        AppSettings.MAX_PARALLEL_DOWNLOADS_PER_SOURCE,
                        AppSettings.MAX_PARALLEL_DOWNLOADS_PER_SOURCE,
                    ),
                    checked = uiState.settings.parallelUpdates,
                    onCheckedChange = viewModel::setParallelUpdates,
                )
                DownloadsNote()
                NavigationRow(
                    title = stringResource(R.string.settings_background_reliability),
                    subtitle = stringResource(R.string.settings_background_reliability_subtitle),
                    onClick = onBackgroundSettingsClick,
                )
            }

            SectionLabel(stringResource(R.string.settings_appearance), Modifier.padding(top = 16.dp))
            SettingsGroup {
                ThemeModeRow(
                    selected = uiState.settings.themeMode,
                    onSelect = viewModel::setThemeMode,
                )
                LanguageRow()
                SwitchRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    subtitle = stringResource(R.string.settings_dynamic_color_subtitle),
                    checked = uiState.settings.useDynamicColor,
                    onCheckedChange = viewModel::setDynamicColor,
                )
            }

            SectionLabel(stringResource(R.string.settings_ai), Modifier.padding(top = 16.dp))
            SettingsGroup {
                NavigationRow(
                    title = stringResource(R.string.ai_settings_title),
                    subtitle = stringResource(uiState.settings.ai.mode.labelRes),
                    onClick = onAiSettingsClick,
                )
            }

            SectionLabel(stringResource(R.string.settings_login_accounts), Modifier.padding(top = 16.dp))
            SettingsGroup {
                TelegramAccountRow(
                    account = uiState.telegramAccount,
                    onLoginClick = onTelegramLoginClick,
                    onLogoutClick = viewModel::signOutOfTelegram,
                )
                GithubTokenRow(
                    token = uiState.githubToken,
                    onTokenChange = viewModel::updateGithubToken,
                )
            }
        }
    }
}

/**
 * Says what the parallel switch cannot turn off: downloads from different sources always overlap,
 * and installs never do. Without it, "off" reads as "one download at a time".
 */
@Composable
private fun DownloadsNote() {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.info_24px),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.settings_downloads_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InstallerModeRow(
    selected: InstallerMode,
    onSelect: (InstallerMode) -> Unit,
) {
    val sessionLabel = stringResource(R.string.installer_session)
    val shizukuLabel = stringResource(R.string.installer_shizuku)
    val dhizukuLabel = stringResource(R.string.installer_dhizuku)
    ExpandableOptionRow(
        title = stringResource(R.string.settings_installation_method),
        selected = selected,
        options = INSTALLER_MODES,
        optionLabel = { mode ->
            when (mode) {
                InstallerMode.Session -> sessionLabel
                InstallerMode.Shizuku -> shizukuLabel
                InstallerMode.Dhizuku -> dhizukuLabel
            }
        },
        onSelect = onSelect,
    )
}

/** Light / dark / follow-the-system, expanding inline inside its settings group. */
@Composable
private fun ThemeModeRow(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    val systemLabel = stringResource(R.string.theme_system)
    val lightLabel = stringResource(R.string.theme_light)
    val darkLabel = stringResource(R.string.theme_dark)
    ExpandableOptionRow(
        title = stringResource(R.string.settings_theme),
        selected = selected,
        options = THEME_MODES,
        optionLabel = { mode ->
            when (mode) {
                ThemeMode.System -> systemLabel
                ThemeMode.Light -> lightLabel
                ThemeMode.Dark -> darkLabel
            }
        },
        onSelect = onSelect,
    )
}

@Composable
private fun TelegramAccountRow(
    account: TelegramAccount?,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
) {
    if (account == null) {
        NavigationRow(
            title = stringResource(R.string.telegram),
            subtitle = stringResource(R.string.telegram_login_subtitle),
            onClick = onLoginClick,
        )
        return
    }
    ListItem(
        leadingContent = {
            if (account.avatarPath != null) {
                AsyncImage(
                    model = "file://${account.avatarPath}",
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.telegram),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        },
        overlineContent = { Text(stringResource(R.string.telegram)) },
        supportingContent = {
            Text(account.username?.let { "@$it" } ?: stringResource(R.string.telegram_account))
        },
        trailingContent = {
            TextButton(onClick = onLogoutClick) { Text(stringResource(R.string.log_out)) }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(account.displayName) }
}

@Composable
private fun GithubTokenRow(
    token: String,
    onTokenChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = token,
        onValueChange = onTokenChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        label = { Text(stringResource(R.string.settings_github_token_label)) },
        placeholder = { Text(stringResource(R.string.settings_github_token_placeholder)) },
        trailingIcon = { PasteIconButton(onPaste = onTokenChange) },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
    )
}

/** Languages the app can be forced to, independent of the system language. */
private enum class AppLanguage(val tag: String?, val endonym: String?) {
    // Endonyms are shown in their own language on purpose, so they are not translated.
    System(tag = null, endonym = null),
    English(tag = "en", endonym = "English"),
    Russian(tag = "ru", endonym = "Русский"),
}

/**
 * Per-app language picker backed by AppCompat's per-app locales. Selecting an entry applies it
 * immediately (AppCompat recreates the activity), persists it, and on Android 13+ also surfaces
 * under the system's own per-app language settings.
 */
@Composable
private fun LanguageRow() {
    // Recomputed on recomposition; applying a language recreates the activity, so this always
    // reflects the active locale.
    val currentTag = AppCompatDelegate.getApplicationLocales().get(0)?.language
    val selected = AppLanguage.entries.firstOrNull { it.tag == currentTag } ?: AppLanguage.System
    val systemDefaultLabel = stringResource(R.string.language_system_default)

    ExpandableOptionRow(
        title = stringResource(R.string.settings_language),
        selected = selected,
        options = APP_LANGUAGES,
        optionLabel = { language -> language.endonym ?: systemDefaultLabel },
        onSelect = { language ->
            AppCompatDelegate.setApplicationLocales(
                language.tag?.let { LocaleListCompat.forLanguageTags(it) }
                    ?: LocaleListCompat.getEmptyLocaleList()
            )
        },
    )
}

private val INSTALLER_MODES = InstallerMode.entries.toImmutableList()
private val THEME_MODES = ThemeMode.entries.toImmutableList()
private val APP_LANGUAGES = AppLanguage.entries.toImmutableList()
