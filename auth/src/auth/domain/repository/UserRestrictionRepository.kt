package auth.domain.repository

import auth.common.enums.UserRestrictionType
import auth.domain.model.UserRestriction
import java.time.Instant
import java.util.UUID

interface UserRestrictionRepository {
    fun findActiveByUserId(userId: UUID, now: Instant): List<UserRestriction>
    fun findActiveByUserIds(userIds: Collection<UUID>, now: Instant): Map<UUID, List<UserRestriction>>
    fun findActiveByUserIdAndType(userId: UUID, type: UserRestrictionType, now: Instant): UserRestriction?
    fun upsert(restriction: UserRestriction): UserRestriction
    fun delete(userId: UUID, type: UserRestrictionType)
}
