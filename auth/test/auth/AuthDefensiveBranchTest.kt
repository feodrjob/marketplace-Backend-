package auth

import auth.DAO.repositoryImpl.SellerDirectoryImpl
import auth.DAO.repositoryImpl.UserRestrictionRepositoryImpl
import auth.common.enums.AccountStatus
import auth.common.enums.Role
import auth.common.enums.ThemePreference
import auth.common.enums.UserRestrictionType
import auth.domain.model.ProfilePatch
import auth.domain.model.TokenSettings
import auth.domain.model.TokenUse
import auth.domain.model.UserModel
import auth.domain.model.UserRestriction
import auth.domain.model.UserRestrictionState
import auth.domain.repository.UserModelRepository
import auth.domain.repository.UserRestrictionRepository
import auth.domain.service.IdGenerator
import auth.domain.service.InnPolicy
import auth.domain.service.JwtTokenService
import auth.domain.service.UserRestrictionService
import auth.domain.service.UserService
import auth.exception.InvalidInnException
import auth.exception.InvalidTokenException
import auth.exception.UserNotFoundException
import auth.infrastructure.persistence.entity.BuyerProfileEntity
import auth.infrastructure.persistence.entity.SellerProfileEntity
import auth.infrastructure.persistence.entity.UserEntity
import auth.infrastructure.persistence.repository.UserRestrictionJpaRepository
import auth.web.controller.AdminUserController
import auth.web.controller.InternalUserRestrictionsController
import auth.web.controller.InvalidSellerQuery
import auth.web.controller.UserController
import auth.web.controller.parseSellerDirectoryQuery
import auth.web.dto.error.ProblemResponse
import auth.web.dto.user.ApplyRestrictionRequest
import auth.web.dto.user.UserProfileResponse
import auth.web.mapper.AuthDtoMapper
import io.jsonwebtoken.JwtBuilder
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer
import org.springframework.beans.factory.ObjectProvider
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.util.LinkedMultiValueMap
import java.lang.reflect.Proxy
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Date
import java.util.Optional
import java.util.UUID

/** Ветки auth на неполных данных: пустые ответы базы, ошибки без текста, урезанные JWT. */
class AuthDefensiveBranchTest {
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val userId = UUID.fromString("00000000-0000-0000-0000-000000000020")
    private val request = MockHttpServletRequest("GET", "/api/v1/admin/users")
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!".toByteArray()

    @Test
    @DisplayName("Админ: пустой COUNT, тема по умолчанию и пользователь без состояния")
    fun adminListAndCardHandleEmptyAnswers() {
        val noStates = mock(UserRestrictionService::class.java, Answer<Any?> { emptyMap<UUID, UserRestrictionState>() })
        val empty = AdminUserController(jdbc(), noStates).listUsers(null, null, null, 0, 20)
        assertEquals(0L, empty.total)
        assertTrue(empty.items.isEmpty())

        val active = mock(UserRestrictionService::class.java, Answer<Any?> { call ->
            if (call.method.name == "getState") UserRestrictionState(userId, AccountStatus.ACTIVE, emptyList()) else emptyMap<UUID, Any>()
        })
        for ((stored, theme) in listOf(null to ThemePreference.SYSTEM, "DARK" to ThemePreference.DARK)) {
            val controller = AdminUserController(jdbc(userRow(stored)), active)
            assertEquals(theme, controller.listUsers(null, null, null, 0, 20).items.single().theme)
            assertEquals(theme, (controller.getUser(userId, request).body as UserProfileResponse).theme)
        }
        assertEquals(404, AdminUserController(jdbc(), active).getUser(userId, request).statusCode.value())
    }

    @Test
    @DisplayName("Аккаунт не найден: ответ 404 с запасным текстом")
    fun missingAccountUsesFallbackText() {
        val missing = mock(UserRestrictionService::class.java, Answer<Any?> { throw UserNotFoundException(null) })
        val admin = AdminUserController(jdbc(), missing)
        val internal = InternalUserRestrictionsController(missing, "secret")
        val body = ApplyRestrictionRequest(UserRestrictionType.LOGIN, "спам")
        val answers = listOf(
            admin.getUser(userId, request),
            admin.applyRestriction(userId, body, null, request),
            admin.removeRestriction(userId, UserRestrictionType.LOGIN, request),
            internal.getRestrictions("secret", userId, request),
        )
        for (answer in answers) {
            assertEquals(404, answer.statusCode.value())
            assertEquals("Аккаунт не найден", (answer.body as ProblemResponse).detail)
        }
        for (supplied in listOf(null, "wrong")) {
            assertEquals(403, internal.getRestrictions(supplied, userId, request).statusCode.value())
        }
        assertEquals(403, InternalUserRestrictionsController(missing, " ").getRestrictions("secret", userId, request).statusCode.value())
    }

