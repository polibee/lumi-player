package dev.anilbeesetti.nextplayer.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.AppleGroupedRow
import dev.anilbeesetti.nextplayer.core.ui.components.AppleInsetGroupedSection
import dev.anilbeesetti.nextplayer.core.ui.components.AppleSectionHeader
import dev.anilbeesetti.nextplayer.core.ui.components.AppleSegmentedControl
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.components.rememberRestorableFocusState
import dev.anilbeesetti.nextplayer.core.ui.components.restorableFocusGroup
import dev.anilbeesetti.nextplayer.core.ui.components.restorableFocusItem
import dev.anilbeesetti.nextplayer.core.ui.components.tvFocusDown
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleColors
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme

data class SettingsOutput(val navigateUp: () -> Unit, val openSetting: (Setting) -> Unit)

private sealed interface SettingsAction {
    data object NavigateUp : SettingsAction
    data class OpenSetting(val setting: Setting) : SettingsAction
}

@Composable
fun SettingsScreen(output: SettingsOutput) {
    SettingsScreenContent { action ->
        when (action) {
            is SettingsAction.NavigateUp -> output.navigateUp()
            is SettingsAction.OpenSetting -> output.openSetting(action.setting)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreenContent(onAction: (SettingsAction) -> Unit) {
    val appleColors = AppleTheme.colors
    val focusState = rememberRestorableFocusState()

    val displayGroup = listOf(
        SettingRow.APPEARANCE,
        SettingRow.MEDIA_LIBRARY,
    )
    val playbackGroup = listOf(
        SettingRow.PLAYER,
        SettingRow.GESTURES,
        SettingRow.AUDIO,
        SettingRow.SUBTITLE,
    )
    val serviceGroup = listOf(
        SettingRow.METADATA,
        SettingRow.AI_SUBTITLE,
        SettingRow.GENERAL,
        SettingRow.ABOUT,
    )

    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(id = R.string.settings),
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = { onAction(SettingsAction.NavigateUp) },
                        modifier = Modifier.tvFocusDown(focusState.requester),
                    ) {
                        Icon(
                            imageVector = NextIcons.ArrowBack,
                            contentDescription = stringResource(id = R.string.navigate_up),
                        )
                    }
                },
            )
        },
        containerColor = appleColors.bg,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(state = rememberScrollState())
                .restorableFocusGroup(state = focusState)
                .padding(paddingValues = innerPadding)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppLanguageSelector()
            SettingsGroupCard(
                header = stringResource(id = R.string.settings_group_appearance_library),
                rows = displayGroup,
                appleColors = appleColors,
                focusState = focusState,
                onAction = onAction,
            )
            SettingsGroupCard(
                header = stringResource(id = R.string.settings_group_playback),
                rows = playbackGroup,
                appleColors = appleColors,
                focusState = focusState,
                onAction = onAction,
            )
            SettingsGroupCard(
                header = stringResource(id = R.string.settings_group_services_system),
                rows = serviceGroup,
                appleColors = appleColors,
                focusState = focusState,
                onAction = onAction,
            )
        }
    }
}

/**
 * Standard Android resource-pack language switcher powered by [AppCompatDelegate.setApplicationLocales].
 * Adding future languages only requires adding a `values-<lang>/strings.xml` resource pack,
 * registering the locale in `res/xml/locales_config.xml`, and appending an entry here.
 */
private enum class AppLanguageOption(val languageTag: String) {
    SYSTEM(""),
    ZH_CN("zh-CN"),
    EN("en"),
}

