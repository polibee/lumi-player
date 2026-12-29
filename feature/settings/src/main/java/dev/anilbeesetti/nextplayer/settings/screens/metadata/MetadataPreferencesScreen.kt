package dev.anilbeesetti.nextplayer.settings.screens.metadata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieDetail
import dev.anilbeesetti.nextplayer.core.model.MetadataMovieSummary
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderConfig
import dev.anilbeesetti.nextplayer.core.model.MetadataProviderType
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.AppleBadgeTone
import dev.anilbeesetti.nextplayer.core.ui.components.AppleButtonStyle
import dev.anilbeesetti.nextplayer.core.ui.components.AppleCard
import dev.anilbeesetti.nextplayer.core.ui.components.AppleGroupedRow
import dev.anilbeesetti.nextplayer.core.ui.components.AppleInsetGroupedSection
import dev.anilbeesetti.nextplayer.core.ui.components.AppleMetricItem
import dev.anilbeesetti.nextplayer.core.ui.components.AppleMetricStrip
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePillBadge
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePrimaryButton
import dev.anilbeesetti.nextplayer.core.ui.components.AppleSegmentedControl
import dev.anilbeesetti.nextplayer.core.ui.components.NextSwitch
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleRadii
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme
import dev.anilbeesetti.nextplayer.core.ui.theme.tabularNums
import java.util.Locale

@Composable
fun MetadataPreferencesScreen(viewModel: MetadataPreferencesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MetadataPreferencesContent(
        state = state,
        onAction = viewModel::onAction,
        posterUrlFor = viewModel::buildPosterUrl,
        backdropUrlFor = viewModel::buildBackdropUrl,
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun MetadataPreferencesContent(
    state: MetadataUiState,
    onAction: (MetadataAction) -> Unit,
    posterUrlFor: (MetadataMovieSummary) -> String?,
    backdropUrlFor: (MetadataMovieDetail) -> String?,
) {
    val appleColors = AppleTheme.colors
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabLabels = listOf(
        stringResource(R.string.metadata_server_section),
        stringResource(R.string.metadata_search_title),
    )

    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(R.string.metadata_title),
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = { onAction(MetadataAction.NavigateUp) },
                    ) {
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
                options = tabLabels,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )

            if (selectedTab == 0) {
                MetadataProvidersTab(
                    state = state,
                    onAction = onAction,
                )
            } else {
                MetadataSearchTab(
                    state = state,
                    onAction = onAction,
                    posterUrlFor = posterUrlFor,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    state.editingProvider?.let { draft ->
        val editorSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onAction(MetadataAction.DismissProviderEditor) },
            sheetState = editorSheetState,
            containerColor = appleColors.surface,
            shape = RoundedCornerShape(
                topStart = AppleRadii.Sheet,
                topEnd = AppleRadii.Sheet,
            ),
        ) {
            ProviderEditorSheet(
                draft = draft,
                isNew = state.isNewProvider,
                connectionStatus = state.connectionStatus,
                onUpdateDraft = { onAction(MetadataAction.UpdateDraft(it)) },
                onSave = { onAction(MetadataAction.SaveDraftProvider) },
                onTest = { onAction(MetadataAction.TestDraftConnection) },
                onDelete = { onAction(MetadataAction.DeleteProvider(draft.id)) },
            )
        }
    }

    state.selectedDetail?.let { detail ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onAction(MetadataAction.DismissMovieDetail) },
            sheetState = sheetState,
            containerColor = appleColors.surface,
            shape = RoundedCornerShape(
                topStart = AppleRadii.Sheet,
                topEnd = AppleRadii.Sheet,
            ),
        ) {
            MetadataDetailSheetContent(
                detail = detail,
                backdropUrl = backdropUrlFor(detail),
                isLoading = state.detailLoading,
                error = state.detailError,
            )
        }
    }
}

