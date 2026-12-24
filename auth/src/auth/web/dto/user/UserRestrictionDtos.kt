package auth.web.dto.user

import auth.common.enums.AccountStatus
import auth.common.enums.UserRestrictionType
import auth.domain.model.UserRestriction
import java.time.Instant
import java.util.UUID

data class UserRestrictionResponse(
    val id: UUID,
    val type: UserRestrictionType,
    val reason: String,
    val expiresAt: Instant?,
    val createdBy: UUID?,
    val createdAt: Instant,
) {
    companion object {
        @JvmStatic
        fun from(model: UserRestriction) = UserRestrictionResponse(
            id = model.id,
            type = model.type,
            reason = model.reason,
            expiresAt = model.expiresAt,
            createdBy = model.createdBy,
            createdAt = model.createdAt,
        )
    }
}

data class ApplyRestrictionRequest(
    val type: UserRestrictionType? = null,
    val reason: String? = null,
    val expiresAt: Instant? = null,
)

data class InternalUserRestrictionsResponse(
    val userId: UUID,
    val status: AccountStatus,
    val restrictions: List<UserRestrictionResponse>,
)

data class AdminUserPageResponse(
    val items: List<UserProfileResponse>,
    val page: Int,
    val size: Int,
    val total: Long,
)
