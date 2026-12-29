package dev.anilbeesetti.nextplayer.feature.player

import android.net.Uri
import android.view.Display.HdrCapabilities
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import dev.anilbeesetti.nextplayer.core.data.subtitle.AiSubtitleCache
import dev.anilbeesetti.nextplayer.core.media.cast.CastMediaItem
import dev.anilbeesetti.nextplayer.core.media.cast.CastSessionManager
import dev.anilbeesetti.nextplayer.core.media.cast.CastSessionState
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.player.model.playbackDynamicRangeLabel
import dev.anilbeesetti.nextplayer.feature.player.service.addSubtitleTrack
import dev.anilbeesetti.nextplayer.feature.player.state.ControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.PlayerOrientationEffect
import dev.anilbeesetti.nextplayer.feature.player.state.rememberBrightnessState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberCuesState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberDisplayHdrTypes
import dev.anilbeesetti.nextplayer.feature.player.state.rememberErrorState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberPictureInPictureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSeekGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSubtitlePositionState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberTapGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVideoZoomAndContentScaleState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVolumeAndBrightnessGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVolumeState
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerErrorDialogs
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerGestures
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerVerticalGestureIndicators
import dev.anilbeesetti.nextplayer.feature.player.ui.SubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.ui.cast.CastBottomSheet
import dev.anilbeesetti.nextplayer.feature.player.ui.preview.rememberPreviewPlayer
import dev.anilbeesetti.nextplayer.feature.player.utils.PlayerApi
import kotlin.time.Duration.Companion.seconds
import org.koin.compose.koinInject

val LocalControlsVisibilityState = compositionLocalOf<ControlsVisibilityState?> { null }
val LocalUseMaterialYouControls = compositionLocalOf { false }

@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerScreen(viewModel: PlayerViewModel, player: Player?, api: PlayerApi? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MediaPlayerContent(
        player = player,
        state = state,
        onAction = viewModel::onAction,
        api = api,
    )
}

