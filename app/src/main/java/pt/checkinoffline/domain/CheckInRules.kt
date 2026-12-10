package pt.checkinoffline.domain

import java.util.UUID

enum class Outcome { ACCEPTED, USED, UNKNOWN }
enum class SyncStatus { PENDING, SENDING, SYNCED, CONFLICT, ERROR }
enum class ValidationMode { LOCAL, ONLINE }

object CheckInRules {
    fun newToken(): String = "CIO1-" + UUID.randomUUID()

    fun decide(ticketExists: Boolean, alreadyUsed: Boolean): Outcome = when {
        !ticketExists -> Outcome.UNKNOWN
        alreadyUsed -> Outcome.USED
        else -> Outcome.ACCEPTED
    }

    fun validScan(value: String): Boolean = value.isNotBlank() && value.length <= 4096
}
