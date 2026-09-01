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

    /**
     * Cumulative proxy bytes for the current VPN session, since the connection started.
     *
     * [activeAutoMemberLabel] rides along on the same 1s tick (see CoreServiceManager's
     * traffic monitor) since it's derived from the exact same per-tag stats read, at no
     * extra cost: the remarks of whichever Auto/SMART policy-group member most recently
     * carried real traffic, or null when not applicable (see MainUiState for details).
     */
    data class UsageUpdate(
        val totalDownloadBytes: Long,
        val totalUploadBytes: Long,
        val activeAutoMemberLabel: String? = null
    ) : MainServiceEvent()
}