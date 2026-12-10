package pt.checkinoffline.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import pt.checkinoffline.data.local.Entry
import pt.checkinoffline.data.local.Settings
import pt.checkinoffline.domain.Outcome
import pt.checkinoffline.domain.SyncStatus
import pt.checkinoffline.domain.ValidationMode

private fun outcomeLabel(value: String): String = when (value) {
    "ACCEPTED" -> "Bilhete válido"
    "USED" -> "Bilhete já utilizado"
    else -> "Bilhete desconhecido"
}

private fun statusLabel(value: String): String = when (value) {
    "PENDING" -> "Pendente"
    "SENDING" -> "Em sincronização"
    "SYNCED" -> "Sincronizado"
    "CONFLICT" -> "Conflito"
    else -> "Erro"
}

@Composable
fun ResultScreen(entry: Entry, next: () -> Unit) {
    val accepted = entry.outcome == Outcome.ACCEPTED.name && entry.status != SyncStatus.CONFLICT.name
    val detail = when {
        entry.status == SyncStatus.CONFLICT.name -> "O servidor já tinha confirmado outra entrada com este bilhete."
        accepted -> "Entrada registada."
        entry.outcome == Outcome.USED.name -> "A entrada foi recusada. Este bilhete já foi utilizado."
        else -> "A entrada foi recusada. O código não pertence a este evento."
    }
    Page {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (accepted) Color(0xFFD9F2E1) else MaterialTheme.colorScheme.errorContainer,
            contentColor = if (accepted) Color(0xFF124D32) else MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (entry.status == SyncStatus.CONFLICT.name) "Entrada em conflito" else outcomeLabel(entry.outcome),
                    style = MaterialTheme.typography.headlineSmall)
                Text(detail)
                entry.participant?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            }
        }
        Label(statusLabel(entry.status))
        Text("Validação ${if (entry.mode == "ONLINE") "online" else "local"} · ${entry.elapsedMs} ms")
        Button(onClick = next, modifier = Modifier.fillMaxWidth()) { Text("Validar outro bilhete") }
    }
}

@Composable
fun HistoryScreen(state: UiState) {
    var eventId by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    val events = state.contents.events.associate { it.id to it.name }
    val entries = state.contents.entries.filter { entry ->
        (eventId.isEmpty() || entry.eventId == eventId) && when (filter) {
            "ADMITTED" -> entry.outcome == "ACCEPTED" && entry.status != "CONFLICT"
            "REFUSED" -> entry.outcome != "ACCEPTED" || entry.status == "CONFLICT"
            "USED", "UNKNOWN" -> entry.outcome == filter
            "" -> true
            else -> entry.status == filter
        }
    }
    Page {
        Choices("Evento", eventId, listOf("" to "Todos os eventos") + events.toList()) { eventId = it }
        Choices("Estado", filter, listOf("" to "Todos os estados", "ADMITTED" to "Admitidos", "REFUSED" to "Recusados",
            "USED" to "Bilhetes já utilizados", "UNKNOWN" to "Bilhetes desconhecidos") +
            SyncStatus.entries.map { it.name to statusLabel(it.name) }) { filter = it }
        Text("${entries.size} registos", style = MaterialTheme.typography.labelLarge)
        if (entries.isEmpty()) Text("Ainda não há registos para estes filtros.")
        entries.forEach { entry -> EntryCard(entry, events[entry.eventId].orEmpty()) }
    }
}

@Composable
private fun EntryCard(entry: Entry, event: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.participant ?: outcomeLabel(entry.outcome), style = MaterialTheme.typography.titleMedium)
            if (entry.participant != null) Text(outcomeLabel(entry.outcome))
            Text(event, style = MaterialTheme.typography.bodySmall)
            Text("${displayTime(entry.createdAt)} · ${entry.elapsedMs} ms · ${modeLabel(entry.mode)}",
                style = MaterialTheme.typography.bodySmall)
            Label(statusLabel(entry.status))
            ErrorText(entry.detail)
        }
    }
}

@Composable
fun SyncScreen(state: UiState, start: () -> Unit) {
    val work = state.worker
    val busy = work?.state == WorkInfo.State.RUNNING
    Page {
        Label(if (state.internet) "Ligação disponível" else "Sem Internet")
        val workerLabel = when (work?.state) {
            WorkInfo.State.RUNNING -> "A contactar o servidor…"
            WorkInfo.State.ENQUEUED -> "Em fila ou a aguardar ligação"
            WorkInfo.State.SUCCEEDED -> "Última tarefa concluída"
            WorkInfo.State.FAILED -> work.outputData.getString("message") ?: "Falha de sincronização"
            else -> "Sem tarefa manual recente"
        }
        Text(workerLabel, style = MaterialTheme.typography.titleLarge)
        Button(onClick = start, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Sincronizar agora") }
        Text("Servidor · ${state.settings.serverUrl}", style = MaterialTheme.typography.bodySmall)
        SyncStatus.entries.forEach { status ->
            val count = state.contents.entries.count { it.status == status.name }
            Text("${statusLabel(status.name)} · $count")
        }
        val conflictsOrErrors = state.contents.entries.filter { it.status == "CONFLICT" || it.status == "ERROR" }
        conflictsOrErrors.forEach { entry ->
            EntryCard(entry, state.contents.events.firstOrNull { it.id == entry.eventId }?.name.orEmpty())
        }
    }
}

@Composable
fun SettingsScreen(settings: Settings, save: (ValidationMode, String) -> String?) {
    var mode by rememberSaveable(settings.mode) { mutableStateOf(settings.mode) }
    var address by rememberSaveable(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var saved by rememberSaveable { mutableStateOf(false) }
    Page {
        Text("Modo de validação", style = MaterialTheme.typography.titleLarge)
        ValidationMode.entries.forEach { option ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = mode == option, onClick = { mode = option })
                Column {
                    Text(modeLabel(option.name))
                    Text(
                        if (option == ValidationMode.LOCAL) "Valida neste dispositivo e sincroniza mais tarde."
                        else "Envia o código ao servidor para decidir a entrada.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Field(address, { address = it }, "Endereço do servidor")
        if (saved) message?.let { Text(it) } else ErrorText(message)
        Button(onClick = {
            val error = save(mode, address)
            saved = error == null
            message = error ?: "Definições guardadas."
        }) { Text("Guardar definições") }
    }
}

private fun modeLabel(mode: String): String = if (mode == "ONLINE") "Online" else "Local (offline-first)"

@Composable
private fun Choices(title: String, selected: String, choices: List<Pair<String, String>>, choose: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { expanded = true }) {
            Text("$title · ${choices.firstOrNull { it.first == selected }?.second ?: choices.first().second}")
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { choose(value); expanded = false })
            }
        }
    }
}
