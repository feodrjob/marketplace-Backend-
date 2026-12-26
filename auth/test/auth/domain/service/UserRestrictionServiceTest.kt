package auth.domain.service

import auth.common.enums.Role
import auth.common.enums.UserRestrictionType
import auth.domain.model.UserModel
import auth.domain.model.UserRestriction
import auth.domain.repository.UserModelRepository
import auth.domain.repository.UserRestrictionRepository
import auth.exception.AccountBannedException
import auth.exception.UserNotFoundException
import auth.exception.ValidationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class UserRestrictionServiceTest {
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val users = MemoryUsers()
    private val restrictions = MemoryRestrictions()
    private val service = UserRestrictionService(users, restrictions, Clock.fixed(now, ZoneOffset.UTC))
    private val userId = UUID.fromString("00000000-0000-0000-0000-000000000021")

    @BeforeEach
    fun seed() {
        users.save(
            UserModel.registerBuyer(userId, "buyer@example.org", "hash", "Ivan", null, now),
        )
    }

    @Test
    @DisplayName("Состояние, бан логина и снятие ограничения")
    fun stateBanAndRemoval() {
        assertEquals("ACTIVE", service.getState(userId).status.name)
        assertTrue(service.getStatesByUserIds(emptyList()).isEmpty())
        service.ensureLoginAllowed(userId)

        val saved = service.applyRestriction(userId, UserRestrictionType.LOGIN, " fraud ", Instant.parse("2027-01-01T00:00:00Z"), userId)
        assertEquals("fraud", saved.reason)
        assertEquals("BANNED", service.getState(userId).status.name)
        assertEquals("BANNED", service.getStatesByUserIds(listOf(userId))[userId]!!.status.name)
        assertThrows(AccountBannedException::class.java) { service.ensureLoginAllowed(userId) }

        service.applyRestriction(userId, UserRestrictionType.REVIEWS, "toxic", null, null)
        assertEquals(2, service.getState(userId).restrictions.size)
        service.removeRestriction(userId, UserRestrictionType.LOGIN)
        service.ensureLoginAllowed(userId)
        assertEquals("ACTIVE", service.getState(userId).status.name)
    }

    @Test
    @DisplayName("Отказы: нет пользователя, пустая причина, прошедшая дата")
    fun rejectsMissingUserAndInvalidPayload() {
        val missing = UUID.randomUUID()
        assertThrows(UserNotFoundException::class.java) { service.getState(missing) }
        assertThrows(UserNotFoundException::class.java) { service.applyRestriction(missing, UserRestrictionType.LOGIN, "x", null, null) }
        assertThrows(UserNotFoundException::class.java) { service.removeRestriction(missing, UserRestrictionType.LOGIN) }
        assertThrows(ValidationException::class.java) { service.applyRestriction(userId, UserRestrictionType.LOGIN, " ", null, null) }
        assertThrows(ValidationException::class.java) { service.applyRestriction(userId, UserRestrictionType.LOGIN, "x".repeat(501), null, null) }
        assertThrows(ValidationException::class.java) { service.applyRestriction(userId, UserRestrictionType.LOGIN, "ok", now, null) }
        val expired = UserRestriction(UUID.randomUUID(), userId, UserRestrictionType.LOGIN, "old", null, now.minusSeconds(10), now.minusSeconds(1))
        assertTrue(!expired.isActiveAt(now))
        assertTrue(expired.copy(expiresAt = null).isActiveAt(now))
        assertTrue(expired.copy(expiresAt = now.plusSeconds(5)).isActiveAt(now))
    }

    private class MemoryUsers : UserModelRepository {
        private val data = ConcurrentHashMap<UUID, UserModel>()
        override fun findById(id: UUID): Optional<UserModel> = Optional.ofNullable(data[id])
        override fun findByEmail(email: String): Optional<UserModel> = Optional.ofNullable(data.values.find { it.email == email })
        override fun existsByEmail(email: String): Boolean = data.values.any { it.email == email }
        override fun save(user: UserModel): UserModel {
            data[user.id] = user
            return user
        }
    }

    private class MemoryRestrictions : UserRestrictionRepository {
        private val data = ConcurrentHashMap<String, UserRestriction>()
        private fun key(userId: UUID, type: UserRestrictionType) = "$userId:$type"
        override fun findActiveByUserId(userId: UUID, now: Instant) =
            data.values.filter { it.userId == userId && it.isActiveAt(now) }
        override fun findActiveByUserIds(userIds: Collection<UUID>, now: Instant) =
            userIds.associateWith { findActiveByUserId(it, now) }.filterValues { it.isNotEmpty() }
        override fun findActiveByUserIdAndType(userId: UUID, type: UserRestrictionType, now: Instant) =
            data[key(userId, type)]?.takeIf { it.isActiveAt(now) }
        override fun upsert(restriction: UserRestriction): UserRestriction {
            data[key(restriction.userId, restriction.type)] = restriction
            return restriction
        }
        override fun delete(userId: UUID, type: UserRestrictionType) {
            data.remove(key(userId, type))
        }
    }
}
