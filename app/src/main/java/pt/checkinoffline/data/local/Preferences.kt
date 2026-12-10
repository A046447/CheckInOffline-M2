package pt.checkinoffline.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import pt.checkinoffline.domain.ValidationMode

data class Settings(
    val eventId: String?,
    val mode: ValidationMode,
    val serverUrl: String,
)

class Preferences(context: Context) {
    private val storage = context.getSharedPreferences("checkin_settings", Context.MODE_PRIVATE)
    val hasOpenedDashboard get() = storage.getBoolean("opened_dashboard", false)

    fun openDashboard() {
        storage.edit().putBoolean("opened_dashboard", true).apply()
    }

    private val current = MutableStateFlow(
        Settings(
            storage.getString("event", null),
            if (storage.getBoolean("online", false)) ValidationMode.ONLINE else ValidationMode.LOCAL,
            storage.getString("server", null) ?: "http://10.0.2.2:8000/",
        ),
    )
    val settings = current.asStateFlow()

    fun select(eventId: String) {
        storage.edit().putString("event", eventId).apply()
        current.value = current.value.copy(eventId = eventId)
    }

    fun save(mode: ValidationMode, url: String) {
        storage.edit().putBoolean("online", mode == ValidationMode.ONLINE).putString("server", url).apply()
        current.value = current.value.copy(mode = mode, serverUrl = url)
    }
}
