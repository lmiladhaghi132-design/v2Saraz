package com.v2ray.ang.ui.main

sealed class MainServiceEvent {
    data object StateRunning : MainServiceEvent()
    data object StateNotRunning : MainServiceEvent()
    data object StateStartSuccess : MainServiceEvent()
    data class StateStartFailure(val errorMessage: String) : MainServiceEvent()
    data object StateStopSuccess : MainServiceEvent()
    data class MeasureDelaySuccess(
        val requestId: Long,
        val content: String
    ) : MainServiceEvent()
    data class MeasureConfigSuccess(val guid: String) : MainServiceEvent()
    data class MeasureConfigNotify(val progress: String) : MainServiceEvent()
    data class MeasureConfigFinish(val finishedCount: String?) : MainServiceEvent()

    /** Cumulative proxy bytes for the current VPN session, since the connection started. */
    data class UsageUpdate(
        val totalDownloadBytes: Long,
        val totalUploadBytes: Long
    ) : MainServiceEvent()

    /** Full Auto status; null when Auto is not running. */
    data class AutoStatusUpdate(val status: com.v2ray.ang.core.auto.runtime.AutoStatusUi?) : MainServiceEvent()
}