@Composable
private fun AppLanguageSelector() {
    val options = listOf(
        AppLanguageOption.SYSTEM,
        AppLanguageOption.ZH_CN,
        AppLanguageOption.EN,
    )
    var selectedIndex by remember {
        val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val initial = when {
            currentTags.isBlank() -> 0

            currentTags.startsWith(
                "zh",
                ignoreCase = true,
            ) -> 1

            currentTags.startsWith(
                "en",
                ignoreCase = true,
            ) -> 2

            else -> 0
        }
        mutableIntStateOf(initial)
    }

    AppleSectionHeader(text = stringResource(id = R.string.app_language_section))
    AppleSegmentedControl(
        options = listOf(
            stringResource(id = R.string.app_language_system),
            stringResource(id = R.string.app_language_zh),
            stringResource(id = R.string.app_language_en),
        ),
        selectedIndex = selectedIndex,
        onSelect = { index ->
            selectedIndex = index
            val tag = options[index].languageTag
            val locales = if (tag.isEmpty()) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(tag)
            }
            AppCompatDelegate.setApplicationLocales(locales)
        },
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun SettingsGroupCard(
    header: String,
    rows: List<SettingRow>,
    appleColors: AppleColors,
    focusState: dev.anilbeesetti.nextplayer.core.ui.components.RestorableFocusState,
    onAction: (SettingsAction) -> Unit,
) {
    AppleInsetGroupedSection(header = header) {
        rows.forEachIndexed { index, row ->
            val (tint, bg) = row.colors(appleColors)
            AppleGroupedRow(
                modifier = Modifier.restorableFocusItem(
                    state = focusState,
                    key = row.name,
                ),
                title = stringResource(id = row.titleResId),
                subtitle = stringResource(id = row.descriptionResId),
                icon = row.icon,
                iconTint = tint,
                iconBackground = bg,
                showChevron = true,
                showDivider = index < rows.lastIndex,
                onClick = { onAction(SettingsAction.OpenSetting(row.setting)) },
            )
        }
    }
}

enum class Setting {
    APPEARANCE,
    MEDIA_LIBRARY,
    PLAYER,
    GESTURES,
    AUDIO,
    SUBTITLE,
    METADATA,
    AI_SUBTITLE,
    GENERAL,
    ABOUT,
}

private enum class SettingRow(
    val titleResId: Int,
    val descriptionResId: Int,
    val icon: ImageVector,
    val setting: Setting,
    val colors: (AppleColors) -> Pair<Color, Color>,
) {
    APPEARANCE(
        titleResId = R.string.appearance_name,
        descriptionResId = R.string.appearance_description,
        icon = NextIcons.Appearance,
        setting = Setting.APPEARANCE,
        colors = { it.blue to it.blueTint },
    ),
    MEDIA_LIBRARY(
        titleResId = R.string.media_library,
        descriptionResId = R.string.media_library_description,
        icon = NextIcons.Movie,
        setting = Setting.MEDIA_LIBRARY,
        colors = { it.purple to it.purpleTint },
    ),
    PLAYER(
        titleResId = R.string.player_name,
        descriptionResId = R.string.player_description,
        icon = NextIcons.Player,
        setting = Setting.PLAYER,
        colors = { it.blue to it.blueTint },
    ),
    GESTURES(
        titleResId = R.string.gestures_name,
        descriptionResId = R.string.gestures_description,
        icon = NextIcons.SwipeHorizontal,
        setting = Setting.GESTURES,
        colors = { it.teal to it.tealTint },
    ),
    AUDIO(
        titleResId = R.string.audio,
        descriptionResId = R.string.audio_desc,
        icon = NextIcons.Audio,
        setting = Setting.AUDIO,
        colors = { it.orange to it.orangeTint },
    ),
    SUBTITLE(
        titleResId = R.string.subtitle,
        descriptionResId = R.string.subtitle_desc,
        icon = NextIcons.Subtitle,
        setting = Setting.SUBTITLE,
        colors = { it.green to it.greenTint },
    ),
    METADATA(
        titleResId = R.string.metadata_title,
        descriptionResId = R.string.metadata_description,
        icon = NextIcons.Cloud,
        setting = Setting.METADATA,
        colors = { it.teal to it.tealTint },
    ),
    AI_SUBTITLE(
        titleResId = R.string.ai_subtitle_title,
        descriptionResId = R.string.ai_subtitle_description,
        icon = NextIcons.Language,
        setting = Setting.AI_SUBTITLE,
        colors = { it.purple to it.purpleTint },
    ),
    GENERAL(
        titleResId = R.string.general_name,
        descriptionResId = R.string.general_description,
        icon = NextIcons.ExtraSettings,
        setting = Setting.GENERAL,
        colors = { it.secondaryLabel to it.bg },
    ),
    ABOUT(
        titleResId = R.string.about_name,
        descriptionResId = R.string.about_description,
        icon = NextIcons.Info,
        setting = Setting.ABOUT,
        colors = { it.blue to it.blueTint },
    ),
}
