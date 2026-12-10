package pt.checkinoffline.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import kotlinx.coroutines.launch
import pt.checkinoffline.data.local.Event
import pt.checkinoffline.data.local.Ticket
import pt.checkinoffline.domain.ValidationMode

@Composable
fun Dashboard(state: UiState, open: (String) -> Unit) {
    Page {
        val event = state.selected
        val used = state.eventTickets.count { it.usedAt != null }
        Text("Controlo de entradas", style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Label(if (state.internet) "Ligação disponível" else "Sem Internet")
            Label(if (state.settings.mode == ValidationMode.LOCAL) "Validação local" else "Validação online")
        }

        if (event != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Evento selecionado", style = MaterialTheme.typography.labelLarge)
                    Text(event.name, style = MaterialTheme.typography.headlineSmall)
                    Text("${displayDate(event.date)} · ${event.venue}")
                    Button(onClick = { open("scan/${event.id}") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Validar bilhete")
                    }
                    OutlinedButton(onClick = { open("tickets/${event.id}") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Consultar bilhetes")
                    }
                }
            }
            Metrics("Bilhetes" to state.eventTickets.size, "Validados" to used)
            Metrics("Por validar" to state.eventTickets.size - used, "Recusados" to state.refused)
        } else {
            Text("Seleciona um evento para validar bilhetes.")
        }
        OutlinedButton(onClick = { open("events") }, modifier = Modifier.fillMaxWidth()) { Text("Gerir eventos") }
        OutlinedButton(onClick = { open("history") }, modifier = Modifier.fillMaxWidth()) { Text("Consultar histórico") }
        val syncLabel = when (state.worker?.state) {
            WorkInfo.State.RUNNING -> "A sincronizar"
            WorkInfo.State.FAILED -> "Falha de sincronização"
            else -> "${state.pending} por enviar"
        }
        OutlinedButton(onClick = { open("sync") }, modifier = Modifier.fillMaxWidth()) {
            Text("Sincronização · $syncLabel")
        }
    }
}

@Composable
fun EventList(state: UiState, open: (String) -> Unit, create: () -> Unit) {
    Page {
        Button(onClick = create, modifier = Modifier.fillMaxWidth()) { Text("Criar evento") }
        state.contents.events.forEach { event ->
            Card(onClick = { open(event.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(event.name, style = MaterialTheme.typography.titleLarge)
                    Text("${displayDate(event.date)} · ${event.venue}")
                    Text("${state.contents.tickets.count { it.eventId == event.id }} participantes inscritos",
                        style = MaterialTheme.typography.bodySmall)
                    if (event.id == state.selected?.id) Label("Selecionado")
                }
            }
        }
    }
}

@Composable
fun EventDetails(event: Event, state: UiState, select: (String) -> Unit, open: (String) -> Unit) {
    Page {
        Text(event.name, style = MaterialTheme.typography.headlineMedium)
        Text("Data · ${displayDate(event.date)}")
        Text("Local · ${event.venue}")
        Text("Participantes inscritos · ${state.contents.tickets.count { it.eventId == event.id }}")
        val active = state.selected?.id == event.id
        if (active) Label("Evento selecionado")
        if (!active) Button(onClick = { select(event.id) }) { Text("Selecionar evento") }
        Button(onClick = { select(event.id); open("scan/${event.id}") }) { Text("Validar bilhete neste evento") }
        OutlinedButton(onClick = { open("edit/${event.id}") }) { Text("Editar evento") }
        OutlinedButton(onClick = { open("tickets/${event.id}") }) { Text("Gerir bilhetes") }
    }
}

@Composable
fun EventForm(
    event: Event?,
    save: suspend (String?, String, String, String) -> String?,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(event?.id) { mutableStateOf(event?.name.orEmpty()) }
    var date by rememberSaveable(event?.id) { mutableStateOf(event?.date.orEmpty()) }
    var venue by rememberSaveable(event?.id) { mutableStateOf(event?.venue.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Page {
        Text(if (event == null) "Criar evento" else "Editar evento", style = MaterialTheme.typography.headlineMedium)
        Field(name, { name = it }, "Nome")
        OutlinedTextField(date, { date = it }, label = { Text("Data (AAAA-MM-DD)") },
            placeholder = { Text("2026-12-17") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Field(venue, { venue = it }, "Local")
        ErrorText(error)
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch {
                    try {
                        error = save(event?.id, name, date.trim(), venue)
                        if (error == null) close()
                    } finally {
                        busy = false
                    }
                }
            },
        ) { Text("Guardar evento") }
    }
}

@Composable
fun TicketsScreen(event: Event, tickets: List<Ticket>, add: suspend (String, String) -> String?, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var participant by rememberSaveable(event.id) { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Page {
        Text(event.name, style = MaterialTheme.typography.headlineSmall)
        Field(participant, { participant = it }, "Nome fictício do participante")
        ErrorText(error)
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    error = add(event.id, participant)
                    if (error == null) participant = ""
                } finally {
                    busy = false
                }
            }
        }) { Text("Criar bilhete") }
        if (tickets.isEmpty()) Text("Ainda não há bilhetes neste evento.")
        tickets.forEach { ticket ->
            Card(onClick = { open(ticket.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(ticket.participant, style = MaterialTheme.typography.titleMedium)
                    Text(if (ticket.usedAt == null) "Disponível · Ver QR Code" else "Utilizado · Ver QR Code")
                    Text("Emitido em ${displayTime(ticket.createdAt)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
