package dev.anilbeesetti.nextplayer.feature.player.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import dev.anilbeesetti.nextplayer.core.data.subtitle.AiSubtitleCache
import dev.anilbeesetti.nextplayer.core.data.subtitle.AiSubtitlePipeline
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleStage
import dev.anilbeesetti.nextplayer.core.model.AiSubtitleTaskState
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.NextOutlinedTextField
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme
import dev.anilbeesetti.nextplayer.feature.player.extensions.getName
import dev.anilbeesetti.nextplayer.feature.player.service.addSubtitleTrack
import dev.anilbeesetti.nextplayer.feature.player.state.SubtitleOptionsEvent
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSubtitleOptionsState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberTracksState
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(UnstableApi::class)
@Composable
fun BoxScope.SubtitleSelectorView(
    modifier: Modifier = Modifier,
    show: Boolean,
    player: Player,
    onSelectSubtitleClick: () -> Unit,
    onEvent: (SubtitleOptionsEvent) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    val aiPipeline = if (isPreview) null else koinInject<AiSubtitlePipeline>()
    val aiSubtitleCache = if (isPreview) null else koinInject<AiSubtitleCache>()
    val coroutineScope = rememberCoroutineScope()
    val aiState by if (aiPipeline != null) {
        aiPipeline.state.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(AiSubtitleTaskState()) }
    }
    val currentVideoUriStr = (
        player.currentMediaItem?.localConfiguration?.uri?.toString()
            ?: player.currentMediaItem?.mediaId
        ).orEmpty()
    val currentVideoTitle = player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
    var hasSavedAiSubtitle by remember(currentVideoUriStr) { mutableStateOf(false) }
    var appliedOffsetMs by remember(currentVideoUriStr) { mutableLongStateOf(0L) }

    LaunchedEffect(
        show,
        currentVideoUriStr,
        aiState.stage,
    ) {
        if (show && aiSubtitleCache != null && currentVideoUriStr.isNotBlank()) {
            hasSavedAiSubtitle = aiSubtitleCache.findLatestForVideo(currentVideoUriStr) != null
        }
    }

    val exportAiSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip"),
    ) { destUri ->
        if (destUri != null && aiSubtitleCache != null && currentVideoUriStr.isNotBlank()) {
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val savedFile = aiSubtitleCache.findLatestForVideo(currentVideoUriStr)
                            ?: error("No saved AI subtitle")
                        val bytes = savedFile.readBytes()
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            out.write(bytes)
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
    val translateSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { subtitleUri ->
        if (subtitleUri != null && aiPipeline != null) {
            val currentItem = player.currentMediaItem
            val videoUriStr = (
                currentItem?.localConfiguration?.uri?.toString()
                    ?: currentItem?.mediaId
                ).orEmpty()
            val videoTitle = currentItem?.mediaMetadata?.title?.toString().orEmpty()
            aiPipeline.translateExternalSubtitle(
                subtitleUri = subtitleUri,
                videoUri = videoUriStr,
                videoTitle = videoTitle,
            ) { outUri ->
                (player as? MediaController)?.addSubtitleTrack(outUri)
                Toast.makeText(
                    context,
                    context.getString(R.string.ai_stage_done),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val subtitleTracksState = rememberTracksState(
        player = player,
        C.TRACK_TYPE_TEXT,
    )
    val subtitleOptionsState = rememberSubtitleOptionsState(
        player = player,
        onEvent = onEvent,
    )

    OverlayView(
        modifier = modifier,
        show = show,
        title = stringResource(R.string.select_subtitle_track),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(state = rememberScrollState())
                .padding(bottom = 24.dp)
                .padding(horizontal = 24.dp)
                .selectableGroup(),
        ) {
            subtitleTracksState.tracks.forEachIndexed { index, track ->
                RadioButtonRow(
                    selected = track.isSelected,
                    text = track.mediaTrackGroup.getName(
                        C.TRACK_TYPE_TEXT,
                        index = index,
                    ),
                    onClick = {
                        subtitleTracksState.switchTrack(index = index)
                        onDismiss()
                    },
                )
            }
            RadioButtonRow(
                selected = subtitleTracksState.tracks.none { it.isSelected },
                text = stringResource(R.string.disable),
                onClick = {
                    subtitleTracksState.switchTrack(index = -1)
                    onDismiss()
                },
            )
            Spacer(modifier = Modifier.size(16.dp))
            FilledTonalButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onSelectSubtitleClick()
                    onDismiss()
                },
            ) { Text(text = stringResource(R.string.open_subtitle)) }
            if (aiPipeline != null) {
                Spacer(modifier = Modifier.size(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        modifier = Modifier.weight(1f),
                        enabled = !aiState.isRunning,
                        onClick = {
                            coroutineScope.launch {
                                val cachedFile = if (
                                    aiSubtitleCache != null && currentVideoUriStr.isNotBlank()
                                ) {
                                    aiSubtitleCache.findLatestForVideo(currentVideoUriStr)
                                } else {
                                    null
                                }
                                val autoUri = cachedFile?.let { android.net.Uri.fromFile(it) }
                                    ?: player.currentMediaItem
                                        ?.localConfiguration
                                        ?.subtitleConfigurations
                                        ?.lastOrNull { cfg ->
                                            val s = cfg.uri.scheme?.lowercase()
                                            s == "file" || s == "content"
                                        }
                                        ?.uri
                                if (autoUri != null) {
                                    aiPipeline.translateExternalSubtitle(
                                        subtitleUri = autoUri,
                                        videoUri = currentVideoUriStr,
                                        videoTitle = currentVideoTitle,
                                    ) { outUri ->
                                        (player as? MediaController)?.addSubtitleTrack(outUri)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.ai_stage_done),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                } else {
                                    translateSubtitleLauncher.launch(
                                        arrayOf(
                                            "application/x-subrip",
                                            "text/vtt",
                                            "text/plain",
                                            "*/*",
                                        ),
                                    )
                                }
                            }
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.ai_action_translate_subtitle),
                            maxLines = 1,
                        )
                    }
                    FilledTonalButton(
                        modifier = Modifier.weight(1f),
                        enabled = !aiState.isRunning,
                        onClick = {
                            val currentItem = player.currentMediaItem
                            val videoUri = currentItem?.localConfiguration?.uri
                                ?: currentItem?.mediaId
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { android.net.Uri.parse(it) }
                                ?: return@FilledTonalButton
                            val videoTitle = currentItem?.mediaMetadata?.title?.toString().orEmpty()
                            aiPipeline.generateSubtitlesFromVideo(
                                videoUri = videoUri,
                                videoTitle = videoTitle,
                            ) { outUri ->
                                (player as? MediaController)?.addSubtitleTrack(outUri)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.ai_stage_done),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.ai_action_generate_subtitle),
                            maxLines = 1,
                        )
                    }
                }
                val hasAttachedLocalSubtitle = player.currentMediaItem
                    ?.localConfiguration
                    ?.subtitleConfigurations
                    ?.any { cfg ->
                        val s = cfg.uri.scheme?.lowercase()
                        s == "file" || s == "content"
                    } == true
                if ((hasSavedAiSubtitle || hasAttachedLocalSubtitle) && !aiState.isRunning) {
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            translateSubtitleLauncher.launch(
                                arrayOf(
                                    "application/x-subrip",
                                    "text/vtt",
                                    "text/plain",
                                    "*/*",
                                ),
                            )
                        },
                    ) {
                        Text(
                            text = stringResource(
                                R.string.ai_action_pick_other_subtitle_translate,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                if (hasSavedAiSubtitle && aiSubtitleCache != null && !aiState.isRunning) {
                    Spacer(modifier = Modifier.size(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${stringResource(R.string.ai_subtitle_timing_offset)}: ${
                                String.format(
                                    java.util.Locale.US,
                                    "%+.1fs",
                                    appliedOffsetMs / 1000.0,
                                )
                            }",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                coroutineScope.launch {
                                    val updated = aiSubtitleCache.shiftLatestForVideo(
                                        videoUri = currentVideoUriStr,
                                        deltaMs = -500L,
                                    )
                                    if (updated != null) {
                                        appliedOffsetMs -= 500L
                                        (player as? MediaController)?.addSubtitleTrack(
                                            android.net.Uri.fromFile(updated),
                                        )
                                    }
                                }
                            },
                        ) { Text("-0.5s") }
                        TextButton(
                            onClick = {
                                coroutineScope.launch {
                                    val updated = aiSubtitleCache.shiftLatestForVideo(
                                        videoUri = currentVideoUriStr,
                                        deltaMs = 500L,
                                    )
                                    if (updated != null) {
                                        appliedOffsetMs += 500L
                                        (player as? MediaController)?.addSubtitleTrack(
                                            android.net.Uri.fromFile(updated),
                                        )
                                    }
                                }
                            },
                        ) { Text("+0.5s") }
                        TextButton(
                            onClick = {
                                val baseName = currentVideoTitle
                                    .substringBeforeLast('.')
                                    .replace(
                                        Regex("""[\\/:*?"<>|]"""),
                                        "_",
                                    )
                                    .ifBlank { "ai_subtitle" }
                                exportAiSubtitleLauncher.launch("$baseName.srt")
                            },
                        ) { Text(stringResource(R.string.ai_export_subtitle)) }
                    }
                }
                if (aiState.isRunning) {
                    Spacer(modifier = Modifier.size(8.dp))
                    val stageLabel = when (aiState.stage) {
                        AiSubtitleStage.EXTRACTING_AUDIO -> stringResource(
                            R.string.ai_stage_extracting,
                            aiState.currentStep,
                            aiState.totalSteps.coerceAtLeast(1),
                        )

                        AiSubtitleStage.TRANSCRIBING -> stringResource(
                            R.string.ai_stage_transcribing,
                            aiState.currentStep,
                            aiState.totalSteps.coerceAtLeast(1),
                        )

                        AiSubtitleStage.TRANSLATING -> stringResource(
                            R.string.ai_stage_translating,
                            aiState.currentStep,
                            aiState.totalSteps.coerceAtLeast(1),
                        )

                        else -> ""
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stageLabel,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { aiPipeline.cancel() }) {
                            Text(text = stringResource(R.string.cancel))
                        }
                    }
                    val fraction = aiState.progressFraction
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                } else if (aiState.stage == AiSubtitleStage.ERROR &&
                    !aiState.errorMessage.isNullOrBlank()
                ) {
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = aiState.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = AppleTheme.colors.red,
                    )
                }
            }
            Spacer(modifier = Modifier.size(16.dp))
            DelayInput(
                value = subtitleOptionsState.delayMilliseconds,
                onValueChange = { subtitleOptionsState.setDelay(delayMillis = it) },
            )
            Spacer(modifier = Modifier.size(16.dp))
            SpeedInput(
                value = subtitleOptionsState.speedMultiplier,
                onValueChange = { subtitleOptionsState.setSpeed(speed = it) },
            )
        }
    }
}

