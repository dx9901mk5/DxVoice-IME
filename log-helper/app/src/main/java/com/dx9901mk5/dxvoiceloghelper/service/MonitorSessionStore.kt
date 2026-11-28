package com.dx9901mk5.dxvoiceloghelper.service

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class CaptureReport(
    val file: File,
    val fileUri: Uri,
    val fileName: String,
    val capturedAtMillis: Long,
    val sessionStartMillis: Long,
    val filteredLogLines: Int,
    val sizeBytes: Long,
    val internalSettingsFound: Boolean,
    val summaryPreview: String
)

data class MonitorSessionState(
    val isMonitoring: Boolean = false,
    val sessionStartMillis: Long = 0L,
    val isCapturing: Boolean = false,
    val lastReport: CaptureReport? = null,
    val lastError: String? = null
)

object MonitorSessionStore {
    private val _state = MutableStateFlow(MonitorSessionState())
    val state: StateFlow<MonitorSessionState> = _state.asStateFlow()

    fun markMonitoringStarted(startMillis: Long) {
        _state.value = _state.value.copy(
            isMonitoring = true,
            sessionStartMillis = startMillis,
            lastError = null
        )
    }

    fun markMonitoringStopped() {
        _state.value = _state.value.copy(isMonitoring = false)
    }

    fun markCapturing(capturing: Boolean) {
        _state.value = _state.value.copy(isCapturing = capturing, lastError = null)
    }

    fun setLastReport(report: CaptureReport) {
        _state.value = _state.value.copy(
            isCapturing = false,
            lastReport = report,
            lastError = null
        )
    }

    fun setLastError(message: String) {
        _state.value = _state.value.copy(
            isCapturing = false,
            lastError = message
        )
    }
}
