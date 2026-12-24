package auth.DAO.repositoryImpl

import auth.common.enums.UserRestrictionType
import auth.domain.model.UserRestriction
import auth.domain.repository.UserRestrictionRepository
import auth.infrastructure.persistence.entity.UserRestrictionEntity
import auth.infrastructure.persistence.repository.UserRestrictionJpaRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Repository
@Transactional(readOnly = true)
class UserRestrictionRepositoryImpl(
    private val jpa: UserRestrictionJpaRepository,
) : UserRestrictionRepository {

    override fun findActiveByUserId(userId: UUID, now: Instant): List<UserRestriction> =
        jpa.findAllByUserId(userId)
            .map { it.toDomain() }
            .filter { it.isActiveAt(now) }

    override fun findActiveByUserIds(userIds: Collection<UUID>, now: Instant): Map<UUID, List<UserRestriction>> {
        if (userIds.isEmpty()) return emptyMap()
        return jpa.findAllByUserIdIn(userIds)
            .map { it.toDomain() }
            .filter { it.isActiveAt(now) }
            .groupBy { it.userId }
    }

    override fun findActiveByUserIdAndType(userId: UUID, type: UserRestrictionType, now: Instant): UserRestriction? =
        jpa.findByUserIdAndType(userId, type)
            .map { it.toDomain() }
            .filter { it.isActiveAt(now) }
            .orElse(null)

    @Transactional
    override fun upsert(restriction: UserRestriction): UserRestriction {
        val existing = jpa.findByUserIdAndType(restriction.userId, restriction.type).orElse(null)
        val entity = if (existing == null) {
            UserRestrictionEntity(
                id = restriction.id,
                userId = restriction.userId,
                type = restriction.type,
                reason = restriction.reason,
                createdBy = restriction.createdBy,
                createdAt = restriction.createdAt,
                expiresAt = restriction.expiresAt,
            )
        } else {
            existing.reason = restriction.reason
            existing.createdBy = restriction.createdBy
            existing.createdAt = restriction.createdAt
            existing.expiresAt = restriction.expiresAt
            existing
        }
        return jpa.saveAndFlush(entity).toDomain()
    }

    @Transactional
    override fun delete(userId: UUID, type: UserRestrictionType) {
        jpa.deleteByUserIdAndType(userId, type)
    }

    private fun UserRestrictionEntity.toDomain() = UserRestriction(
        id = id,
        userId = userId,
        type = type,
        reason = reason,
        createdBy = createdBy,
        createdAt = createdAt,
        expiresAt = expiresAt,
    )
}
