package io.github.nghorbani.ledbadge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nghorbani.ledbadge.usb.BadgeUsb
import io.github.nghorbani.ledbadge.usb.SendResult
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
)

/** State of the first device test: the USB report and one "send set A" action. */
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

    /** Runs in the ViewModel's scope, so turning the phone does not cancel a transfer. */
    fun sendTestSet() {
        if (_state.value.send is SendState.Sending) return
        _state.update { it.copy(send = SendState.Sending(0, 0)) }
        viewModelScope.launch {
            val send = try {
                val buffer = getApplication<Application>().assets.open("diag/setA.bin").use { it.readBytes() }
                val result = usb.send(buffer) { sent, total ->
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
            _state.update { it.copy(send = send) }
            refresh()
        }
    }
}
