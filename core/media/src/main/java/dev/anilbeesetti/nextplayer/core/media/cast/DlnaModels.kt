package dev.anilbeesetti.nextplayer.core.media.cast

data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val manufacturer: String,
    val locationUrl: String,
    val avTransportControlUrl: String,
    val renderingControlUrl: String? = null,
)

enum class DlnaTransportState {
    PLAYING,
    PAUSED,
    STOPPED,
    TRANSITIONING,
    UNKNOWN,
}

data class DlnaPositionInfo(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)

data class CastSessionState(
    val isScanning: Boolean = false,
    val discoveredDevices: List<DlnaDevice> = emptyList(),
    val serverEndpoints: CastServerEndpoints? = null,
    val activeMediaTitle: String = "",
    val activeTvDevice: DlnaDevice? = null,
    val isConnectingToTv: Boolean = false,
    val transportState: DlnaTransportState = DlnaTransportState.UNKNOWN,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Int = 50,
    val errorMessage: String? = null,
) {
    val isCastingToTv: Boolean get() = activeTvDevice != null
    val isPcSharingActive: Boolean get() = serverEndpoints != null && activeTvDevice == null
    val isActive: Boolean get() = serverEndpoints != null || activeTvDevice != null
}
