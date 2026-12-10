package pt.checkinoffline.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "events")
data class Event(
    @PrimaryKey val id: String,
    val name: String,
    val date: String,
    val venue: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "tickets",
    foreignKeys = [ForeignKey(Event::class, ["id"], ["eventId"])],
    indices = [Index("eventId"), Index("token", unique = true)],
)
data class Ticket(
    @PrimaryKey val id: String,
    val eventId: String,
    val participant: String,
    val token: String,
    val createdAt: Long,
    val usedAt: Long? = null,
)

@Entity(
    tableName = "entries",
    foreignKeys = [ForeignKey(Event::class, ["id"], ["eventId"])],
    indices = [Index("eventId")],
)
data class Entry(
    @PrimaryKey val id: String,
    val eventId: String,
    val ticketId: String?,
    val participant: String?,
    val outcome: String,
    val mode: String,
    val createdAt: Long,
    val elapsedMs: Long,
    val status: String,
    val detail: String? = null,
)

@Entity(tableName = "online_requests", primaryKeys = ["eventId", "token"])
data class OnlineRequest(val eventId: String, val token: String, val operationId: String, val createdAt: Long)

@Dao
interface CatalogDao {
    @Query("SELECT * FROM events ORDER BY date, name")
    fun observeEvents(): Flow<List<Event>>

    @Query("SELECT * FROM tickets ORDER BY createdAt, participant")
    fun observeTickets(): Flow<List<Ticket>>

    @Query("SELECT * FROM events ORDER BY id")
    suspend fun events(): List<Event>

    @Query("SELECT * FROM tickets ORDER BY id")
    suspend fun tickets(): List<Ticket>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun event(id: String): Event?

    @Query("SELECT * FROM tickets WHERE eventId = :eventId AND token = :token")
    suspend fun ticketFor(eventId: String, token: String): Ticket?

    @Query("SELECT * FROM tickets WHERE id = :id")
    suspend fun ticket(id: String): Ticket?

    @Upsert
    suspend fun saveEvent(event: Event)

    @Upsert
    suspend fun saveTicket(ticket: Ticket)

    @Query("UPDATE tickets SET usedAt = :at WHERE id = :id AND usedAt IS NULL")
    suspend fun markUsed(id: String, at: Long): Int
}

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries ORDER BY createdAt DESC, id")
    fun observeEntries(): Flow<List<Entry>>

    @Query("SELECT * FROM entries WHERE status IN ('PENDING', 'SENDING', 'ERROR') ORDER BY createdAt, rowid")
    suspend fun outstanding(): List<Entry>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun entry(id: String): Entry?

    @Insert
    suspend fun insert(entry: Entry)

    @Query("UPDATE entries SET status = :status, detail = :detail WHERE id = :id")
    suspend fun setStatus(id: String, status: String, detail: String? = null)

    @Query("UPDATE entries SET status = 'ERROR', detail = :detail WHERE status IN ('PENDING', 'SENDING', 'ERROR')")
    suspend fun markOutstandingError(detail: String)

    @Query("SELECT * FROM online_requests WHERE eventId = :eventId AND token = :token")
    suspend fun onlineRequest(eventId: String, token: String): OnlineRequest?

    @Insert
    suspend fun saveOnlineRequest(request: OnlineRequest)

    @Query("DELETE FROM online_requests WHERE eventId = :eventId AND token = :token")
    suspend fun deleteOnlineRequest(eventId: String, token: String)
}

@Database(entities = [Event::class, Ticket::class, Entry::class, OnlineRequest::class], version = 1)
abstract class CheckInDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
    abstract fun entries(): EntryDao
}