@OptIn(UnstableApi::class)
@Composable
internal fun MediaPlayerContent(
    player: Player?,
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    api: PlayerApi? = null,
) {
    val playerPreferences = state.playerPreferences
    val isPreview = LocalInspectionMode.current
    // Layout previews have neither a PlayerActivity nor a live video/audio session.
    val volumeState = if (!isPreview) {
        rememberVolumeState(
            player = player,
            showVolumePanelIfHeadsetIsOn = playerPreferences.showSystemVolumePanel,
        )
    } else {
        null
    }
    if (player == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val context = LocalContext.current
    val aiSubtitleCache = if (isPreview) null else koinInject<AiSubtitleCache>()
    val castSessionManager = if (isPreview) null else koinInject<CastSessionManager>()
    var activeVideoUri by remember(player) {
        mutableStateOf(
            player.currentMediaItem?.let { item ->
                item.localConfiguration?.uri?.toString() ?: item.mediaId
            }.orEmpty(),
        )
    }
    val autoLoadedSubtitleVideos = remember { mutableSetOf<String>() }

    if (aiSubtitleCache != null) {
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    activeVideoUri = mediaItem?.let { item ->
                        item.localConfiguration?.uri?.toString() ?: item.mediaId
                    }.orEmpty()
                }
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        }
        LaunchedEffect(
            activeVideoUri,
            player,
        ) {
            val uriStr = activeVideoUri
            if (uriStr.isBlank() || uriStr in autoLoadedSubtitleVideos) return@LaunchedEffect
            val savedFile = aiSubtitleCache.findLatestForVideo(uriStr) ?: return@LaunchedEffect
            val savedUri = Uri.fromFile(savedFile)
            val alreadyAttached = player.currentMediaItem
                ?.localConfiguration
                ?.subtitleConfigurations
                ?.any { it.uri == savedUri || it.id == savedUri.toString() } == true
            autoLoadedSubtitleVideos.add(uriStr)
            if (!alreadyAttached) {
                (player as? MediaController)?.addSubtitleTrack(savedUri)
            }
        }
    }
    val castState by if (castSessionManager != null) {
        castSessionManager.state.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(CastSessionState()) }
    }
    var showCastSheet by rememberSaveable { mutableStateOf(false) }

    if (castSessionManager != null) {
        DisposableEffect(castSessionManager) {
            onDispose {
                val isRotating =
                    (context as? android.app.Activity)?.isChangingConfigurations == true
                if (!isRotating) {
                    castSessionManager.disconnect()
                }
            }
        }
    }

    val displayHdrTypes = rememberDisplayHdrTypes()
    val videoDynamicRange = state.decoderServiceState.videoDynamicRange
        .takeIf { api?.videoVisible != false }
    val supportsCurrentHdr = videoDynamicRange?.isSupportedHdr(displayHdrTypes) == true
    val canToggleHdr = supportsCurrentHdr && state.decoderServiceState.canToggleHdr
    val dynamicRangeLabelRes = videoDynamicRange?.playbackDynamicRangeLabel(
        outputRange = state.decoderServiceState.outputDynamicRange,
        displayHdrTypes = displayHdrTypes,
    )

    val controlsVisibilityState = rememberControlsVisibilityState(
        player = player,
        hideAfter = playerPreferences.controllerAutoHideTimeout.seconds,
    )
    val tapGestureState = rememberTapGestureState(
        player = player,
        doubleTapGesture = playerPreferences.doubleTapGesture,
        seekIncrementMillis = playerPreferences.seekIncrement.seconds.inWholeMilliseconds,
        useLongPressGesture = playerPreferences.useLongPressControls,
        longPressSpeed = playerPreferences.longPressControlsSpeed,
    )
    val seekGestureState = rememberSeekGestureState(
        player = player,
        sensitivity = playerPreferences.seekSensitivity,
        enableSeekGesture = playerPreferences.useSeekControls,
    )
    val pictureInPictureState = if (!isPreview) {
        rememberPictureInPictureState(
            player = player,
            autoEnter = playerPreferences.autoPip,
        )
    } else {
        null
    }
    val videoZoomAndContentScaleState = rememberVideoZoomAndContentScaleState(
        player = player,
        initialContentScale = api?.videoContentScale ?: playerPreferences.playerVideoZoom,
        enableZoomGesture = playerPreferences.useZoomControls,
        enablePanGesture = playerPreferences.enablePanGesture,
        onEvent = { onAction(PlayerAction.OnVideoZoomEvent(event = it)) },
    )
    val brightnessState = if (!isPreview) rememberBrightnessState() else null
    val volumeAndBrightnessGestureState = if (volumeState != null && brightnessState != null) {
        rememberVolumeAndBrightnessGestureState(
            volumeState = volumeState,
            brightnessState = brightnessState,
            enableVolumeGesture = playerPreferences.enableVolumeSwipeGesture,
            enableBrightnessGesture = playerPreferences.enableBrightnessSwipeGesture,
            volumeGestureSensitivity = playerPreferences.volumeGestureSensitivity,
            brightnessGestureSensitivity = playerPreferences.brightnessGestureSensitivity,
        )
    } else {
        null
    }
    if (!isPreview) {
        PlayerOrientationEffect(
            player = player,
            screenOrientation = playerPreferences.playerScreenOrientation,
            orientationOverride = api?.orientation,
        )
    }
    val errorState = rememberErrorState(player = player)
    val cuesState = rememberCuesState(player = player)
    val subtitlePositionState = rememberSubtitlePositionState(
        savedOffsetY = playerPreferences.subtitleOffsetY,
        onPositionSaved = { onAction(PlayerAction.UpdateSubtitleOffset(it)) },
    )
    val hapticFeedback = LocalHapticFeedback.current
    var wasDraggingSubtitle by remember { mutableStateOf(false) }
    LaunchedEffect(subtitlePositionState.isDragging) {
        if (subtitlePositionState.isDragging) {
            wasDraggingSubtitle = true
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            controlsVisibilityState.hideControls()
        } else if (wasDraggingSubtitle) {
            wasDraggingSubtitle = false
            controlsVisibilityState.showControls()
        }
    }

    LaunchedEffect(pictureInPictureState?.isInPictureInPictureMode) {
        if (pictureInPictureState?.isInPictureInPictureMode == true) {
            controlsVisibilityState.hideControls()
        }
    }
    LaunchedEffect(tapGestureState.isLongPressGestureInAction) {
        if (tapGestureState.isLongPressGestureInAction) controlsVisibilityState.hideControls()
    }
    if (brightnessState != null) {
        LifecycleEventEffect(Lifecycle.Event.ON_START) {
            if (playerPreferences.rememberPlayerBrightness) {
                brightnessState.setBrightness(playerPreferences.playerBrightness)
            }
        }
        LaunchedEffect(brightnessState.currentBrightness) {
            if (playerPreferences.rememberPlayerBrightness) {
                onAction(PlayerAction.UpdatePlayerBrightness(brightnessState.currentBrightness))
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (pictureInPictureState != null) {
            PlayerContentFrame(
                player = player,
                pictureInPictureState = pictureInPictureState,
                videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                videoVisible = api?.videoVisible ?: true,
                displayAspectRatio = api?.displayAspectRatio,
                cuesState = cuesState,
                subtitlePositionState = subtitlePositionState,
                subtitleConfiguration = SubtitleConfiguration(
                    useSystemCaptionStyle = playerPreferences.useSystemCaptionStyle,
                    showBackground = playerPreferences.subtitleBackground,
                    font = playerPreferences.subtitleFont,
                    textSize = playerPreferences.subtitleTextSize,
                    textBold = playerPreferences.subtitleTextBold,
                    applyEmbeddedStyles = playerPreferences.applyEmbeddedStyles,
                    useMaterialYouControls = playerPreferences.useMaterialYouControls,
                    controlsVisible = controlsVisibilityState.controlsVisible &&
                        !controlsVisibilityState.controlsLocked,
                ),
            )
            if (volumeAndBrightnessGestureState != null) {
                PlayerGestures(
                    controlsVisibilityState = controlsVisibilityState,
                    tapGestureState = tapGestureState,
                    pictureInPictureState = pictureInPictureState,
                    seekGestureState = seekGestureState,
                    videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                    volumeAndBrightnessGestureState = volumeAndBrightnessGestureState,
                    subtitlePositionState = subtitlePositionState,
                    hasSubtitles = cuesState.currentCues?.cues?.isNotEmpty() == true,
                    canRepositionSubtitles = cuesState.canReposition,
                )
            }
        }
        MediaPlayerControls(
            player = player,
            state = state,
            onAction = onAction,
            controlsVisibilityState = controlsVisibilityState,
            tapGestureState = tapGestureState,
            seekGestureState = seekGestureState,
            videoZoomAndContentScaleState = videoZoomAndContentScaleState,
            dpadUpDown = api?.dpadUpDown,
            dynamicRangeLabelRes = dynamicRangeLabelRes,
            onHdrEnabledChange = if (canToggleHdr) {
                { enabled -> onAction(PlayerAction.SetHdrEnabled(enabled)) }
            } else {
                null
            },
            canConvertDolbyVision = HdrCapabilities.HDR_TYPE_HDR10_PLUS in displayHdrTypes &&
                HdrCapabilities.HDR_TYPE_DOLBY_VISION !in displayHdrTypes,
            isInPictureInPicture = pictureInPictureState?.isInPictureInPictureMode == true,
            isPipSupported = pictureInPictureState?.isPipSupported == true,
            isCasting = castState.isActive,
            onCastClick = if (castSessionManager != null) {
                {
                    controlsVisibilityState.hideControls()
                    showCastSheet = true
                }
            } else {
                null
            },
            onPictureInPictureClick = {
                pictureInPictureState?.let {
                    if (!it.hasPipPermission) {
                        Toast.makeText(
                            context,
                            R.string.enable_pip_from_settings,
                            Toast.LENGTH_SHORT,
                        ).show()
                        it.openPictureInPictureSettings()
                    } else {
                        it.enterPictureInPictureMode()
                    }
                }
            },
        )
        if (volumeAndBrightnessGestureState != null && volumeState != null &&
            brightnessState != null
        ) {
            PlayerVerticalGestureIndicators(
                activeGesture = volumeAndBrightnessGestureState.activeGesture,
                volumePercentage = volumeState.volumePercentage,
                maxVolumePercentage = volumeState.maxVolumePercentage,
                brightnessPercentage = brightnessState.brightnessPercentage,
                useMaterialYouControls = playerPreferences.useMaterialYouControls,
            )
        }
    }

    if (showCastSheet && castSessionManager != null) {
        val currentItem = player.currentMediaItem
        val currentUri = currentItem?.localConfiguration?.uri
        val currentTitle = state.renamedVideoTitles[currentUri]
            ?: currentItem?.mediaMetadata?.title?.toString()
            ?: currentUri?.lastPathSegment
            ?: "Lumi Player Video"
        val currentMime = currentItem?.localConfiguration?.mimeType

        CastBottomSheet(
            state = castState,
            onDismiss = { showCastSheet = false },
            onRescanTv = { castSessionManager.scanDevices() },
            onSelectTvDevice = { device ->
                val uri = currentUri ?: return@CastBottomSheet
                castSessionManager.castToTv(
                    device = device,
                    media = CastMediaItem(
                        uri = uri,
                        title = currentTitle,
                        mimeType = currentMime,
                    ),
                    initialPositionMs = player.currentPosition,
                    onConnected = { player.pause() },
                )
            },
            onStartPcCast = {
                val uri = currentUri ?: return@CastBottomSheet
                castSessionManager.startPcCast(
                    CastMediaItem(
                        uri = uri,
                        title = currentTitle,
                        mimeType = currentMime,
                    ),
                )
            },
            onTogglePlayPause = { castSessionManager.togglePlayPause() },
            onSeekTo = { castSessionManager.seekTo(it) },
            onSeekBy = { castSessionManager.seekBy(it) },
            onVolumeChange = { castSessionManager.setVolume(it) },
            onDisconnect = {
                val resumePosition = castSessionManager.disconnect()
                if (resumePosition != null && resumePosition > 0L) {
                    player.seekTo(resumePosition)
                    player.play()
                }
            },
        )
    }

    if (api?.suppressErrorMessage != true) {
        PlayerErrorDialogs(
            decoderRecoveryState = state.decoderServiceState.recoveryState,
            playbackError = errorState.playbackError,
            hasNextMediaItem = player.hasNextMediaItem(),
            onTryDecoderFallback = { onAction(PlayerAction.TryDecoderFallback) },
            onPlayNextVideo = {
                errorState.dismiss()
                player.seekToNext()
                player.play()
            },
            onExit = {
                errorState.dismiss()
                onAction(PlayerAction.NavigateUp)
            },
        )
    }
}

@OptIn(UnstableApi::class)
@Preview(
    name = "Landscape",
    widthDp = 960,
    heightDp = 540,
)
@Preview(
    name = "Portrait",
    widthDp = 540,
    heightDp = 960,
)
@Composable
private fun MediaPlayerContentPreview() {
    NextPlayerTheme(darkTheme = true) {
        MediaPlayerContent(
            player = rememberPreviewPlayer(),
            state = PlayerUiState(),
            onAction = {},
        )
    }
}