    @Test
    @DisplayName("Поиск продавцов: параметры без значения, границы и пустой COUNT")
    fun sellerDirectoryHandlesBoundaries() {
        fun params(name: String, value: String?): LinkedMultiValueMap<String, String> {
            @Suppress("UNCHECKED_CAST")
            val values = mutableListOf(value) as MutableList<String>
            return LinkedMultiValueMap<String, String>().apply { put(name, values) }
        }
        assertEquals("", parseSellerDirectoryQuery(params("q", null)).query)
        for ((name, value) in listOf("page" to null, "page" to "x", "page" to "-1", "size" to "0", "size" to "101", "other" to "1")) {
            assertThrows(InvalidSellerQuery::class.java, { parseSellerDirectoryQuery(params(name, value)) }, "$name=$value")
        }
        val directory = SellerDirectoryImpl(jdbc())
        assertEquals(0L, directory.search("", 0, 20).total)
        assertEquals(0L, directory.searchPublic("", 0, 20).total)
    }

    @Test
    @DisplayName("Ограничения: запрет отзывов не считается баном, пустой список не идёт в базу")
    fun reviewRestrictionIsNotBan() {
        val user = UserModel.registerBuyer(userId, "buyer@mail.ru", "hash", "Иван", "1", now)
        val users = mock(UserModelRepository::class.java)
        `when`(users.findById(userId)).thenReturn(Optional.of(user))
        val restrictions = mock(UserRestrictionRepository::class.java)
        val reviews = UserRestriction(UUID.randomUUID(), userId, UserRestrictionType.REVIEWS, "спам", null, now, null)
        `when`(restrictions.findActiveByUserId(userId, now)).thenReturn(listOf(reviews))
        val service = UserRestrictionService(users, restrictions, clock)
        assertEquals(AccountStatus.ACTIVE, service.getState(userId).status)

        val jpa = mock(UserRestrictionJpaRepository::class.java)
        assertTrue(UserRestrictionRepositoryImpl(jpa).findActiveByUserIds(emptyList(), now).isEmpty())
        verifyNoInteractions(jpa)

        val provider = mock(ObjectProvider::class.java, Answer<Any?> { service })
        @Suppress("UNCHECKED_CAST")
        fun profile(id: UUID?) = UserController(
            mock(UserService::class.java),
            mock(AuthDtoMapper::class.java, Answer<Any?> { UserProfileResponse.builder().id(id).build() }),
            provider as ObjectProvider<UserRestrictionService>,
        ).getCurrentUser("Bearer token").body!!
        assertEquals("спам", profile(userId).restrictions.single().reason)
        assertTrue(profile(null).restrictions.isEmpty())
    }

    @Test
    @DisplayName("JWT без subject, почты, роли, срока или назначения отклоняется")
    fun incompleteTokensAreRejected() {
        val service = JwtTokenService(TokenSettings.marketplaceDefaults(secret), clock, IdGenerator { UUID.randomUUID() })
        fun token(skip: String): String {
            val builder: JwtBuilder = Jwts.builder().issuer(TokenSettings.ISSUER).id("1")
            if (skip != "subject") builder.subject(userId.toString())
            if (skip != "email") builder.claim("email", "buyer@mail.ru")
            if (skip != "role") builder.claim("role", "ROLE_BUYER")
            if (skip != "token_use") builder.claim("token_use", "ACCESS")
            if (skip != "expiration") builder.expiration(Date.from(now.plusSeconds(60)))
            return builder.signWith(Keys.hmacShaKeyFor(secret)).compact()
        }
        assertEquals(userId, service.verify(token("nothing"), TokenUse.ACCESS).userId)
        for (skip in listOf("subject", "email", "role", "token_use", "expiration")) {
            assertThrows(InvalidTokenException::class.java, { service.verify(token(skip), TokenUse.ACCESS) }, skip)
        }
    }

