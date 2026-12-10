package pt.checkinoffline.presentation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import pt.checkinoffline.presentation.scanner.ScannerScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckInNav(model: CheckInViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val title = when (route) {
        "events" -> "Eventos"
        "edit/{eventId}" -> "Dados do evento"
        "event/{eventId}" -> "Detalhes do evento"
        "tickets/{eventId}" -> "Bilhetes"
        "qr/{ticketId}" -> "Código do bilhete"
        "scan/{eventId}" -> "Validar bilhete"
        "result/{entryId}" -> "Resultado"
        "history" -> "Histórico"
        "sync" -> "Sincronização"
        "settings" -> "Definições"
        else -> "CheckIn Offline"
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                if (route != null && route != "home" && route != "welcome") {
                    TextButton(onClick = { nav.popBackStack() }) { Text("Voltar") }
                }
            },
            actions = {
                if (route == "home") TextButton(onClick = { nav.navigate("settings") }) { Text("Definições") }
            },
        )
    }) { insets ->
        NavHost(nav, startDestination = model.initialRoute, modifier = Modifier.padding(insets)) {
            composable("welcome") {
                WelcomeScreen {
                    model.openDashboard()
                    nav.navigate("home") { popUpTo("welcome") { inclusive = true } }
                }
            }
            composable("home") {
                Dashboard(state, open = {
                    if (it.startsWith("scan/")) model.clearScan()
                    nav.navigate(it)
                })
            }
            composable("events") {
                EventList(state, open = { nav.navigate("event/$it") }, create = { nav.navigate("edit/new") })
            }
            composable("edit/{eventId}") { destination ->
                val id = destination.arguments?.getString("eventId")
                val event = state.contents.events.firstOrNull { it.id == id }
                if (id == "new" || event != null) {
                    EventForm(event, model::saveEvent) { nav.popBackStack() }
                }
            }
            composable("event/{eventId}") { destination ->
                val event = state.contents.events.firstOrNull { it.id == destination.arguments?.getString("eventId") }
                if (event != null) EventDetails(event, state, model::select) {
                    if (it.startsWith("scan/")) model.clearScan()
                    nav.navigate(it)
                }
            }
            composable("tickets/{eventId}") { destination ->
                val event = state.contents.events.firstOrNull { it.id == destination.arguments?.getString("eventId") }
                if (event != null) {
                    TicketsScreen(event, state.contents.tickets.filter { it.eventId == event.id }, model::addTicket) {
                        nav.navigate("qr/$it")
                    }
                }
            }
            composable("qr/{ticketId}") { destination ->
                val ticket = state.contents.tickets.firstOrNull { it.id == destination.arguments?.getString("ticketId") }
                if (ticket != null) TicketQrScreen(ticket)
            }
            composable("scan/{eventId}") { destination ->
                val id = destination.arguments?.getString("eventId")
                val event = state.contents.events.firstOrNull { it.id == id }
                if (event != null) {
                    ScannerScreen(event, state.settings.mode, state.scan, model::clearScan, { model.submit(event.id, it) }) { entry ->
                        nav.navigate("result/${entry.id}") { popUpTo("scan/{eventId}") { inclusive = true } }
                        model.clearScan()
                    }
                }
            }
            composable("result/{entryId}") { destination ->
                val entry = state.contents.entries.firstOrNull { it.id == destination.arguments?.getString("entryId") }
                if (entry != null) ResultScreen(entry) {
                    nav.navigate("scan/${entry.eventId}") { popUpTo("result/{entryId}") { inclusive = true } }
                }
            }
            composable("history") { HistoryScreen(state) }
            composable("sync") { SyncScreen(state, model::synchronize) }
            composable("settings") { SettingsScreen(state.settings, model::saveSettings) }
        }
    }
}
