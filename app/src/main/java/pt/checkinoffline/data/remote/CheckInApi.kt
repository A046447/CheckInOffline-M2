package pt.checkinoffline.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import pt.checkinoffline.data.local.Event
import pt.checkinoffline.data.local.Ticket
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

data class Catalog(val events: List<Event>, val tickets: List<Ticket>)
data class ValidationRequest(val id: String, val eventId: String, val token: String, val createdAt: Long)
data class SyncRequest(
    val id: String,
    val eventId: String,
    val ticketId: String?,
    val outcome: String,
    val createdAt: Long,
)

data class Receipt(
    val id: String,
    val eventId: String,
    val ticketId: String?,
    val participant: String?,
    val outcome: String,
    val status: String,
    val usedAt: Long?,
)

interface CheckInApi {
    @GET("catalog")
    suspend fun catalog(): Catalog

    @PUT("events/{id}")
    suspend fun uploadEvent(@Path("id") id: String, @Body event: Event): Event

    @PUT("tickets/{id}")
    suspend fun uploadTicket(@Path("id") id: String, @Body ticket: Ticket): Ticket

    @POST("checkins/validate")
    suspend fun validate(@Body request: ValidationRequest): Receipt

    @POST("checkins/sync")
    suspend fun sync(@Body request: SyncRequest): Receipt
}

class ApiFactory {
    private val http = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    fun create(url: String): CheckInApi = Retrofit.Builder()
        .baseUrl(normalizeServerUrl(url))
        .client(http)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(CheckInApi::class.java)
}

fun normalizeServerUrl(value: String): String {
    val url = value.trim().toHttpUrl()
    require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
    require(url.isHttps || url.host in setOf("localhost", "127.0.0.1", "10.0.2.2"))
    return url.toString().trimEnd('/') + "/"
}
