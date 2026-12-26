package auth.DAO.repositoryImpl

import auth.DAO.mapper.UserEntityMapper
import auth.common.enums.Role
import auth.domain.model.UserModel
import auth.exception.EmailAlreadyUsedException
import auth.exception.InnAlreadyUsedException
import auth.infrastructure.persistence.entity.UserEntity
import auth.infrastructure.persistence.repository.UserRepository
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.dao.DataIntegrityViolationException
import java.sql.SQLException
import java.time.Instant
import java.util.Optional
import java.util.UUID

class UserModelRepositoryImplTest {
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val mapper = UserEntityMapper()

    @Test
    @DisplayName("Сохранение переводит ограничения email и ИНН в доменные конфликты")
    fun translatesUniqueConstraints() {
        val entities = mock(UserRepository::class.java)
        val repository = UserModelRepositoryImpl(entities, mapper)
        val buyer = UserModel.registerBuyer(UUID.randomUUID(), "b@mail.ru", "hash", "Ivan", null, now)
        `when`(entities.findById(buyer.id)).thenReturn(Optional.empty())
        doThrow(conflict("users_email_key")).`when`(entities).saveAndFlush(any())
        assertThrows(EmailAlreadyUsedException::class.java) { repository.save(buyer) }

        val seller = UserModel.registerSeller(UUID.randomUUID(), "s@mail.ru", "hash", "Shop", "7701234567", null, now)
        `when`(entities.findById(seller.id)).thenReturn(Optional.empty())
        doThrow(conflict("seller_profiles_inn_key")).`when`(entities).saveAndFlush(any())
        assertThrows(InnAlreadyUsedException::class.java) { repository.save(seller) }

        val admin = UserModel.restore(UUID.randomUUID(), "a@mail.ru", "hash", Role.ADMIN, null, null, null, null, null, null, now, now)
        `when`(entities.findById(admin.id)).thenReturn(Optional.empty())
        doThrow(DataIntegrityViolationException("other")).`when`(entities).saveAndFlush(any())
        assertThrows(DataIntegrityViolationException::class.java) { repository.save(admin) }
        doThrow(DataIntegrityViolationException("nested", RuntimeException("no constraint"))).`when`(entities).saveAndFlush(any())
        assertThrows(DataIntegrityViolationException::class.java) { repository.save(admin) }
    }

    @Test
    @DisplayName("Чтение и успешное сохранение проходят через маппер")
    fun readsAndSavesThroughMapper() {
        val entities = mock(UserRepository::class.java)
        val repository = UserModelRepositoryImpl(entities, mapper)
        val buyer = UserModel.registerBuyer(UUID.randomUUID(), "b@mail.ru", "hash", "Ivan", "1", now)
        val stored = persisted(buyer)
        `when`(entities.findById(buyer.id)).thenReturn(Optional.of(stored))
        `when`(entities.findByEmail(buyer.email)).thenReturn(Optional.of(stored))
        `when`(entities.existsByEmail(buyer.email)).thenReturn(true)
        assertEquals(buyer.email, repository.findById(buyer.id).orElseThrow().email)
        assertEquals(buyer.id, repository.findByEmail(buyer.email).orElseThrow().id)
        assertEquals(true, repository.existsByEmail(buyer.email))

        `when`(entities.findById(buyer.id)).thenReturn(Optional.empty())
        doAnswer { invocation ->
            val entity = invocation.getArgument<UserEntity>(0)
            entity.createdAt = now
            entity.updatedAt = now
            entity
        }.`when`(entities).saveAndFlush(any())
        assertEquals("Ivan", repository.save(buyer).fullName)

        `when`(entities.findById(buyer.id)).thenReturn(Optional.of(stored))
        val renamed = buyer.apply(auth.domain.model.ProfilePatch.builder().fullName("Petr").build(), now.plusSeconds(1))
        assertEquals("Petr", repository.save(renamed).fullName)
    }

    private fun persisted(user: UserModel): UserEntity {
        val entity = mapper.toNewEntity(user)
        entity.createdAt = user.createdAt
        entity.updatedAt = user.updatedAt
        return entity
    }

    private fun conflict(name: String) = DataIntegrityViolationException(
        "dup",
        ConstraintViolationException("dup", SQLException("dup"), name),
    )
}
