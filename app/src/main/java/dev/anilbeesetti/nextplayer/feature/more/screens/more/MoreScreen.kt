package dev.anilbeesetti.nextplayer.feature.more.screens.more

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.common.extensions.isTelevision
import dev.anilbeesetti.nextplayer.core.media.services.MediaOperationsService
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.base.DataState
import dev.anilbeesetti.nextplayer.core.ui.components.AppleBadgeTone
import dev.anilbeesetti.nextplayer.core.ui.components.AppleCard
import dev.anilbeesetti.nextplayer.core.ui.components.AppleOverviewCard
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePillBadge
import dev.anilbeesetti.nextplayer.core.ui.components.AppleSectionHeader
import dev.anilbeesetti.nextplayer.core.ui.components.BindTopLevelFab
import dev.anilbeesetti.nextplayer.core.ui.components.LocalNavigationBottomPadding
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.components.TopLevelFabKey
import dev.anilbeesetti.nextplayer.core.ui.components.rememberRestorableFocusState
import dev.anilbeesetti.nextplayer.core.ui.components.restorableFocusGroup
import dev.anilbeesetti.nextplayer.core.ui.components.restorableFocusItem
import dev.anilbeesetti.nextplayer.core.ui.components.thenIf
import dev.anilbeesetti.nextplayer.core.ui.components.tvFocusRing
import dev.anilbeesetti.nextplayer.core.ui.components.tvListFocus
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.more.components.HistoryEmptyState
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.VideoGridItem

@Composable
fun MoreScreen(viewModel: MoreViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MoreScreenContent(
        state = state,
        onAction = viewModel::onAction,
    )
}

@Composable
internal fun MoreScreenContent(state: MoreUiState, onAction: (MoreAction) -> Unit) {
    val appleColors = AppleTheme.colors
    BindTopLevelFab(
        TopLevelFabKey.MORE,
        NextIcons.Settings,
    ) { onAction(MoreAction.OpenSettings) }
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { onAction(MoreAction.PlayVideo(it.toString())) }
        }

    val historyCount = state.history.result.orEmpty().size
    val enabledProvidersCount = state.preferences.metadataProviders.count {
        it.enabled && it.baseUrl.isNotBlank()
    }
    val metadataConfigured = enabledProvidersCount > 0 ||
        state.preferences.metadataServerUrl.isNotBlank()
    val metadataActive = state.preferences.metadataEnabled && metadataConfigured

    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(R.string.more),
                fontWeight = FontWeight.Bold,
            )
        },
        containerColor = appleColors.bg,
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = scaffoldPadding.calculateTopPadding())
                .verticalScroll(state = rememberScrollState())
                .tvListFocus()
                .padding(horizontal = 16.dp)
                .padding(
                    bottom =
                        scaffoldPadding.calculateBottomPadding() +
                            LocalNavigationBottomPadding.current + 96.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppleSectionHeader(
                text = stringResource(R.string.overview_section),
                modifier = Modifier.padding(top = 0.dp),
            )

            // 2-column Apple Health style live overview cards (safe for 360dp narrow screens)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppleOverviewCard(
                    title = stringResource(R.string.metadata_title),
                    value = when {
                        metadataActive -> stringResource(R.string.metadata_connected)
                        metadataConfigured -> stringResource(R.string.metadata_disabled)
                        else -> stringResource(R.string.metadata_not_configured)
                    },
                    subtitle = when {
                        enabledProvidersCount > 0 -> stringResource(
                            R.string.metadata_providers_count,
                            enabledProvidersCount,
                        )

                        else ->
                            state.preferences.metadataServerUrl
                                .removePrefix("https://")
                                .removePrefix("http://")
                                .ifBlank { stringResource(R.string.metadata_description) }
                    },
                    icon = NextIcons.Cloud,
                    accentColor = if (metadataActive) appleColors.green else appleColors.teal,
                    accentTint = if (metadataActive) {
                        appleColors.greenTint
                    } else {
                        appleColors.tealTint
                    },
                    onClick = { onAction(MoreAction.OpenMetadata) },
                    modifier = Modifier
                        .weight(1f)
                        .tvFocusRing(),
                )
                AppleOverviewCard(
                    title = stringResource(R.string.vault),
                    value = stringResource(R.string.vault),
                    subtitle = stringResource(R.string.vault_subtitle),
                    icon = NextIcons.Lock,
                    accentColor = appleColors.purple,
                    accentTint = appleColors.purpleTint,
                    onClick = { onAction(MoreAction.OpenVault) },
                    modifier = Modifier
                        .weight(1f)
                        .tvFocusRing(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppleOverviewCard(
                    title = stringResource(R.string.pick_file),
                    value = stringResource(R.string.pick_file),
                    subtitle = stringResource(R.string.pick_file_subtitle),
                    icon = NextIcons.FileOpen,
                    accentColor = appleColors.blue,
                    accentTint = appleColors.blueTint,
                    onClick = { filePicker.launch(input = "video/*") },
                    modifier = Modifier
                        .weight(1f)
                        .tvFocusRing(),
                )
                if (MediaOperationsService.supportsTrash()) {
                    AppleOverviewCard(
                        title = stringResource(R.string.trash),
                        value = stringResource(R.string.trash),
                        subtitle = stringResource(R.string.trash_subtitle),
                        icon = NextIcons.Delete,
                        accentColor = appleColors.red,
                        accentTint = appleColors.redTint,
                        onClick = { onAction(MoreAction.OpenTrash) },
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusRing(),
                    )
                } else {
                    AppleOverviewCard(
                        title = stringResource(R.string.history),
                        value = if (state.preferences.isHistoryPaused) {
                            stringResource(R.string.history_paused_short)
                        } else {
                            historyCount.toString()
                        },
                        subtitle = stringResource(
                            R.string.recent_videos_count,
                            historyCount,
                        ),
                        icon = NextIcons.History,
                        accentColor = appleColors.orange,
                        accentTint = appleColors.orangeTint,
                        onClick = { onAction(MoreAction.OpenHistory) },
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusRing(),
                    )
                }
            }

            HistorySection(
                history = state.history,
                preferences = state.preferences,
                onToggleCollapsed = { onAction(MoreAction.ToggleHistoryCollapsed) },
                onMoreClick = { onAction(MoreAction.OpenHistory) },
                onVideoClick = { onAction(MoreAction.PlayVideo(it.uriString)) },
            )
        }
    }
}

