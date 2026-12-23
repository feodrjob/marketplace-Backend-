package auth.exception

import java.time.Instant

class AccountBannedException(
    val reason: String,
    val bannedAt: Instant,
    val expiresAt: Instant?,
) : AuthException("Аккаунт заблокирован по причине: \"$reason\"")
