package pt.checkinoffline

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pt.checkinoffline.data.CheckInRepository
import pt.checkinoffline.data.local.CheckInDatabase
import pt.checkinoffline.data.remote.ApiFactory
import pt.checkinoffline.domain.Outcome
import pt.checkinoffline.domain.SyncStatus
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CheckInIntegrationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun concurrentReadsAcceptOnlyOneAdmission() = runBlocking {
        Room.inMemoryDatabaseBuilder(context, CheckInDatabase::class.java).build().useDatabase { database ->
            val repo = CheckInRepository(database)
            repo.seedDemo()
            val ticket = repo.tickets.first().first()
            val results = List(8) { async { repo.validateLocal(ticket.eventId, ticket.token) } }.awaitAll()
            assertEquals(1, results.count { it.outcome == Outcome.ACCEPTED.name })
            assertEquals(7, results.count { it.outcome == Outcome.USED.name })
            assertTrue(results.all { it.status == SyncStatus.PENDING.name })
            assertEquals(Outcome.UNKNOWN.name, repo.validateLocal(ticket.eventId, "outro QR").outcome)
        }
    }

    @Test fun databaseReopensWithUsageAndPendingEntry() = runBlocking {
        val filename = "instrumented-${UUID.randomUUID()}.db"
        fun database() = Room.databaseBuilder(context, CheckInDatabase::class.java, filename).build()
        try {
            val accepted = database().useDatabase { db ->
                val repo = CheckInRepository(db)
                repo.seedDemo()
                val ticket = repo.tickets.first().first()
                repo.validateLocal(ticket.eventId, ticket.token)
            }
            database().useDatabase { db ->
                val repo = CheckInRepository(db)
                assertEquals(accepted, repo.history.first().single())
                val used = repo.tickets.first().first { it.id == accepted.ticketId }
                assertTrue(used.usedAt != null)
                assertEquals(Outcome.USED.name, repo.validateLocal(used.eventId, used.token).outcome)
            }
        } finally {
            context.deleteDatabase(filename)
        }
        Unit
    }

    @Test fun failedTransmissionRetriesWithSameOperationAndKeepsConflictSeparate() = runBlocking {
        Room.inMemoryDatabaseBuilder(context, CheckInDatabase::class.java).build().useDatabase { database ->
            MockWebServer().use { server ->
                val operations = mutableListOf<String>()
                var rejectFirst = true
                var conflict = false
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val body = request.body.readUtf8()
                        return when {
                            request.path == "/catalog" -> json("{\"events\":[],\"tickets\":[]}")
                            request.method == "PUT" -> json(body)
                            request.path == "/checkins/sync" -> {
                                val data = JSONObject(body)
                                operations.add(data.getString("id"))
                                if (rejectFirst) {
                                    rejectFirst = false
                                    MockResponse().setResponseCode(503)
                                } else {
                                    data.put("status", if (conflict) "CONFLICT" else "SYNCED")
                                    data.put("usedAt", data.getLong("createdAt"))
                                    json(data.toString())
                                }
                            }
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                }
                server.start()
                val api = ApiFactory().create("http://127.0.0.1:${server.port}/")
                val repo = CheckInRepository(database)
                repo.seedDemo()
                val tickets = repo.tickets.first()
                val pending = repo.validateLocal(tickets[0].eventId, tickets[0].token)
                assertTrue(repo.synchronize(api))
                assertEquals(SyncStatus.ERROR.name, database.entries().entry(pending.id)?.status)
                assertFalse(repo.synchronize(api))
                assertFalse(repo.synchronize(api))
                assertEquals(listOf(pending.id, pending.id), operations)
                assertEquals(SyncStatus.SYNCED.name, database.entries().entry(pending.id)?.status)
                conflict = true
                val second = repo.validateLocal(tickets[1].eventId, tickets[1].token)
                assertFalse(repo.synchronize(api))
                assertEquals(SyncStatus.CONFLICT.name, database.entries().entry(second.id)?.status)
            }
        }
    }

    @Test fun onlineRetryRecoversDecisionWithSameIdentifier() = runBlocking {
        Room.inMemoryDatabaseBuilder(context, CheckInDatabase::class.java).build().useDatabase { database ->
            MockWebServer().use { server ->
                val payloads = mutableListOf<String>()
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val body = request.body.readUtf8()
                        return when {
                            request.path == "/catalog" -> json("{\"events\":[],\"tickets\":[]}")
                            request.method == "PUT" -> json(body)
                            request.path == "/checkins/validate" -> {
                                payloads.add(body)
                                if (payloads.size == 1) MockResponse().setResponseCode(503)
                                else {
                                    val data = JSONObject(body).apply {
                                        put("outcome", "ACCEPTED")
                                        put("status", "SYNCED")
                                    }
                                    json(data.toString())
                                }
                            }
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                }
                server.start()
                val repository = CheckInRepository(database)
                repository.seedDemo()
                val ticket = repository.tickets.first().first()
                val api = ApiFactory().create("http://127.0.0.1:${server.port}/")
                try {
                    repository.validateOnline(api, ticket.eventId, ticket.token)
                    fail("A primeira resposta deve falhar")
                } catch (_: retrofit2.HttpException) {
                    assertEquals(0, repository.history.first().size)
                }
                val recovered = repository.validateOnline(api, ticket.eventId, ticket.token)
                assertEquals(listOf(payloads.first(), payloads.first()), payloads)
                assertEquals(SyncStatus.SYNCED.name, recovered.status)
                assertEquals(recovered, repository.history.first().single())
                assertNull(database.entries().onlineRequest(ticket.eventId, ticket.token))
            }
        }
    }

    private inline fun <T> CheckInDatabase.useDatabase(block: (CheckInDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private fun json(value: String) = MockResponse().addHeader("Content-Type", "application/json").setBody(value)
}