    @Test
    @DisplayName("Профиль: изменение одного поля, обязательные поля роли и символ перед нулём в ИНН")
    fun profileChangesAndRequiredFields() {
        val buyer = UserModel.registerBuyer(userId, "buyer@mail.ru", "hash", "Иван", "1", now)
        assertEquals(ThemePreference.DARK, buyer.apply(ProfilePatch.builder().theme(ThemePreference.DARK).build(), now).theme)
        assertEquals("Пётр", buyer.apply(ProfilePatch.builder().fullName("Пётр").build(), now).fullName)
        val seller = UserModel.registerSeller(userId, "seller@mail.ru", "hash", "Shop", "7701234567", "текст", now)
        assertEquals("новый", seller.apply(ProfilePatch.builder().description("новый").build(), now).description)
        assertEquals("Shop 2", seller.apply(ProfilePatch.builder().companyName("Shop 2").build(), now).companyName)
        assertSame(seller, seller.apply(ProfilePatch.builder().companyName("Shop").build(), now))

        assertThrows(IllegalArgumentException::class.java) {
            UserModel.registerSeller(userId, "seller@mail.ru", "hash", null, "7701234567", null, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UserModel.registerSeller(userId, "seller@mail.ru", "hash", "Shop", null, null, now)
        }
        assertThrows(InvalidInnException::class.java) { InnPolicy().canonicalize("770123456-") }

        val single = listOf(
            ProfilePatch.builder().fullName(null), ProfilePatch.builder().phone(null), ProfilePatch.builder().companyName(null),
            ProfilePatch.builder().description(null), ProfilePatch.builder().inn(null), ProfilePatch.builder().theme(null),
        )
        assertTrue(single.all { it.build().hasAnyField() })
    }

    @Test
    @DisplayName("Сущности равны только с одинаковым id, builder ставит тему и статус по умолчанию")
    fun entitiesCompareByIdAndBuildersUseDefaults() {
        val factories = listOf<(UUID?) -> Any>(
            { id -> UserEntity().apply { this.id = id } },
            { id -> BuyerProfileEntity().apply { this.id = id } },
            { id -> SellerProfileEntity().apply { this.id = id } },
        )
        for (create in factories) {
            val entity = create(userId)
            assertTrue(entity == entity)
            assertEquals(entity, create(userId))
            assertEquals(entity.hashCode(), create(userId).hashCode())
            assertNotEquals(entity, create(UUID.randomUUID()))
            assertNotEquals(entity, create(null))
            assertNotEquals(create(null), entity)
            assertEquals(create(null), create(null))
            assertFalse(entity.equals("другой тип"))
            assertFalse(entity.equals(null))
        }

        assertEquals(ThemePreference.SYSTEM, UserEntity.builder().build().theme)
        assertEquals(ThemePreference.DARK, UserEntity.builder().theme(ThemePreference.DARK).newEntity(false).build().theme)
        val defaults = UserProfileResponse.builder().build()
        assertEquals(AccountStatus.ACTIVE, defaults.status)
        assertEquals(ThemePreference.SYSTEM, defaults.theme)
        val explicit = UserProfileResponse.builder().status(AccountStatus.BANNED).theme(ThemePreference.LIGHT).restrictions(emptyList()).build()
        assertEquals(AccountStatus.BANNED, explicit.status)
        assertEquals(ThemePreference.LIGHT, explicit.theme)
    }

    private fun userRow(theme: String?): Map<String, Any?> = mapOf(
        "id" to userId, "email" to "buyer@mail.ru", "role_text" to Role.BUYER.name, "theme" to theme,
        "created_at" to Timestamp.from(now), "updated_at" to Timestamp.from(now),
    )

    /** JdbcTemplate без базы: COUNT пустой, строки задаёт тест. */
    private fun jdbc(vararg rows: Map<String, Any?>): JdbcTemplate = mock(JdbcTemplate::class.java, Answer<Any?> { call ->
        val reader = call.arguments.getOrNull(1)
        when {
            call.method.name == "queryForObject" -> null
            reader is RowMapper<*> -> rows.mapIndexed { index, row -> reader.mapRow(resultSet(row), index) }
            else -> RETURNS_DEFAULTS.answer(call)
        }
    })

    private fun resultSet(row: Map<String, Any?>): ResultSet =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ResultSet::class.java)) { _, _, arguments -> row[arguments?.firstOrNull()] } as ResultSet
}
