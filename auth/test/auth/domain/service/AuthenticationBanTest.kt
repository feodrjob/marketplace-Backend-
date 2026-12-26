package auth.domain.service

import auth.common.enums.UserRestrictionType
import auth.domain.mapper.UserProfileMapper
import auth.domain.model.RegisterBuyerCommand
import auth.domain.model.SignInCommand
import auth.domain.model.TokenPair
import auth.domain.model.UserModel
import auth.domain.model.UserRestriction
import auth.domain.repository.BonusWalletOpener
import auth.domain.repository.UserModelRepository
import auth.domain.repository.UserRestrictionRepository
import auth.exception.AccountBannedException
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Optional
import java.util.UUID

class AuthenticationBanTest {
    @Test
    @DisplayName("Активный запрет LOGIN останавливает вход и регистрацию")
    fun rejectsBannedBuyer() {
        val now = Instant.parse("2026-12-26T00:00:00Z")
        val users = MemoryUsers()
        val restrictions = object : UserRestrictionRepository {
            override fun findActiveByUserId(userId: UUID, now: Instant) = emptyList<UserRestriction>()
            override fun findActiveByUserIds(userIds: Collection<UUID>, now: Instant) = emptyMap<UUID, List<UserRestriction>>()
            override fun findActiveByUserIdAndType(userId: UUID, type: UserRestrictionType, now: Instant) =
                UserRestriction(UUID.randomUUID(), userId, type, "spam", null, now, null)
            override fun upsert(restriction: UserRestriction) = restriction
            override fun delete(userId: UUID, type: UserRestrictionType) = Unit
        }
        val encoder = object : PasswordEncoder {
            override fun encode(rawPassword: CharSequence?) = "h:$rawPassword"
            override fun matches(rawPassword: CharSequence?, encodedPassword: String?) = encodedPassword == "h:$rawPassword"
        }
        val tokens = object : TokenService {
            override fun issue(user: UserModel) = TokenPair("access", "refresh")
            override fun verify(token: String, expectedUse: auth.domain.model.TokenUse) = throw UnsupportedOperationException()
        }
        val service = AuthenticationService(
            users,
            encoder,
            tokens,
            { UUID.randomUUID() },
            Clock.fixed(now, ZoneOffset.UTC),
            EmailPolicy(),
            PasswordPolicy(),
            InnPolicy(),
            UserProfileMapper(),
            restrictions,
            BonusWalletOpener { },
        )
        val legacy = AuthenticationService(
            users, encoder, tokens, { UUID.randomUUID() }, Clock.fixed(now, ZoneOffset.UTC),
            EmailPolicy(), PasswordPolicy(), InnPolicy(), UserProfileMapper(), restrictions,
        )
        assertThrows(AccountBannedException::class.java) {
            service.registerBuyer(RegisterBuyerCommand("buyer@mail.ru", "password-1", "Ivan", null))
        }
        users.saved = UserModel.registerBuyer(UUID.randomUUID(), "buyer@mail.ru", encoder.encode("password-1"), "Ivan", null, now)
        assertThrows(AccountBannedException::class.java) {
            legacy.signIn(SignInCommand("buyer@mail.ru", "password-1"))
        }
    }

    private class MemoryUsers : UserModelRepository {
        var saved: UserModel? = null
        override fun findById(id: UUID) = Optional.ofNullable(saved?.takeIf { it.id == id })
        override fun findByEmail(email: String) = Optional.ofNullable(saved?.takeIf { it.email == email })
        override fun existsByEmail(email: String) = false
        override fun save(user: UserModel): UserModel {
            saved = user
            return user
        }
    }
}