@Composable
private fun DelayInput(value: Long, onValueChange: (Long) -> Unit) {
    var valueString by remember {
        mutableStateOf(value = if (value == 0L) "0" else "%.2f".format(value / 1000.0))
    }

    LaunchedEffect(key1 = value) {
        val currentValue = valueString.toDoubleOrNull() ?: 0.0
        if (currentValue == (value / 1000.0)) return@LaunchedEffect
        valueString = if (value == 0L) "0" else "%.2f".format(value / 1000.0)
    }

    NumberChooserInput(
        title = stringResource(R.string.delay),
        value = valueString,
        suffix = { Text(text = "sec") },
        onValueChange = { newValue ->
            if (newValue.isBlank()) {
                valueString = ""
                onValueChange(0)
                return@NumberChooserInput
            }

            val cleanedValue = newValue.trimStart()

            if (cleanedValue == "-" || cleanedValue == ".") {
                valueString = cleanedValue
                return@NumberChooserInput
            }

            val decimalPattern = "^-?\\d*\\.?\\d{0,2}$".toRegex()
            if (!cleanedValue.matches(regex = decimalPattern)) {
                return@NumberChooserInput
            }

            valueString = cleanedValue

            runCatching {
                val doubleValue = cleanedValue.toDoubleOrNull() ?: 0.0
                val milliseconds = (doubleValue * 1000).roundToLong()
                onValueChange(milliseconds)
            }
        },
        onIncrement = { onValueChange(value + 100) },
        onDecrement = { onValueChange(value - 100) },
    )
}

