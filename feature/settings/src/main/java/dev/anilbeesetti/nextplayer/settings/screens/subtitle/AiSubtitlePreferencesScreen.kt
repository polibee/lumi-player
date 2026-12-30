package dev.anilbeesetti.nextplayer.settings.screens.subtitle

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.common.Utils
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleEntry
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleKind
import dev.anilbeesetti.nextplayer.core.model.AsrProviderProfile
import dev.anilbeesetti.nextplayer.core.model.AsrRateLimitTier
import dev.anilbeesetti.nextplayer.core.model.SubtitleBilingualMode
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.AppleBadgeTone
import dev.anilbeesetti.nextplayer.core.ui.components.AppleButtonStyle
import dev.anilbeesetti.nextplayer.core.ui.components.AppleCard
import dev.anilbeesetti.nextplayer.core.ui.components.AppleGroupedRow
import dev.anilbeesetti.nextplayer.core.ui.components.AppleInsetGroupedSection
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePillBadge
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePrimaryButton
import dev.anilbeesetti.nextplayer.core.ui.components.AppleSegmentedControl
import dev.anilbeesetti.nextplayer.core.ui.components.NextSwitch
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AiSubtitlePreferencesScreen(viewModel: AiSubtitlePreferencesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    AiSubtitlePreferencesContent(
        state = state,
        onAction = viewModel::onAction,
        onReadSubtitleContent = viewModel::readSubtitleContent,
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun AiSubtitlePreferencesContent(
    state: AiSubtitleUiState,
    onAction: (AiSubtitleAction) -> Unit,
    onReadSubtitleContent: suspend (String) -> String?,
) {
    val appleColors = AppleTheme.colors
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showTranslateKey by remember { mutableStateOf(false) }
    var showAsrKey by remember { mutableStateOf(false) }
    var showSavedSubtitlesSheet by rememberSaveable { mutableStateOf(false) }
    var pendingExportId by remember { mutableStateOf<String?>(null) }

    val exportSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip"),
    ) { destUri ->
        val exportId = pendingExportId
        pendingExportId = null
        if (destUri != null && exportId != null) {
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val content = onReadSubtitleContent(exportId)
                            ?: error("Subtitle file not found")
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            out.write(content.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }.isSuccess
                }
                Toast.makeText(
                    context,
                    context.getString(
                        if (ok) R.string.ai_export_success else R.string.ai_export_failed,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(R.string.ai_subtitle_title),
                navigationIcon = {
                    FilledTonalIconButton(onClick = { onAction(AiSubtitleAction.NavigateUp) }) {
                        Icon(
                            imageVector = NextIcons.ArrowBack,
                            contentDescription = stringResource(R.string.navigate_up),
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
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = 16.dp,
                    vertical = 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppleSegmentedControl(
                options = listOf(
                    stringResource(R.string.ai_subtitle_tab_translate),
                    stringResource(R.string.ai_subtitle_tab_asr),
                ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )

            if (selectedTab == 0) {
                TranslateConfigSection(
                    state = state,
                    showApiKey = showTranslateKey,
                    onToggleKey = { showTranslateKey = !showTranslateKey },
                    onAction = onAction,
                )
            } else {
                AsrConfigSection(
                    state = state,
                    showApiKey = showAsrKey,
                    onToggleKey = { showAsrKey = !showAsrKey },
                    onAction = onAction,
                )
            }

            AppleInsetGroupedSection {
                AppleGroupedRow(
                    title = stringResource(R.string.ai_saved_subtitles_title),
                    subtitle = stringResource(
                        R.string.ai_saved_subtitles_count,
                        state.savedSubtitles.size,
                        Utils.formatFileSize(state.cacheSizeBytes),
                    ),
                    icon = NextIcons.Subtitle,
                    iconTint = appleColors.teal,
                    iconBackground = appleColors.tealTint,
                    showChevron = true,
                    showDivider = true,
                    onClick = {
                        onAction(AiSubtitleAction.RefreshSavedSubtitles)
                        showSavedSubtitlesSheet = true
                    },
                )
                AppleGroupedRow(
                    title = stringResource(R.string.ai_clear_cache),
                    subtitle = if (state.cacheCleared) {
                        stringResource(R.string.ai_cache_cleared)
                    } else {
                        Utils.formatFileSize(state.cacheSizeBytes)
                    },
                    icon = NextIcons.DeleteSweep,
                    iconTint = appleColors.orange,
                    iconBackground = appleColors.orangeTint,
                    showChevron = false,
                    onClick = { onAction(AiSubtitleAction.ClearCache) },
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    state.editingAsrProfile?.let { draft ->
        AsrNodeEditorSheet(
            draft = draft,
            isNew = state.isNewAsrProfile,
            testStatus = state.asrTestStatus,
            showApiKey = showAsrKey,
            onToggleKey = { showAsrKey = !showAsrKey },
            onAction = onAction,
        )
    }

    if (showSavedSubtitlesSheet) {
        SavedSubtitlesSheet(
            entries = state.savedSubtitles,
            selectedIds = state.selectedSubtitleIds,
            onToggleSelect = { onAction(AiSubtitleAction.ToggleSubtitleSelection(it)) },
            onExportSingle = { entry ->
                pendingExportId = entry.id
                val baseName = entry.videoTitle
                    .substringBeforeLast('.')
                    .replace(
                        Regex("""[\\/:*?"<>|]"""),
                        "_",
                    )
                    .ifBlank { "ai_subtitle" }
                exportSrtLauncher.launch("$baseName.srt")
            },
            onDeleteSingle = { onAction(AiSubtitleAction.DeleteSavedSubtitles(setOf(it))) },
            onDeleteSelected = {
                onAction(AiSubtitleAction.DeleteSavedSubtitles(state.selectedSubtitleIds))
            },
            onDismiss = { showSavedSubtitlesSheet = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranslateConfigSection(
    state: AiSubtitleUiState,
    showApiKey: Boolean,
    onToggleKey: () -> Unit,
    onAction: (AiSubtitleAction) -> Unit,
) {
    val appleColors = AppleTheme.colors
    val modeOptions = listOf(
        SubtitleBilingualMode.BILINGUAL_TOP_TRANSLATED to
            stringResource(R.string.ai_bilingual_top_translated),
        SubtitleBilingualMode.BILINGUAL_TOP_ORIGINAL to
            stringResource(R.string.ai_bilingual_top_original),
        SubtitleBilingualMode.TRANSLATED_ONLY to
            stringResource(R.string.ai_bilingual_translated_only),
    )

    AppleInsetGroupedSection(header = stringResource(R.string.ai_translate_section)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.ai_presets),
                style = MaterialTheme.typography.labelMedium,
                color = appleColors.secondaryLabel,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PresetChip("DeepSeek") {
                    onAction(
                        AiSubtitleAction.ApplyTranslatePreset(
                            baseUrl = "https://api.deepseek.com/v1",
                            model = "deepseek-chat",
                        ),
                    )
                }
                PresetChip("OpenAI") {
                    onAction(
                        AiSubtitleAction.ApplyTranslatePreset(
                            baseUrl = "https://api.openai.com/v1",
                            model = "gpt-4o-mini",
                        ),
                    )
                }
                PresetChip("OpenRouter") {
                    onAction(
                        AiSubtitleAction.ApplyTranslatePreset(
                            baseUrl = AsrProviderProfile.OPENROUTER_BASE_URL,
                            model = "google/gemini-2.0-flash-exp:free",
                        ),
                    )
                }
                PresetChip("SiliconFlow") {
                    onAction(
                        AiSubtitleAction.ApplyTranslatePreset(
                            baseUrl = "https://api.siliconflow.cn/v1",
                            model = "Qwen/Qwen2.5-7B-Instruct",
                        ),
                    )
                }
            }

            AiInputField(
                value = state.translateBaseUrl,
                onValueChange = { onAction(AiSubtitleAction.UpdateTranslateBaseUrl(it)) },
                label = stringResource(R.string.ai_base_url),
                placeholder = "https://api.deepseek.com/v1",
            )
            AiInputField(
                value = state.translateApiKey,
                onValueChange = { onAction(AiSubtitleAction.UpdateTranslateApiKey(it)) },
                label = stringResource(R.string.ai_api_key),
                placeholder = "sk-...",
                isSecret = true,
                showSecret = showApiKey,
                onToggleSecret = onToggleKey,
            )
            AiInputField(
                value = state.translateModel,
                onValueChange = { onAction(AiSubtitleAction.UpdateTranslateModel(it)) },
                label = stringResource(R.string.ai_model),
                placeholder = "deepseek-chat",
            )
            AiInputField(
                value = state.translateTargetLang,
                onValueChange = { onAction(AiSubtitleAction.UpdateTranslateTargetLang(it)) },
                label = stringResource(R.string.ai_target_lang),
                placeholder = "Simplified Chinese",
            )

            Text(
                text = stringResource(R.string.ai_bilingual_mode),
                style = MaterialTheme.typography.labelMedium,
                color = appleColors.secondaryLabel,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                modeOptions.forEach { (mode, label) ->
                    val selected = state.bilingualMode == mode
                    ApplePillBadge(
                        text = label,
                        tone = if (selected) AppleBadgeTone.Blue else AppleBadgeTone.Neutral,
                        showDot = selected,
                        modifier = Modifier.clickable {
                            onAction(AiSubtitleAction.UpdateBilingualMode(mode))
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ApplePrimaryButton(
                    text = if (state.saved) {
                        stringResource(R.string.saved_toast)
                    } else {
                        stringResource(R.string.ai_save)
                    },
                    onClick = { onAction(AiSubtitleAction.Save) },
                    style = if (state.saved) AppleButtonStyle.Green else AppleButtonStyle.Blue,
                    modifier = Modifier.weight(1f),
                )
                ApplePrimaryButton(
                    text = if (state.translateTestStatus is AiTestStatus.Testing) {
                        stringResource(R.string.ai_testing)
                    } else {
                        stringResource(R.string.ai_test_connection)
                    },
                    onClick = { onAction(AiSubtitleAction.TestTranslate) },
                    style = AppleButtonStyle.Neutral,
                    enabled = state.translateBaseUrl.isNotBlank() &&
                        state.translateTestStatus !is AiTestStatus.Testing,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    TestStatusCard(status = state.translateTestStatus)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AsrConfigSection(
    state: AiSubtitleUiState,
    showApiKey: Boolean,
    onToggleKey: () -> Unit,
    onAction: (AiSubtitleAction) -> Unit,
) {
    val appleColors = AppleTheme.colors

    AppleInsetGroupedSection(header = stringResource(R.string.ai_asr_nodes_section)) {
        if (state.asrProfiles.isEmpty()) {
            Text(
                text = stringResource(R.string.ai_asr_nodes_empty),
                style = MaterialTheme.typography.bodySmall,
                color = appleColors.secondaryLabel,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            state.asrProfiles.forEachIndexed { index, profile ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAction(AiSubtitleAction.OpenEditAsrNode(profile)) }
                        .padding(
                            horizontal = 16.dp,
                            vertical = 12.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ApplePillBadge(
                                text = if (index == 0) {
                                    stringResource(R.string.ai_asr_node_primary)
                                } else {
                                    stringResource(
                                        R.string.ai_asr_node_fallback,
                                        index,
                                    )
                                },
                                tone = if (index == 0) AppleBadgeTone.Blue else AppleBadgeTone.Teal,
                            )
                            ApplePillBadge(
                                text = if (profile.rateLimitTier == AsrRateLimitTier.PAID) {
                                    "Paid"
                                } else {
                                    "Free"
                                },
                                tone = if (profile.rateLimitTier == AsrRateLimitTier.PAID) {
                                    AppleBadgeTone.Green
                                } else {
                                    AppleBadgeTone.Orange
                                },
                            )
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = appleColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${profile.model} · ${profile.baseUrl.removePrefix(
                                "https://",
                            ).removePrefix("http://")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = appleColors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (index > 0) {
                        IconButton(
                            onClick = {
                                onAction(
                                    AiSubtitleAction.MoveAsrNode(
                                        profile.id,
                                        -1,
                                    ),
                                )
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = NextIcons.ArrowUpward,
                                contentDescription = null,
                                tint = appleColors.secondaryLabel,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (index < state.asrProfiles.lastIndex) {
                        IconButton(
                            onClick = {
                                onAction(
                                    AiSubtitleAction.MoveAsrNode(
                                        profile.id,
                                        1,
                                    ),
                                )
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = NextIcons.ArrowDownward,
                                contentDescription = null,
                                tint = appleColors.secondaryLabel,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    NextSwitch(
                        checked = profile.enabled,
                        onCheckedChange = { enabled ->
                            onAction(
                                AiSubtitleAction.ToggleAsrNodeEnabled(
                                    profile.id,
                                    enabled,
                                ),
                            )
                        },
                    )
                }
                if (index < state.asrProfiles.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 16.dp),
                        thickness = 0.5.dp,
                        color = appleColors.separator,
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = appleColors.separator,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ApplePrimaryButton(
                    text = stringResource(R.string.ai_asr_add_groq),
                    onClick = { onAction(AiSubtitleAction.OpenAddAsrNode(AsrPresetType.GROQ)) },
                    style = AppleButtonStyle.Blue,
                    compact = true,
                )
                ApplePrimaryButton(
                    text = stringResource(R.string.ai_asr_add_siliconflow),
                    onClick = {
                        onAction(AiSubtitleAction.OpenAddAsrNode(AsrPresetType.SILICONFLOW))
                    },
                    style = AppleButtonStyle.Neutral,
                    compact = true,
                )
                ApplePrimaryButton(
                    text = stringResource(R.string.ai_asr_add_openrouter),
                    onClick = {
                        onAction(AiSubtitleAction.OpenAddAsrNode(AsrPresetType.OPENROUTER))
                    },
                    style = AppleButtonStyle.Neutral,
                    compact = true,
                )
                ApplePrimaryButton(
                    text = stringResource(R.string.ai_asr_add_selfhosted),
                    onClick = {
                        onAction(AiSubtitleAction.OpenAddAsrNode(AsrPresetType.SELF_HOSTED))
                    },
                    style = AppleButtonStyle.Neutral,
                    compact = true,
                )
            }
            Text(
                text = stringResource(R.string.ai_asr_selfhosted_hint),
                style = MaterialTheme.typography.labelSmall,
                color = appleColors.tertiaryLabel,
            )
        }
    }

    AppleInsetGroupedSection(header = stringResource(R.string.ai_asr_options_section)) {
        AppleGroupedRow(
            title = stringResource(R.string.ai_asr_auto_translate),
            subtitle = stringResource(R.string.ai_asr_auto_translate_desc),
            icon = NextIcons.Language,
            iconTint = appleColors.blue,
            iconBackground = appleColors.blueTint,
            showChevron = false,
            showDivider = true,
            trailingContent = {
                NextSwitch(
                    checked = state.asrAutoTranslate,
                    onCheckedChange = { onAction(AiSubtitleAction.UpdateAsrAutoTranslate(it)) },
                )
            },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AiInputField(
                value = state.asrLanguage,
                onValueChange = { onAction(AiSubtitleAction.UpdateAsrLanguage(it)) },
                label = stringResource(R.string.ai_asr_source_lang),
                placeholder = "ja / en / zh",
            )
            ApplePrimaryButton(
                text = if (state.saved) {
                    stringResource(R.string.saved_toast)
                } else {
                    stringResource(R.string.ai_save)
                },
                onClick = { onAction(AiSubtitleAction.Save) },
                style = if (state.saved) AppleButtonStyle.Green else AppleButtonStyle.Blue,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AsrNodeEditorSheet(
    draft: AsrProviderProfile,
    isNew: Boolean,
    testStatus: AiTestStatus,
    showApiKey: Boolean,
    onToggleKey: () -> Unit,
    onAction: (AiSubtitleAction) -> Unit,
) {
    val appleColors = AppleTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { onAction(AiSubtitleAction.DismissAsrNodeEditor) },
        sheetState = sheetState,
        containerColor = appleColors.surface,
        shape = RoundedCornerShape(
            topStart = 24.dp,
            topEnd = 24.dp,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.ai_asr_node_editor_title),
                style = MaterialTheme.typography.titleLarge,
                color = appleColors.label,
            )
            AiInputField(
                value = draft.name,
                onValueChange = {
                    onAction(AiSubtitleAction.UpdateAsrDraft(draft.copy(name = it)))
                },
                label = stringResource(R.string.ai_asr_node_name),
                placeholder = "Groq Whisper / Speaches",
            )
            AiInputField(
                value = draft.baseUrl,
                onValueChange = {
                    onAction(AiSubtitleAction.UpdateAsrDraft(draft.copy(baseUrl = it)))
                },
                label = stringResource(R.string.ai_base_url),
                placeholder = "https://api.groq.com/openai/v1",
            )
            AiInputField(
                value = draft.apiKey,
                onValueChange = {
                    onAction(AiSubtitleAction.UpdateAsrDraft(draft.copy(apiKey = it)))
                },
                label = stringResource(R.string.ai_api_key),
                placeholder = "gsk_... / sk-... / Bearer token",
                isSecret = true,
                showSecret = showApiKey,
                onToggleSecret = onToggleKey,
            )
            AiInputField(
                value = draft.model,
                onValueChange = {
                    onAction(AiSubtitleAction.UpdateAsrDraft(draft.copy(model = it)))
                },
                label = stringResource(R.string.ai_model),
                placeholder = "whisper-large-v3-turbo",
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.ai_asr_rate_limit_tier),
                    style = MaterialTheme.typography.labelMedium,
                    color = appleColors.secondaryLabel,
                )
                AppleSegmentedControl(
                    options = listOf(
                        stringResource(R.string.ai_asr_tier_free),
                        stringResource(R.string.ai_asr_tier_paid),
                    ),
                    selectedIndex = if (draft.rateLimitTier == AsrRateLimitTier.PAID) 1 else 0,
                    onSelect = { idx ->
                        val tier = if (idx == 1) {
                            AsrRateLimitTier.PAID
                        } else {
                            AsrRateLimitTier.FREE
                        }
                        onAction(
                            AiSubtitleAction.UpdateAsrDraft(draft.copy(rateLimitTier = tier)),
                        )
                    },
                )
                Text(
                    text = stringResource(R.string.ai_asr_tier_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = appleColors.tertiaryLabel,
                )
            }

            TestStatusCard(status = testStatus)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ApplePrimaryButton(
                    text = if (testStatus is AiTestStatus.Testing) {
                        stringResource(R.string.ai_testing)
                    } else {
                        stringResource(R.string.ai_test_connection)
                    },
                    onClick = { onAction(AiSubtitleAction.TestAsrDraft) },
                    style = AppleButtonStyle.Neutral,
                    enabled = draft.baseUrl.isNotBlank() && testStatus !is AiTestStatus.Testing,
                    modifier = Modifier.weight(1f),
                )
                ApplePrimaryButton(
                    text = stringResource(R.string.ai_save),
                    onClick = { onAction(AiSubtitleAction.SaveAsrDraft) },
                    style = AppleButtonStyle.Blue,
                    enabled = draft.baseUrl.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }
            if (!isNew) {
                ApplePrimaryButton(
                    text = stringResource(R.string.ai_asr_delete_node),
                    onClick = { onAction(AiSubtitleAction.DeleteAsrNode(draft.id)) },
                    style = AppleButtonStyle.Red,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, onClick: () -> Unit) {
    ApplePillBadge(
        text = label,
        tone = AppleBadgeTone.Teal,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun AiInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    isSecret: Boolean = false,
    showSecret: Boolean = false,
    onToggleSecret: (() -> Unit)? = null,
) {
    val appleColors = AppleTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (isSecret && !showSecret) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        trailingIcon = if (isSecret && onToggleSecret != null) {
            {
                IconButton(onClick = onToggleSecret) {
                    Icon(
                        imageVector = if (showSecret) {
                            NextIcons.VisibilityOff
                        } else {
                            NextIcons.Visibility
                        },
                        contentDescription = null,
                        tint = appleColors.tertiaryLabel,
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isSecret) KeyboardType.Password else KeyboardType.Uri,
        ),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = appleColors.blue,
            unfocusedBorderColor = appleColors.separator,
            focusedContainerColor = appleColors.bg,
            unfocusedContainerColor = appleColors.bg,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TestStatusCard(status: AiTestStatus) {
    val appleColors = AppleTheme.colors
    when (status) {
        AiTestStatus.Idle -> Unit

        AiTestStatus.Testing -> {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = appleColors.blue,
                    )
                    Text(
                        text = stringResource(R.string.ai_testing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = appleColors.secondaryLabel,
                    )
                }
            }
        }

        is AiTestStatus.Success -> {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ApplePillBadge(
                        text = stringResource(R.string.ai_connected),
                        tone = AppleBadgeTone.Green,
                        showDot = true,
                    )
                    Text(
                        text = status.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = appleColors.secondaryLabel,
                    )
                }
            }
        }

        is AiTestStatus.Error -> {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ApplePillBadge(
                        text = "Error",
                        tone = AppleBadgeTone.Red,
                        showDot = true,
                    )
                    Text(
                        text = status.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = appleColors.secondaryLabel,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedSubtitlesSheet(
    entries: List<AiSubtitleEntry>,
    selectedIds: Set<String>,
    onToggleSelect: (String) -> Unit,
    onExportSingle: (AiSubtitleEntry) -> Unit,
    onDeleteSingle: (String) -> Unit,
    onDeleteSelected: () -> Unit,
    onDismiss: () -> Unit,
) {
    val appleColors = AppleTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = appleColors.surface,
        shape = RoundedCornerShape(
            topStart = 24.dp,
            topEnd = 24.dp,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.ai_saved_subtitles_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = appleColors.label,
                )
                if (selectedIds.isNotEmpty()) {
                    ApplePrimaryButton(
                        text = stringResource(
                            R.string.ai_saved_subtitles_delete_selected,
                            selectedIds.size,
                        ),
                        onClick = onDeleteSelected,
                        style = AppleButtonStyle.Red,
                        compact = true,
                    )
                }
            }

            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.ai_saved_subtitles_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = appleColors.secondaryLabel,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                entries.forEachIndexed { index, entry ->
                    val isSelected = entry.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleSelect(entry.id) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (isSelected) {
                                NextIcons.CheckBox
                            } else {
                                NextIcons.CheckBoxOutline
                            },
                            contentDescription = null,
                            tint = if (isSelected) appleColors.blue else appleColors.tertiaryLabel,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = entry.videoTitle.ifBlank { entry.fileName },
                                style = MaterialTheme.typography.titleSmall,
                                color = appleColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ApplePillBadge(
                                    text = stringResource(
                                        if (entry.kind == AiSubtitleKind.ASR) {
                                            R.string.ai_saved_kind_asr
                                        } else {
                                            R.string.ai_saved_kind_translated
                                        },
                                    ),
                                    tone = if (entry.kind == AiSubtitleKind.ASR) {
                                        AppleBadgeTone.Teal
                                    } else {
                                        AppleBadgeTone.Blue
                                    },
                                )
                                Text(
                                    text = Utils.formatFileSize(entry.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = appleColors.tertiaryLabel,
                                )
                            }
                        }
                        IconButton(onClick = { onExportSingle(entry) }) {
                            Icon(
                                imageVector = NextIcons.Share,
                                contentDescription = stringResource(R.string.ai_export_subtitle),
                                tint = appleColors.blue,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(onClick = { onDeleteSingle(entry.id) }) {
                            Icon(
                                imageVector = NextIcons.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = appleColors.red,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (index < entries.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = appleColors.separator,
                        )
                    }
                }
            }
        }
    }
}
