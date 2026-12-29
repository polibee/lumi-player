package dev.anilbeesetti.nextplayer.feature.player.ui.cast

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.media.cast.CastSessionState
import dev.anilbeesetti.nextplayer.core.media.cast.DlnaController
import dev.anilbeesetti.nextplayer.core.media.cast.DlnaDevice
import dev.anilbeesetti.nextplayer.core.media.cast.DlnaTransportState
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.AppleBadgeTone
import dev.anilbeesetti.nextplayer.core.ui.components.AppleButtonStyle
import dev.anilbeesetti.nextplayer.core.ui.components.AppleCard
import dev.anilbeesetti.nextplayer.core.ui.components.AppleGroupedRow
import dev.anilbeesetti.nextplayer.core.ui.components.AppleInsetGroupedSection
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePillBadge
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePrimaryButton
import dev.anilbeesetti.nextplayer.core.ui.components.AppleSegmentedControl
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleRadii
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme
import dev.anilbeesetti.nextplayer.core.ui.theme.tabularNums

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastBottomSheet(
    state: CastSessionState,
    onDismiss: () -> Unit,
    onRescanTv: () -> Unit,
    onSelectTvDevice: (DlnaDevice) -> Unit,
    onStartPcCast: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onVolumeChange: (Int) -> Unit,
    onDisconnect: () -> Unit,
) {
    val appleColors = AppleTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable { mutableIntStateOf(if (state.isPcSharingActive) 1 else 0) }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 0 && !state.isCastingToTv) {
            onRescanTv()
        } else if (selectedTab == 1 && state.serverEndpoints == null) {
            onStartPcCast()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = appleColors.bg,
        shape = RoundedCornerShape(
            topStart = AppleRadii.Sheet,
            topEnd = AppleRadii.Sheet,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.cast_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = appleColors.label,
                )
                if (state.isActive) {
                    ApplePillBadge(
                        text = if (state.isCastingToTv) {
                            state.activeTvDevice?.friendlyName.orEmpty()
                        } else {
                            stringResource(R.string.cast_server_active)
                        },
                        tone = AppleBadgeTone.Green,
                        showDot = true,
                    )
                }
            }

            if (state.isCastingToTv) {
                DlnaRemotePanel(
                    state = state,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekTo = onSeekTo,
                    onSeekBy = onSeekBy,
                    onVolumeChange = onVolumeChange,
                    onDisconnect = onDisconnect,
                )
            } else {
                AppleSegmentedControl(
                    options = listOf(
                        stringResource(R.string.cast_tab_tv),
                        stringResource(R.string.cast_tab_pc),
                    ),
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                )

                if (selectedTab == 0) {
                    TvDiscoveryTab(
                        state = state,
                        onRescan = onRescanTv,
                        onSelectDevice = onSelectTvDevice,
                    )
                } else {
                    PcCastTab(
                        state = state,
                        onStartPcCast = onStartPcCast,
                        onStopSharing = onDisconnect,
                    )
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ApplePillBadge(
                            text = "Error",
                            tone = AppleBadgeTone.Red,
                            showDot = true,
                        )
                        Text(
                            text = state.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = appleColors.secondaryLabel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvDiscoveryTab(
    state: CastSessionState,
    onRescan: () -> Unit,
    onSelectDevice: (DlnaDevice) -> Unit,
) {
    val appleColors = AppleTheme.colors

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.isScanning || state.isConnectingToTv) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = appleColors.blue,
                )
            }
            Text(
                text = when {
                    state.isConnectingToTv -> stringResource(R.string.cast_connecting)
                    state.isScanning -> stringResource(R.string.cast_scanning)
                    else -> "${state.discoveredDevices.size}"
                },
                style = MaterialTheme.typography.bodySmall.tabularNums(),
                color = appleColors.secondaryLabel,
            )
        }
        ApplePrimaryButton(
            text = stringResource(R.string.cast_rescan),
            onClick = onRescan,
            style = AppleButtonStyle.Neutral,
            compact = true,
            enabled = !state.isScanning && !state.isConnectingToTv,
            leadingIcon = NextIcons.Refresh,
        )
    }

    if (state.discoveredDevices.isEmpty() && !state.isScanning) {
        AppleCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.cast_no_devices),
                style = MaterialTheme.typography.bodyMedium,
                color = appleColors.secondaryLabel,
            )
        }
    } else if (state.discoveredDevices.isNotEmpty()) {
        AppleInsetGroupedSection {
            state.discoveredDevices.forEachIndexed { index, device ->
                AppleGroupedRow(
                    title = device.friendlyName,
                    subtitle = device.manufacturer.ifBlank { "DLNA MediaRenderer" },
                    icon = NextIcons.Tv,
                    iconTint = appleColors.blue,
                    iconBackground = appleColors.blueTint,
                    showChevron = true,
                    showDivider = index < state.discoveredDevices.lastIndex,
                    onClick = {
                        if (!state.isConnectingToTv) onSelectDevice(device)
                    },
                )
            }
        }
    }
}