@Composable
private fun SpeedInput(value: Float, onValueChange: (Float) -> Unit) {
    var valueString by remember {
        mutableStateOf(value = if (value == 1f) "1" else "%.2f".format(value))
    }

    LaunchedEffect(key1 = value) {
        val currentValue = valueString.toFloatOrNull() ?: 0.0
        if (currentValue == value) return@LaunchedEffect
        valueString = if (value == 1f) "1" else "%.2f".format(value)
    }

    NumberChooserInput(
        title = stringResource(R.string.speed),
        value = valueString,
        suffix = { Text(text = "x") },
        onValueChange = { newValue ->
            if (newValue.isBlank()) {
                valueString = ""
                onValueChange(1f)
                return@NumberChooserInput
            }

            val cleanedValue = newValue.trimStart()

            if (cleanedValue == ".") {
                valueString = cleanedValue
                return@NumberChooserInput
            }

            val decimalPattern = "^\\d*\\.?\\d{0,2}$".toRegex()
            if (!cleanedValue.matches(regex = decimalPattern)) {
                return@NumberChooserInput
            }

            valueString = cleanedValue

            runCatching {
                val floatValue = cleanedValue.toFloatOrNull() ?: 1f
                onValueChange(floatValue)
            }
        },
        onIncrement = { onValueChange(value + 0.1f) },
        onDecrement = { onValueChange(value - 0.1f) },
    )
}

