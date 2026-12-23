package auth.domain.model

import auth.common.enums.AccountStatus
import auth.common.enums.UserRestrictionType
import java.time.Instant
import java.util.UUID

data class UserRestriction(
    val id: UUID,
    val userId: UUID,
    val type: UserRestrictionType,
    val reason: String,
    val createdBy: UUID?,
    val createdAt: Instant,
    val expiresAt: Instant?,
) {
    fun isActiveAt(now: Instant): Boolean = expiresAt == null || expiresAt.isAfter(now)
}

data class UserRestrictionState(
    val userId: UUID,
    val status: AccountStatus,
    val restrictions: List<UserRestriction>,
)
