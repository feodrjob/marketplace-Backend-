package auth.web.dto.error

import java.time.Instant

data class AccountBannedProblemResponse(
    val type: String = "AccountBanned",
    val title: String = "Forbidden",
    val status: Int = 403,
    val detail: String,
    val reason: String,
    val bannedAt: Instant,
    val expiresAt: Instant?,
    val instance: String,
    val timestamp: Instant = Instant.now(),
)
