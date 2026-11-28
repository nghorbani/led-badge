package io.github.nghorbani.ledbadge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * First milestone screen: what the phone sees over USB, one button that sends set A, two switches
 * that change how it is sent, and the last send's timeline.
 */
@Composable
fun DiagnosticsScreen(viewModel: DiagnosticsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("USB test", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Plug the badge in with a USB-C OTG cable, then send the test set. It replaces all 8 banks.",
                style = MaterialTheme.typography.bodyLarge,
            )
            val idle = state.send !is SendState.Sending
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = viewModel::sendTestSet,
                    enabled = idle,
                    modifier = Modifier.height(56.dp),
                ) { Text("Send test set A") }
                OutlinedButton(onClick = viewModel::refresh, modifier = Modifier.height(56.dp)) { Text("Refresh") }
            }
            SwitchRow("Pause 100 ms before each block", state.options.pauseMs > 0, idle, viewModel::setPause)
            SwitchRow("Read the badge's replies", state.options.readReplies, idle, viewModel::setReadReplies)
            SendStatus(state.send)
            if (state.log.isNotEmpty()) MonospaceCard(state.log.joinToString("\n"))
            MonospaceCard(state.report)
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun MonospaceCard(text: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Text(
            text,
            modifier = Modifier.padding(16.dp),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SendStatus(send: SendState) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (send) {
        SendState.Idle -> Unit
        is SendState.Sending -> Column(live, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (send.total == 0) "Connecting to the badge" else "Sending block ${send.sent} of ${send.total}")
            LinearProgressIndicator(
                progress = { if (send.total == 0) 0f else send.sent.toFloat() / send.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is SendState.Sent -> Column(live, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Sent ${send.blocks} blocks" + if (send.viaSetReport) " (control transfer fallback)." else ".",
                style = MaterialTheme.typography.titleMedium,
            )
            Text("1. Unplug the badge.\n2. Press the small button until M1-8 shows.")
        }
        is SendState.Failed -> Text(
            send.text,
            modifier = live,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
