package auth.domain.service

import auth.common.enums.AccountStatus
import auth.common.enums.UserRestrictionType
import auth.domain.model.UserRestriction
import auth.domain.model.UserRestrictionState
import auth.domain.repository.UserModelRepository
import auth.domain.repository.UserRestrictionRepository
import auth.exception.AccountBannedException
import auth.exception.UserNotFoundException
import auth.exception.ValidationException
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.util.UUID

@Service
class UserRestrictionService(
    private val users: UserModelRepository,
    private val restrictions: UserRestrictionRepository,
    private val clock: Clock,
) {
    fun getState(userId: UUID): UserRestrictionState {
        if (users.findById(userId).isEmpty) {
            throw UserNotFoundException("Аккаунт не найден")
        }
        val active = restrictions.findActiveByUserId(userId, clock.instant())
        val status = if (active.any { it.type == UserRestrictionType.LOGIN }) AccountStatus.BANNED else AccountStatus.ACTIVE
        return UserRestrictionState(userId = userId, status = status, restrictions = active)
    }

    fun getStatesByUserIds(userIds: Collection<UUID>): Map<UUID, UserRestrictionState> {
        if (userIds.isEmpty()) return emptyMap()
        val now = clock.instant()
        val grouped = restrictions.findActiveByUserIds(userIds, now)
        return userIds.associateWith { userId ->
            val active = grouped[userId].orEmpty()
            val status = if (active.any { it.type == UserRestrictionType.LOGIN }) AccountStatus.BANNED else AccountStatus.ACTIVE
            UserRestrictionState(userId = userId, status = status, restrictions = active)
        }
    }

    fun ensureLoginAllowed(userId: UUID) {
        val ban = restrictions.findActiveByUserIdAndType(userId, UserRestrictionType.LOGIN, clock.instant())
        if (ban != null) {
            throw AccountBannedException(
                reason = ban.reason,
                bannedAt = ban.createdAt,
                expiresAt = ban.expiresAt,
            )
        }
    }

    fun applyRestriction(
        userId: UUID,
        type: UserRestrictionType,
        rawReason: String,
        expiresAt: Instant?,
        adminId: UUID?,
    ): UserRestriction {
        if (users.findById(userId).isEmpty) {
            throw UserNotFoundException("Аккаунт не найден")
        }
        val reason = rawReason.trim()
        if (reason.isEmpty() || reason.length > 500) {
            throw ValidationException("reason", "Причина должна содержать от 1 до 500 символов")
        }
        val now = clock.instant()
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw ValidationException("expiresAt", "Дата окончания должна быть в будущем")
        }
        return restrictions.upsert(
            UserRestriction(
                id = UUID.randomUUID(),
                userId = userId,
                type = type,
                reason = reason,
                createdBy = adminId,
                createdAt = now,
                expiresAt = expiresAt,
            ),
        )
    }

    fun removeRestriction(userId: UUID, type: UserRestrictionType) {
        if (users.findById(userId).isEmpty) {
            throw UserNotFoundException("Аккаунт не найден")
        }
        restrictions.delete(userId, type)
    }
}
