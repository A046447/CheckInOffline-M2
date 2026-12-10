package pt.checkinoffline.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.checkinoffline.CheckInApplication
import pt.checkinoffline.data.PendingOnlineValidation
import pt.checkinoffline.data.local.Entry
import pt.checkinoffline.data.local.Event
import pt.checkinoffline.data.local.Settings
import pt.checkinoffline.data.local.Ticket
import pt.checkinoffline.data.remote.normalizeServerUrl
import pt.checkinoffline.domain.CheckInRules
import pt.checkinoffline.domain.Outcome
import pt.checkinoffline.domain.SyncStatus
import pt.checkinoffline.domain.ValidationMode
import retrofit2.HttpException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

data class Contents(
    val events: List<Event> = emptyList(),
    val tickets: List<Ticket> = emptyList(),
    val entries: List<Entry> = emptyList(),
)

data class UiState(
    val contents: Contents = Contents(),
    val settings: Settings = Settings(null, ValidationMode.LOCAL, ""),
    val internet: Boolean = false,
    val worker: WorkInfo? = null,
    val scan: ScanState = ScanState(),
) {
    val selected get() = contents.events.firstOrNull { it.id == settings.eventId } ?: contents.events.firstOrNull()
    val eventTickets get() = contents.tickets.filter { it.eventId == selected?.id }
    val eventEntries get() = contents.entries.filter { it.eventId == selected?.id }
    val admissions get() = eventEntries.count { it.outcome == Outcome.ACCEPTED.name && it.status != SyncStatus.CONFLICT.name }
    val refused get() = eventEntries.count { it.outcome != Outcome.ACCEPTED.name || it.status == SyncStatus.CONFLICT.name }
    val pending get() = contents.entries.count { it.status in setOf("PENDING", "SENDING", "ERROR") }
}

data class ScanState(val busy: Boolean = false, val entry: Entry? = null, val error: String? = null)

class CheckInViewModel(private val app: CheckInApplication) : ViewModel() {
    private val repo = app.repository
    private val settings = app.preferences
    val initialRoute = if (settings.hasOpenedDashboard) "home" else "welcome"

    fun openDashboard() = settings.openDashboard()

    private val scan = MutableStateFlow(ScanState())
    val state = combine(
        combine(repo.events, repo.tickets, repo.history, ::Contents),
        settings.settings,
        app.connectivity.internet,
        app.scheduler.state,
        scan,
    ) { contents, preferences, internet, work, reading ->
        UiState(contents, preferences, internet, work.firstOrNull { !it.state.isFinished } ?: work.firstOrNull(), reading)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState(settings = settings.settings.value))

    init {
        viewModelScope.launch {
            repo.seedDemo()
            app.scheduler.schedulePeriodic()
        }
    }

    fun select(eventId: String) = settings.select(eventId)

    suspend fun saveEvent(id: String?, name: String, date: String, venue: String): String? {
        if (name.trim().length !in 1..100 || venue.trim().length !in 1..100) {
            return "Indica um nome e um local com até 100 caracteres."
        }
        if (!validDate(date)) return "Indica uma data válida no formato AAAA-MM-DD."
        return try {
            val saved = repo.saveEvent(id, name.trim(), date, venue.trim())
            select(saved)
            app.scheduler.request()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            "Não foi possível guardar o evento."
        }
    }

    suspend fun addTicket(eventId: String, participant: String): String? {
        if (participant.trim().length !in 1..100) return "Indica um nome com até 100 caracteres."
        return try {
            repo.addTicket(eventId, participant.trim())
            app.scheduler.request()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            "Não foi possível criar o bilhete."
        }
    }

    fun saveSettings(mode: ValidationMode, value: String): String? {
        val url = runCatching { normalizeServerUrl(value) }.getOrNull()
            ?: return "Indica um endereço HTTPS ou um endereço local de demonstração."
        settings.save(mode, url)
        app.scheduler.request()
        return null
    }

    fun synchronize() = app.scheduler.request(manual = true)

    fun clearScan() {
        if (!scan.value.busy) scan.value = ScanState()
    }

    fun submit(eventId: String, text: String) {
        if (scan.value.busy || scan.value.entry != null || scan.value.error != null) return
        val token = text.trim()
        if (!CheckInRules.validScan(token)) {
            scan.value = ScanState(error = "O código está vazio ou excede o tamanho permitido.")
            return
        }
        val configuration = settings.settings.value
        scan.value = ScanState(busy = true)
        viewModelScope.launch {
            try {
                val entry = if (configuration.mode == ValidationMode.ONLINE) {
                    if (!app.connectivity.connected()) throw IOException()
                    repo.validateOnline(app.apiFactory.create(configuration.serverUrl), eventId, token)
                } else {
                    repo.validateLocal(eventId, token).also { app.scheduler.request() }
                }
                scan.value = ScanState(entry = entry)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: PendingOnlineValidation) {
                scan.value = ScanState(error = "Há uma validação online por confirmar para este código. Seleciona o modo online e volta a lê-lo.")
            } catch (error: HttpException) {
                scan.value = ScanState(error = "O servidor respondeu com o erro HTTP ${error.code()}. Volta a ler o código para tentar novamente.")
            } catch (_: IOException) {
                scan.value = ScanState(error = "Não foi possível confirmar a validação online. Verifica a ligação e volta a ler o mesmo código.")
            } catch (_: Exception) {
                scan.value = ScanState(error = "Ocorreu um erro durante a validação.")
            }
        }
    }

    private fun validDate(value: String): Boolean {
        if (!value.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return false
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }
        return runCatching { format.parse(value) != null }.getOrDefault(false)
    }
}