@Composable
private fun HistorySection(
    history: DataState<List<Video>>,
    preferences: ApplicationPreferences,
    onToggleCollapsed: () -> Unit,
    onMoreClick: () -> Unit,
    onVideoClick: (Video) -> Unit,
) {
    val appleColors = AppleTheme.colors
    val allVideos = history.result.orEmpty()
    val videos = allVideos.take(n = 10)
    val isTv = LocalContext.current.isTelevision
    val historyButtonFocusRequester = remember { FocusRequester() }
    val historyFocusState = rememberRestorableFocusState()
    val isCollapsed = preferences.isHistoryCollapsed

    AppleCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleCollapsed)
                .thenIf(condition = isTv) { focusGroup() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.history),
                style = MaterialTheme.typography.titleMedium,
                color = appleColors.label,
            )
            ApplePillBadge(
                text = if (preferences.isHistoryPaused) {
                    stringResource(R.string.history_paused_short)
                } else {
                    stringResource(
                        R.string.recent_videos_count,
                        allVideos.size,
                    )
                },
                tone = if (preferences.isHistoryPaused) {
                    AppleBadgeTone.Orange
                } else {
                    AppleBadgeTone.Blue
                },
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onToggleCollapsed,
                modifier = Modifier.tvFocusRing(),
            ) {
                Icon(
                    imageVector = if (isCollapsed) NextIcons.ExpandMore else NextIcons.ExpandLess,
                    contentDescription = stringResource(
                        if (isCollapsed) R.string.history_expand else R.string.history_collapse,
                    ),
                    tint = appleColors.secondaryLabel,
                )
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .focusRequester(focusRequester = historyButtonFocusRequester)
                    .focusProperties {
                        if (isTv && !isCollapsed && !preferences.isHistoryPaused &&
                            videos.isNotEmpty()
                        ) {
                            down = historyFocusState.requester
                        }
                    }
                    .tvFocusRing(),
            ) {
                Icon(
                    imageVector = NextIcons.ChevronRight,
                    contentDescription = stringResource(R.string.history),
                    tint = appleColors.tertiaryLabel,
                )
            }
        }
        if (isCollapsed && !preferences.isHistoryPaused && videos.isNotEmpty()) {
            Text(
                text = stringResource(R.string.history_collapsed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = appleColors.tertiaryLabel,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        AnimatedVisibility(visible = !isCollapsed) {
            when {
                preferences.isHistoryPaused -> HistoryEmptyState(
                    isHistoryOff = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                history is DataState.Success && videos.isEmpty() -> HistoryEmptyState(
                    isHistoryOff = false,
                    modifier = Modifier.fillMaxWidth(),
                )

                preferences.hideHistoryThumbnails -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                ) {
                    videos.forEachIndexed { index, video ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onVideoClick(video) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = NextIcons.History,
                                contentDescription = null,
                                tint = appleColors.tertiaryLabel,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = video.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = appleColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = video.formattedDuration,
                                style = MaterialTheme.typography.labelSmall,
                                color = appleColors.tertiaryLabel,
                            )
                        }
                        if (index < videos.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = appleColors.separator,
                            )
                        }
                    }
                }

                else -> {
                    LazyRow(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .focusProperties {
                                onExit = {
                                    if (isTv && requestedFocusDirection == FocusDirection.Up) {
                                        historyButtonFocusRequester.requestFocus()
                                    }
                                }
                            }
                            .restorableFocusGroup(
                                state = historyFocusState,
                                ready = false,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = videos,
                            key = { it.uriString },
                        ) { video ->
                            VideoGridItem(
                                video = video,
                                isRecentlyPlayedVideo = false,
                                textStyle = MaterialTheme.typography.bodySmall,
                                preferences = preferences,
                                modifier = Modifier
                                    .width(140.dp)
                                    .restorableFocusItem(
                                        state = historyFocusState,
                                        video.uriString,
                                    ),
                                onClick = { onVideoClick(video) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun MoreScreenContentPreview() {
    NextPlayerTheme {
        MoreScreenContent(
            state = MoreUiState(
                history = DataState.Success(value = emptyList()),
            ),
            onAction = {},
        )
    }
}