@Composable
private fun PcCastTab(
    state: CastSessionState,
    onStartPcCast: () -> Unit,
    onStopSharing: () -> Unit,
) {
    val appleColors = AppleTheme.colors
    val context = LocalContext.current
    val endpoints = state.serverEndpoints

    if (endpoints == null) {
        AppleCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.cast_no_lan),
                    style = MaterialTheme.typography.bodyMedium,
                    color = appleColors.secondaryLabel,
                )
                ApplePrimaryButton(
                    text = stringResource(R.string.cast_rescan),
                    onClick = onStartPcCast,
                    compact = true,
                )
            }
        }
        return
    }

    AppleCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(appleColors.blueTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = NextIcons.Computer,
                        contentDescription = null,
                        tint = appleColors.blue,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = state.activeMediaTitle.ifBlank { stringResource(R.string.cast_tab_pc) },
                    style = MaterialTheme.typography.titleMedium,
                    color = appleColors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = stringResource(R.string.cast_pc_hint),
                style = MaterialTheme.typography.bodySmall,
                color = appleColors.secondaryLabel,
            )

            UrlPreviewBox(
                label = stringResource(R.string.cast_pc_watch_url),
                url = endpoints.watchUrl,
            )

            UrlPreviewBox(
                label = stringResource(R.string.cast_pc_stream_url),
                url = endpoints.streamUrl,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ApplePrimaryButton(
                    text = stringResource(R.string.cast_copy_watch_url),
                    onClick = {
                        copyToClipboard(
                            context,
                            endpoints.watchUrl,
                        )
                    },
                    style = AppleButtonStyle.Blue,
                    compact = true,
                    leadingIcon = NextIcons.Copy,
                    modifier = Modifier.weight(1f),
                )
                ApplePrimaryButton(
                    text = stringResource(R.string.cast_copy_stream_url),
                    onClick = {
                        copyToClipboard(
                            context,
                            endpoints.streamUrl,
                        )
                    },
                    style = AppleButtonStyle.Neutral,
                    compact = true,
                    leadingIcon = NextIcons.Link,
                    modifier = Modifier.weight(1f),
                )
            }

            ApplePrimaryButton(
                text = stringResource(R.string.cast_stop_sharing),
                onClick = onStopSharing,
                style = AppleButtonStyle.Red,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun UrlPreviewBox(label: String, url: String) {
    val appleColors = AppleTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = appleColors.tertiaryLabel,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(appleColors.bg)
                .padding(
                    horizontal = 12.dp,
                    vertical = 9.dp,
                ),
        ) {
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                ),
                color = appleColors.label,
            )
        }
    }
}

@Composable
private fun DlnaRemotePanel(
    state: CastSessionState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onVolumeChange: (Int) -> Unit,
    onDisconnect: () -> Unit,
) {
    val appleColors = AppleTheme.colors
    val device = state.activeTvDevice ?: return
    val isPlaying = state.transportState == DlnaTransportState.PLAYING

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    val duration = state.durationMs.coerceAtLeast(1L)
    val sliderValue = if (isScrubbing) {
        scrubPosition
    } else {
        (state.positionMs.toFloat() / duration.toFloat()).coerceIn(
            0f,
            1f,
        )
    }

    AppleCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(
                    R.string.cast_connected_to,
                    device.friendlyName,
                ),
                style = MaterialTheme.typography.labelLarge,
                color = appleColors.blue,
            )
            Text(
                text = state.activeMediaTitle,
                style = MaterialTheme.typography.titleMedium,
                color = appleColors.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Column {
                Slider(
                    value = sliderValue,
                    onValueChange = {
                        isScrubbing = true
                        scrubPosition = it
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        onSeekTo((scrubPosition * duration).toLong())
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = appleColors.blue,
                        activeTrackColor = appleColors.blue,
                        inactiveTrackColor = appleColors.surfaceMuted,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val displayedPos = if (isScrubbing) {
                        (scrubPosition * duration).toLong()
                    } else {
                        state.positionMs
                    }
                    Text(
                        text = DlnaController.formatDlnaTime(displayedPos),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = appleColors.secondaryLabel,
                    )
                    Text(
                        text = DlnaController.formatDlnaTime(state.durationMs),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = appleColors.secondaryLabel,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ApplePrimaryButton(
                    text = "-15s",
                    onClick = { onSeekBy(-15_000L) },
                    style = AppleButtonStyle.Neutral,
                    compact = true,
                    modifier = Modifier.weight(1f),
                )
                ApplePrimaryButton(
                    text = if (isPlaying) {
                        stringResource(R.string.cast_pause)
                    } else {
                        stringResource(R.string.cast_play)
                    },
                    onClick = onTogglePlayPause,
                    style = AppleButtonStyle.Blue,
                    leadingIcon = if (isPlaying) NextIcons.Pause else NextIcons.Play,
                    modifier = Modifier.weight(1.4f),
                )
                ApplePrimaryButton(
                    text = "+15s",
                    onClick = { onSeekBy(15_000L) },
                    style = AppleButtonStyle.Neutral,
                    compact = true,
                    modifier = Modifier.weight(1f),
                )
            }

            if (device.renderingControlUrl != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = NextIcons.VolumeUp,
                        contentDescription = stringResource(R.string.cast_volume),
                        tint = appleColors.secondaryLabel,
                        modifier = Modifier.size(18.dp),
                    )
                    Slider(
                        value = state.volume / 100f,
                        onValueChange = { onVolumeChange((it * 100f).toInt()) },
                        colors = SliderDefaults.colors(
                            thumbColor = appleColors.blue,
                            activeTrackColor = appleColors.blue,
                            inactiveTrackColor = appleColors.surfaceMuted,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${state.volume}%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ).tabularNums(),
                        color = appleColors.secondaryLabel,
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            ApplePrimaryButton(
                text = stringResource(R.string.cast_disconnect),
                onClick = onDisconnect,
                style = AppleButtonStyle.Red,
                leadingIcon = NextIcons.Stop,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(
        ClipData.newPlainText(
            "Lumi Player Cast",
            text,
        ),
    )
    Toast.makeText(
        context,
        context.getString(R.string.cast_copied),
        Toast.LENGTH_SHORT,
    ).show()
}
