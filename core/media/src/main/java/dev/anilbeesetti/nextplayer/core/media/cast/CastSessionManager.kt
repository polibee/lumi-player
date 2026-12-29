package dev.anilbeesetti.nextplayer.core.media.cast

import android.content.Context
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.media.network.datasource.NextDataSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * Coordinates the local HTTP streaming server, DLNA device discovery, TV remote control polling,
 * and PC browser/desktop casting sessions.
 */
@UnstableApi
@Single
class CastSessionManager(context: Context, dataSourceFactory: NextDataSourceFactory) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpServer = LocalMediaHttpServer(
        dataSourceFactory = dataSourceFactory,
        context = context,
    )
    private val discoveryClient = DlnaDiscoveryClient(context = context)
    private val dlnaController = DlnaController()

    private val stateInternal = MutableStateFlow(CastSessionState())
    val state: StateFlow<CastSessionState> = stateInternal.asStateFlow()

    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var pollJob: Job? = null
    private var volumeJob: Job? = null

    fun scanDevices() {
        scanJob?.cancel()
        scanJob = scope.launch {
            stateInternal.update {
                it.copy(
                    isScanning = true,
                    errorMessage = null,
                )
            }
            val devices = runCatching { discoveryClient.discover() }.getOrDefault(emptyList())
            stateInternal.update {
                it.copy(
                    isScanning = false,
                    discoveredDevices = devices,
                )
            }
        }
    }

    fun startPcCast(media: CastMediaItem) {
        scope.launch {
            runCatching {
                val endpoints = httpServer.start(media)
                stateInternal.update {
                    it.copy(
                        serverEndpoints = endpoints,
                        activeMediaTitle = media.title,
                        errorMessage = null,
                    )
                }
            }.onFailure { error ->
                stateInternal.update {
                    it.copy(errorMessage = error.message ?: "Unable to start LAN cast server")
                }
            }
        }
    }

    fun castToTv(
        device: DlnaDevice,
        media: CastMediaItem,
        initialPositionMs: Long = 0L,
        onConnected: () -> Unit = {},
    ) {
        connectJob?.cancel()
        connectJob = scope.launch {
            val hadExistingSession = stateInternal.value.isActive
            stateInternal.update {
                it.copy(
                    isConnectingToTv = true,
                    errorMessage = null,
                )
            }
            val result = runCatching {
                val endpoints = httpServer.start(media)
                dlnaController.setAvTransportUri(
                    device = device,
                    streamUrl = endpoints.streamUrl,
                    title = media.title,
                    mimeType = endpoints.mimeType,
                ).getOrThrow()
                dlnaController.play(device).getOrThrow()
                if (initialPositionMs > 3_000L) {
                    delay(600L)
                    dlnaController.seek(
                        device,
                        initialPositionMs,
                    )
                }
                val initialVolume = dlnaController.getVolume(device).getOrDefault(50)
                endpoints to initialVolume
            }

            result.fold(
                onSuccess = { (endpoints, initialVolume) ->
                    stateInternal.update {
                        it.copy(
                            serverEndpoints = endpoints,
                            activeMediaTitle = media.title,
                            activeTvDevice = device,
                            isConnectingToTv = false,
                            transportState = DlnaTransportState.PLAYING,
                            positionMs = initialPositionMs,
                            volume = initialVolume,
                            errorMessage = null,
                        )
                    }
                    startTvPolling(device)
                    withContext(Dispatchers.Main) {
                        onConnected()
                    }
                },
                onFailure = { error ->
                    if (!hadExistingSession && stateInternal.value.activeTvDevice == null) {
                        httpServer.stop()
                    }
                    stateInternal.update {
                        it.copy(
                            isConnectingToTv = false,
                            errorMessage =
                                error.message ?: "Failed to cast to ${device.friendlyName}",
                        )
                    }
                },
            )
        }
    }

    fun togglePlayPause() {
        val device = stateInternal.value.activeTvDevice ?: return
        val currentlyPlaying = stateInternal.value.transportState == DlnaTransportState.PLAYING
        scope.launch {
            val result = if (currentlyPlaying) {
                dlnaController.pause(device)
            } else {
                dlnaController.play(device)
            }
            if (result.isSuccess) {
                stateInternal.update {
                    it.copy(
                        transportState = if (currentlyPlaying) {
                            DlnaTransportState.PAUSED
                        } else {
                            DlnaTransportState.PLAYING
                        },
                    )
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val device = stateInternal.value.activeTvDevice ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        stateInternal.update { it.copy(positionMs = clamped) }
        scope.launch {
            dlnaController.seek(
                device,
                clamped,
            )
        }
    }

    fun seekBy(deltaMs: Long) {
        val current = stateInternal.value
        val target = (current.positionMs + deltaMs).coerceIn(
            minimumValue = 0L,
            maximumValue = current.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE,
        )
        seekTo(target)
    }

    fun setVolume(volume: Int) {
        val device = stateInternal.value.activeTvDevice ?: return
        val clamped = volume.coerceIn(
            0,
            100,
        )
        stateInternal.update { it.copy(volume = clamped) }
        volumeJob?.cancel()
        volumeJob = scope.launch {
            delay(120L)
            dlnaController.setVolume(
                device,
                clamped,
            )
        }
    }

    /**
     * Stops active TV/PC cast and returns the last known TV playback position (in ms) so the
     * phone's local player can seamlessly resume playback.
     */
    fun disconnect(): Long? {
        val lastTvPosition = if (stateInternal.value.activeTvDevice != null) {
            stateInternal.value.positionMs.takeIf { it > 0L }
        } else {
            null
        }
        val device = stateInternal.value.activeTvDevice
        connectJob?.cancel()
        connectJob = null
        volumeJob?.cancel()
        volumeJob = null
        pollJob?.cancel()
        pollJob = null
        httpServer.stop()
        stateInternal.update {
            it.copy(
                serverEndpoints = null,
                activeMediaTitle = "",
                activeTvDevice = null,
                isConnectingToTv = false,
                transportState = DlnaTransportState.STOPPED,
                positionMs = 0L,
                durationMs = 0L,
                errorMessage = null,
            )
        }
        if (device != null) {
            scope.launch {
                dlnaController.stop(device)
            }
        }
        return lastTvPosition
    }

    private fun startTvPolling(device: DlnaDevice) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && stateInternal.value.activeTvDevice?.udn == device.udn) {
                delay(1_000L)
                val posInfo = dlnaController.getPositionInfo(device).getOrNull()
                val transport = dlnaController.getTransportState(device).getOrNull()
                stateInternal.update { current ->
                    if (current.activeTvDevice?.udn != device.udn) return@update current
                    current.copy(
                        positionMs = posInfo?.positionMs ?: current.positionMs,
                        durationMs = posInfo?.durationMs?.takeIf { it > 0L } ?: current.durationMs,
                        transportState = transport ?: current.transportState,
                    )
                }
            }
        }
    }
}
