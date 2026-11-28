package io.github.nghorbani.ledbadge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nghorbani.ledbadge.usb.BadgeUsb
import io.github.nghorbani.ledbadge.usb.SendOptions
import io.github.nghorbani.ledbadge.usb.SendResult
import io.github.nghorbani.ledbadge.usb.SendTrace
import io.github.nghorbani.ledbadge.usb.UsbDiagnostics
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SendState {
    data object Idle : SendState
    data class Sending(val sent: Int, val total: Int) : SendState
    data class Sent(val blocks: Int, val viaSetReport: Boolean) : SendState
    data class Failed(val text: String) : SendState
}

data class DiagnosticsUiState(
    val report: String = "",
    val send: SendState = SendState.Idle,
    val options: SendOptions = SendOptions(),
    /** The last send's timeline, one line per step; empty before the first send. */
    val log: List<String> = emptyList(),
)

/** State of the first device test: the USB report, the send switches and one "send set A" action. */
class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    private val usb = BadgeUsb(application)
    private val versionName = application.packageManager
        .getPackageInfo(application.packageName, 0).versionName ?: "?"
    private val _state = MutableStateFlow(DiagnosticsUiState())
    val state: StateFlow<DiagnosticsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.update { it.copy(report = UsbDiagnostics.describe(usb, versionName)) }
    }

    fun setPause(on: Boolean) {
        _state.update { it.copy(options = it.options.copy(pauseMs = if (on) PAUSE_MS else 0)) }
    }

    fun setReadReplies(on: Boolean) {
        _state.update { it.copy(options = it.options.copy(readReplies = on)) }
    }

    /** Runs in the ViewModel's scope, so turning the phone does not cancel a transfer. */
    fun sendTestSet() {
        if (_state.value.send is SendState.Sending) return
        val trace = SendTrace(_state.value.options)
        _state.update { it.copy(send = SendState.Sending(0, 0), log = emptyList()) }
        viewModelScope.launch {
            val send = try {
                val buffer = getApplication<Application>().assets.open("diag/setA.bin").use { it.readBytes() }
                val result = usb.send(buffer, trace) { sent, total ->
                    _state.update { it.copy(send = SendState.Sending(sent, total)) }
                }
                when (result) {
                    is SendResult.Sent -> SendState.Sent(result.blocks, result.viaSetReport)
                    is SendResult.Error -> SendState.Failed(result.error.text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Anything unexpected ends as a failed send on screen, never as a crash.
                SendState.Failed("Sending stopped: ${e.javaClass.simpleName}. Plug the badge in again and send again.")
            }
            _state.update { it.copy(send = send, log = trace.lines()) }
            refresh()
        }
    }

    private companion object {
        /** The pause the reference Linux driver makes before each block. */
        const val PAUSE_MS = 100L
    }
}