@Composable
private fun NumberChooserInput(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    onIncrement: () -> Unit = {},
    onDecrement: () -> Unit = {},
    suffix: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FilledTonalIconButton(
            onClick = {},
            modifier = Modifier.repeatingClickable(onClick = onDecrement),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_remove),
                contentDescription = null,
            )
        }
        NextOutlinedTextField(
            label = { Text(text = title) },
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(weight = 1f),
            suffix = suffix,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
            ),
        )
        FilledTonalIconButton(
            onClick = {},
            modifier = Modifier.repeatingClickable(onClick = onIncrement),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = null,
            )
        }
    }
}

private fun Modifier.repeatingClickable(
    enabled: Boolean = true,
    maxDelayMillis: Long = 200,
    minDelayMillis: Long = 5,
    delayDecayFactor: Float = .20f,
    onClick: () -> Unit,
): Modifier = composed {
    val updatedOnClick by rememberUpdatedState(newValue = onClick)

    this.pointerInput(key1 = enabled) {
        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val heldButtonJob = launch {
                    var currentDelayMillis = maxDelayMillis
                    while (enabled && down.pressed) {
                        updatedOnClick()
                        delay(timeMillis = currentDelayMillis)
                        val nextMillis =
                            currentDelayMillis - (currentDelayMillis * delayDecayFactor)
                        currentDelayMillis =
                            nextMillis.toLong().coerceAtLeast(minimumValue = minDelayMillis)
                    }
                }
                waitForUpOrCancellation()
                heldButtonJob.cancel()
            }
        }
    }
}