@Composable
private fun MetadataProvidersTab(state: MetadataUiState, onAction: (MetadataAction) -> Unit) {
    val appleColors = AppleTheme.colors

    AppleInsetGroupedSection {
        AppleGroupedRow(
            title = stringResource(R.string.metadata_enable),
            subtitle = stringResource(R.string.metadata_enable_desc),
            icon = NextIcons.Cloud,
            iconTint = if (state.enabled) appleColors.green else appleColors.teal,
            iconBackground = if (state.enabled) appleColors.greenTint else appleColors.tealTint,
            showChevron = false,
            showDivider = true,
            trailingContent = {
                NextSwitch(
                    checked = state.enabled,
                    onCheckedChange = { onAction(MetadataAction.UpdateEnabled(it)) },
                )
            },
        )
        AppleGroupedRow(
            title = stringResource(R.string.metadata_auto_cover),
            subtitle = stringResource(R.string.metadata_auto_cover_desc),
            icon = NextIcons.Image,
            iconTint = if (state.autoCoverEnabled && state.enabled) {
                appleColors.blue
            } else {
                appleColors.tertiaryLabel
            },
            iconBackground = if (state.autoCoverEnabled && state.enabled) {
                appleColors.blueTint
            } else {
                appleColors.bg
            },
            showChevron = false,
            showDivider = true,
            trailingContent = {
                NextSwitch(
                    checked = state.autoCoverEnabled,
                    enabled = state.enabled,
                    onCheckedChange = { onAction(MetadataAction.UpdateAutoCover(it)) },
                )
            },
        )
        AppleGroupedRow(
            title = stringResource(R.string.metadata_clear_cache),
            subtitle = if (state.cacheCleared) {
                stringResource(R.string.metadata_cache_cleared)
            } else {
                null
            },
            icon = NextIcons.DeleteSweep,
            iconTint = appleColors.orange,
            iconBackground = appleColors.orangeTint,
            showChevron = false,
            onClick = { onAction(MetadataAction.ClearCoverCache) },
        )
    }

    AppleInsetGroupedSection(
        header = stringResource(R.string.metadata_server_section),
        footer = stringResource(R.string.metadata_https_warning),
    ) {
        if (state.providers.isEmpty()) {
            Box(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.metadata_empty_providers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = appleColors.secondaryLabel,
                )
            }
        } else {
            state.providers.forEachIndexed { index, provider ->
                val isTmdb = provider.type == MetadataProviderType.TMDB
                AppleGroupedRow(
                    title = provider.name,
                    subtitle = provider.baseUrl
                        .removePrefix("https://")
                        .removePrefix("http://"),
                    icon = if (isTmdb) NextIcons.Movie else NextIcons.Dns,
                    iconTint = if (isTmdb) appleColors.blue else appleColors.teal,
                    iconBackground = if (isTmdb) appleColors.blueTint else appleColors.tealTint,
                    showChevron = false,
                    showDivider = index < state.providers.lastIndex,
                    onClick = { onAction(MetadataAction.OpenEditProvider(provider)) },
                    trailingContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ApplePillBadge(
                                text = if (isTmdb) "TMDB" else "REST",
                                tone = if (isTmdb) AppleBadgeTone.Blue else AppleBadgeTone.Teal,
                            )
                            NextSwitch(
                                checked = provider.enabled,
                                onCheckedChange = {
                                    onAction(
                                        MetadataAction.ToggleProviderEnabled(
                                            provider.id,
                                            it,
                                        ),
                                    )
                                },
                            )
                        }
                    },
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ApplePrimaryButton(
            text = stringResource(R.string.metadata_add_tmdb),
            onClick = { onAction(MetadataAction.OpenAddProvider(MetadataProviderType.TMDB)) },
            style = AppleButtonStyle.Blue,
            leadingIcon = NextIcons.Add,
            modifier = Modifier.weight(1f),
        )
        ApplePrimaryButton(
            text = stringResource(R.string.metadata_add_custom),
            onClick = {
                onAction(MetadataAction.OpenAddProvider(MetadataProviderType.CUSTOM_REST))
            },
            style = AppleButtonStyle.Neutral,
            leadingIcon = NextIcons.Add,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ProviderEditorSheet(
    draft: MetadataProviderConfig,
    isNew: Boolean,
    connectionStatus: MetadataConnectionState,
    onUpdateDraft: (MetadataProviderConfig) -> Unit,
    onSave: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
) {
    val appleColors = AppleTheme.colors
    var showSecret by remember { mutableStateOf(false) }
    val isTmdb = draft.type == MetadataProviderType.TMDB
    val isPlainHttp = draft.baseUrl.trim().startsWith(
        "http://",
        ignoreCase = true,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isTmdb) {
                    stringResource(R.string.metadata_provider_type_tmdb)
                } else {
                    stringResource(R.string.metadata_provider_type_custom)
                },
                style = MaterialTheme.typography.titleLarge,
                color = appleColors.label,
            )
            ApplePillBadge(
                text = if (isTmdb) "TMDB v3" else "REST",
                tone = if (isTmdb) AppleBadgeTone.Blue else AppleBadgeTone.Teal,
            )
        }

        OutlinedTextField(
            value = draft.name,
            onValueChange = { onUpdateDraft(draft.copy(name = it)) },
            label = { Text(stringResource(R.string.metadata_provider_name)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = appleColors.blue,
                unfocusedBorderColor = appleColors.separator,
                focusedContainerColor = appleColors.bg,
                unfocusedContainerColor = appleColors.bg,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = draft.baseUrl,
            onValueChange = { onUpdateDraft(draft.copy(baseUrl = it)) },
            label = { Text(stringResource(R.string.metadata_server_url)) },
            placeholder = {
                Text(
                    if (isTmdb) {
                        MetadataProviderConfig.DEFAULT_TMDB_BASE_URL
                    } else {
                        "https://metadata.example.com"
                    },
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = appleColors.blue,
                unfocusedBorderColor = appleColors.separator,
                focusedContainerColor = appleColors.bg,
                unfocusedContainerColor = appleColors.bg,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = draft.apiKey,
            onValueChange = { onUpdateDraft(draft.copy(apiKey = it)) },
            label = { Text(stringResource(R.string.metadata_token)) },
            placeholder = { Text(stringResource(R.string.metadata_token_placeholder)) },
            trailingIcon = {
                IconButton(onClick = { showSecret = !showSecret }) {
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
            },
            visualTransformation = if (showSecret) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = appleColors.blue,
                unfocusedBorderColor = appleColors.separator,
                focusedContainerColor = appleColors.bg,
                unfocusedContainerColor = appleColors.bg,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        if (isTmdb) {
            OutlinedTextField(
                value = draft.language,
                onValueChange = { onUpdateDraft(draft.copy(language = it)) },
                label = { Text(stringResource(R.string.metadata_provider_language)) },
                placeholder = { Text("zh-CN") },
                singleLine = true,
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

        if (isPlainHttp) {
            ApplePillBadge(
                text = "HTTP (unencrypted) — HTTPS recommended",
                tone = AppleBadgeTone.Orange,
                showDot = true,
            )
        }

        when (connectionStatus) {
            MetadataConnectionState.Idle -> Unit

            MetadataConnectionState.Testing -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = appleColors.blue,
                    )
                    Text(
                        text = stringResource(R.string.metadata_testing),
                        style = MaterialTheme.typography.bodySmall,
                        color = appleColors.secondaryLabel,
                    )
                }
            }

            is MetadataConnectionState.Connected -> {
                ApplePillBadge(
                    text = "${stringResource(
                        R.string.metadata_connected,
                    )} (${connectionStatus.providers.size})",
                    tone = AppleBadgeTone.Green,
                    showDot = true,
                )
            }

            MetadataConnectionState.Unauthorized -> {
                ApplePillBadge(
                    text = stringResource(R.string.metadata_unauthorized),
                    tone = AppleBadgeTone.Red,
                    showDot = true,
                )
            }

            is MetadataConnectionState.Error -> {
                Text(
                    text = connectionStatus.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = appleColors.red,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ApplePrimaryButton(
                text = stringResource(R.string.metadata_save),
                onClick = onSave,
                style = AppleButtonStyle.Blue,
                enabled = draft.baseUrl.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
            ApplePrimaryButton(
                text = stringResource(R.string.metadata_test_connection),
                onClick = onTest,
                style = AppleButtonStyle.Neutral,
                enabled = draft.baseUrl.isNotBlank() &&
                    connectionStatus !is MetadataConnectionState.Testing,
                modifier = Modifier.weight(1f),
            )
        }

        if (!isNew) {
            ApplePrimaryButton(
                text = stringResource(R.string.metadata_delete_provider),
                onClick = onDelete,
                style = AppleButtonStyle.Red,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MetadataSearchTab(
    state: MetadataUiState,
    onAction: (MetadataAction) -> Unit,
    posterUrlFor: (MetadataMovieSummary) -> String?,
) {
    val appleColors = AppleTheme.colors
    val context = LocalContext.current
    val hasEnabledProvider = state.providers.any { it.enabled && it.baseUrl.isNotBlank() }

    AppleCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { onAction(MetadataAction.UpdateSearchQuery(it)) },
                placeholder = { Text(stringResource(R.string.metadata_search_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { onAction(MetadataAction.SearchMovies) },
                ),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = appleColors.blue,
                    unfocusedBorderColor = appleColors.separator,
                    focusedContainerColor = appleColors.bg,
                    unfocusedContainerColor = appleColors.bg,
                ),
                modifier = Modifier.weight(1f),
            )
            ApplePrimaryButton(
                text = stringResource(R.string.metadata_search_action),
                onClick = { onAction(MetadataAction.SearchMovies) },
                compact = true,
                enabled = state.searchQuery.isNotBlank() &&
                    hasEnabledProvider &&
                    !state.isSearching,
            )
        }
    }

    when {
        state.isSearching -> {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = appleColors.blue,
                    )
                    Text(
                        text = stringResource(R.string.metadata_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = appleColors.secondaryLabel,
                    )
                }
            }
        }

        state.searchError != null -> {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ApplePillBadge(
                        text = "Search Failed",
                        tone = AppleBadgeTone.Red,
                        showDot = true,
                    )
                    Text(
                        text = state.searchError,
                        style = MaterialTheme.typography.bodySmall,
                        color = appleColors.secondaryLabel,
                    )
                }
            }
        }

        state.hasSearched && state.searchResults.isEmpty() -> {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.metadata_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = appleColors.secondaryLabel,
                )
            }
        }

        else -> {
            state.searchResults.forEach { movie ->
                val posterUrl = remember(
                    movie.provider,
                    movie.id,
                    movie.thumbUrl,
                    movie.coverUrl,
                ) {
                    posterUrlFor(movie)
                }
                AppleCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    onClick = { onAction(MetadataAction.OpenMovieDetail(movie)) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(68.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(appleColors.bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = NextIcons.Movie,
                                contentDescription = null,
                                tint = appleColors.tertiaryLabel.copy(alpha = 0.5f),
                                modifier = Modifier.size(24.dp),
                            )
                            if (!posterUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(posterUrl)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = movie.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = movie.title.ifBlank { movie.number.ifBlank { movie.id } },
                                style = MaterialTheme.typography.titleMedium,
                                color = appleColors.label,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (movie.provider.isNotBlank()) {
                                    ApplePillBadge(
                                        text = movie.provider,
                                        tone = AppleBadgeTone.Teal,
                                    )
                                }
                                if (movie.releaseDate.isNotBlank()) {
                                    ApplePillBadge(
                                        text = movie.releaseDate.take(10),
                                        tone = AppleBadgeTone.Neutral,
                                    )
                                }
                                if (movie.score > 0.0) {
                                    ApplePillBadge(
                                        text = String.format(
                                            Locale.US,
                                            "%.1f",
                                            movie.score,
                                        ),
                                        tone = AppleBadgeTone.Green,
                                    )
                                }
                            }
                            if (movie.actors.isNotEmpty()) {
                                Text(
                                    text = movie.actors.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = appleColors.secondaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            imageVector = NextIcons.ChevronRight,
                            contentDescription = null,
                            tint = appleColors.tertiaryLabel,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataDetailSheetContent(
    detail: MetadataMovieDetail,
    backdropUrl: String?,
    isLoading: Boolean,
    error: String?,
) {
    val appleColors = AppleTheme.colors
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = detail.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(appleColors.bg),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (detail.provider.isNotBlank()) {
                    ApplePillBadge(
                        text = detail.provider,
                        tone = AppleBadgeTone.Teal,
                    )
                }
                if (detail.number.isNotBlank()) {
                    ApplePillBadge(
                        text = detail.number,
                        tone = AppleBadgeTone.Blue,
                    )
                }
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = appleColors.blue,
                    )
                }
            }
            Text(
                text = detail.title.ifBlank { detail.number },
                style = MaterialTheme.typography.titleLarge,
                color = appleColors.label,
            )
        }

        val metrics = buildList {
            if (detail.releaseDate.isNotBlank()) {
                add(
                    AppleMetricItem(
                        label = stringResource(R.string.metadata_release_date),
                        value = detail.releaseDate.take(10),
                    ),
                )
            }
            if (detail.runtime > 0) {
                add(
                    AppleMetricItem(
                        label = stringResource(R.string.metadata_runtime),
                        value = stringResource(
                            R.string.metadata_runtime_minutes,
                            detail.runtime,
                        ),
                    ),
                )
            }
            if (detail.score > 0.0) {
                add(
                    AppleMetricItem(
                        label = "Score",
                        value = String.format(
                            Locale.US,
                            "%.1f",
                            detail.score,
                        ),
                        valueColor = appleColors.green,
                    ),
                )
            }
        }
        if (metrics.isNotEmpty()) {
            AppleMetricStrip(items = metrics)
        }

        if (detail.actors.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.metadata_actors),
                    style = MaterialTheme.typography.labelLarge,
                    color = appleColors.secondaryLabel,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detail.actors.forEach { actor ->
                        ApplePillBadge(
                            text = actor,
                            tone = AppleBadgeTone.Purple,
                        )
                    }
                }
            }
        }

        if (detail.genres.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.metadata_genres),
                    style = MaterialTheme.typography.labelLarge,
                    color = appleColors.secondaryLabel,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detail.genres.take(12).forEach { genre ->
                        ApplePillBadge(
                            text = genre,
                            tone = AppleBadgeTone.Neutral,
                        )
                    }
                }
            }
        }

        if (detail.summary.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.metadata_summary),
                    style = MaterialTheme.typography.labelLarge,
                    color = appleColors.secondaryLabel,
                )
                Text(
                    text = detail.summary,
                    style = MaterialTheme.typography.bodyMedium.tabularNums(),
                    color = appleColors.label,
                )
            }
        }

        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = appleColors.red,
            )
        }
    }
}
