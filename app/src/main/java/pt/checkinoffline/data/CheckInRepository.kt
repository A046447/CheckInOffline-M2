package pt.checkinoffline.data

import android.os.SystemClock
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.checkinoffline.data.local.CheckInDatabase
import pt.checkinoffline.data.local.Entry
import pt.checkinoffline.data.local.Event
import pt.checkinoffline.data.local.OnlineRequest
import pt.checkinoffline.data.local.Ticket
import pt.checkinoffline.data.remote.CheckInApi
import pt.checkinoffline.data.remote.Receipt
import pt.checkinoffline.data.remote.SyncRequest
import pt.checkinoffline.data.remote.ValidationRequest
import pt.checkinoffline.domain.CheckInRules
import pt.checkinoffline.domain.Outcome
import pt.checkinoffline.domain.SyncStatus
import pt.checkinoffline.domain.ValidationMode
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID

class PendingOnlineValidation : IllegalStateException()

class CheckInRepository(private val database: CheckInDatabase) {
    private val catalog = database.catalog()
    private val entries = database.entries()
    private val networkOperations = Mutex()
    private val validations = Mutex()

    val events = catalog.observeEvents()
    val tickets = catalog.observeTickets()
    val history = entries.observeEntries()

    suspend fun seedDemo() = database.withTransaction {
        val demoId = "11111111-1111-4111-8111-111111111111"
        if (catalog.event(demoId) == null) {
            catalog.saveEvent(Event(demoId, "Encontro de demonstração", "2026-12-17", "Auditório", 0))
            listOf("Ana Exemplo", "Rui Exemplo", "Inês Exemplo", "Leonor Exemplo").forEachIndexed { index, name ->
                val id = "22222222-2222-4222-8222-22222222222${index + 1}"
                catalog.saveTicket(Ticket(id, demoId, name, "CIO1-$id", index.toLong()))
            }
        }
    }

    suspend fun saveEvent(id: String?, name: String, date: String, venue: String): String = database.withTransaction {
        val previous = id?.let { catalog.event(it) }
        val eventId = previous?.id ?: UUID.randomUUID().toString()
        val time = maxOf(System.currentTimeMillis(), (previous?.updatedAt ?: 0) + 1)
        catalog.saveEvent(Event(eventId, name, date, venue, time))
        eventId
    }

    suspend fun addTicket(eventId: String, name: String): String {
        val id = UUID.randomUUID().toString()
        catalog.saveTicket(Ticket(id, eventId, name, CheckInRules.newToken(), System.currentTimeMillis()))
        return id
    }

    suspend fun validateLocal(eventId: String, token: String): Entry = validations.withLock {
        val start = SystemClock.elapsedRealtime()
        require(CheckInRules.validScan(token))
        database.withTransaction {
            if (entries.onlineRequest(eventId, token) != null) throw PendingOnlineValidation()
            val at = System.currentTimeMillis()
            val ticket = catalog.ticketFor(eventId, token)
            val outcome = CheckInRules.decide(ticket != null, ticket?.usedAt != null)
            if (outcome == Outcome.ACCEPTED) check(catalog.markUsed(checkNotNull(ticket).id, at) == 1)
            Entry(
                UUID.randomUUID().toString(), eventId, ticket?.id, ticket?.participant, outcome.name,
                ValidationMode.LOCAL.name, at, SystemClock.elapsedRealtime() - start, SyncStatus.PENDING.name,
            ).also { entries.insert(it) }
        }
    }

    suspend fun validateOnline(api: CheckInApi, eventId: String, token: String): Entry = validations.withLock {
        networkOperations.withLock { performOnlineValidation(api, eventId, token) }
    }

    private suspend fun performOnlineValidation(api: CheckInApi, eventId: String, token: String): Entry {
        val start = SystemClock.elapsedRealtime()
        require(CheckInRules.validScan(token))
        // Envia admissões locais anteriores antes de consultar o servidor pelo mesmo catálogo.
        if (syncLocked(api)) throw IOException("Existem operações por confirmar")
        val request = database.withTransaction {
            entries.onlineRequest(eventId, token) ?: OnlineRequest(
                eventId, token, UUID.randomUUID().toString(), System.currentTimeMillis(),
            ).also { entries.saveOnlineRequest(it) }
        }
        val receipt = api.validate(ValidationRequest(request.operationId, eventId, token, request.createdAt))
        val entry = Entry(
            request.operationId, eventId, receipt.ticketId, receipt.participant, receipt.outcome,
            ValidationMode.ONLINE.name, request.createdAt, SystemClock.elapsedRealtime() - start,
            receipt.status,
        )
        database.withTransaction {
            applyUsage(receipt)
            entries.insert(entry)
            entries.deleteOnlineRequest(eventId, token)
        }
        return entry
    }

    // true indica que houve uma falha transitória e é necessário voltar a tentar.
    suspend fun synchronize(api: CheckInApi): Boolean = networkOperations.withLock {
        try {
            syncLocked(api)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            entries.markOutstandingError(syncError(error))
            throw error
        }
    }

    private suspend fun syncLocked(api: CheckInApi): Boolean {
        val (eventsToUpload, ticketsToUpload, entriesToSend) = database.withTransaction {
            Triple(catalog.events(), catalog.tickets(), entries.outstanding())
        }
        eventsToUpload.forEach { mergeEvent(api.uploadEvent(it.id, it)) }
        ticketsToUpload.forEach { mergeTicket(api.uploadTicket(it.id, it.copy(usedAt = null))) }

        var retry = false
        for (entry in entriesToSend) {
            entries.setStatus(entry.id, SyncStatus.SENDING.name)
            try {
                val receipt = api.sync(SyncRequest(entry.id, entry.eventId, entry.ticketId, entry.outcome, entry.createdAt))
                database.withTransaction {
                    applyUsage(receipt)
                    entries.setStatus(entry.id, receipt.status)
                }
            } catch (error: CancellationException) {
                // SENDING também pode ser retomado depois de terminar o processo.
                throw error
            } catch (error: Exception) {
                val transient = error !is HttpException || error.code() in setOf(408, 429) || error.code() >= 500
                entries.setStatus(entry.id, SyncStatus.ERROR.name, syncError(error))
                if (transient) {
                    retry = true
                    // As admissões da fila mantêm a ordem em caso de falha de transporte.
                    break
                }
            }
        }
        val remote = api.catalog()
        database.withTransaction {
            remote.events.forEach { mergeEvent(it) }
            remote.tickets.forEach { mergeTicket(it) }
        }
        return retry
    }

    private fun syncError(error: Exception): String = when (error) {
        is HttpException -> "Servidor · HTTP ${error.code()}"
        is IOException -> "Não foi possível contactar o servidor."
        else -> "Não foi possível concluir a sincronização."
    }

    private suspend fun mergeEvent(incoming: Event) {
        val local = catalog.event(incoming.id)
        if (local == null || incoming.updatedAt >= local.updatedAt) catalog.saveEvent(incoming)
    }

    private suspend fun mergeTicket(incoming: Ticket) {
        val local = catalog.ticket(incoming.id)
        catalog.saveTicket(incoming.copy(usedAt = incoming.usedAt ?: local?.usedAt))
    }

    private suspend fun applyUsage(receipt: Receipt) {
        val id = receipt.ticketId ?: return
        val usedAt = receipt.usedAt ?: return
        catalog.markUsed(id, usedAt)
    }
}
