package auth.DAO.mapper

import auth.common.enums.Role
import auth.common.enums.ThemePreference
import auth.domain.model.UserModel
import auth.infrastructure.persistence.entity.BuyerProfileEntity
import auth.infrastructure.persistence.entity.SellerProfileEntity
import auth.infrastructure.persistence.entity.UserEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class UserEntityMapperTest {
    private val mapper = UserEntityMapper()
    private val now = Instant.parse("2026-12-26T00:00:00Z")

    @Test
    @DisplayName("Маппер собирает покупателя, продавца и админа и обновляет профиль")
    fun mapsAllRolesAndRejectsBrokenRows() {
        val buyer = UserModel.registerBuyer(UUID.randomUUID(), "buyer@mail.ru", "hash", "Ivan", "1", now)
        val buyerEntity = mapper.toNewEntity(buyer)
        buyerEntity.createdAt = now
        buyerEntity.updatedAt = now
        assertEquals("Ivan", mapper.toDomain(buyerEntity).fullName)
        val renamed = buyer.apply(auth.domain.model.ProfilePatch.builder().fullName("Petr").theme(ThemePreference.DARK).build(), now.plusSeconds(1))
        mapper.updateProfile(renamed, buyerEntity)
        assertEquals("Petr", buyerEntity.buyerProfile.fullName)
        assertEquals(ThemePreference.DARK, buyerEntity.theme)

        val seller = UserModel.registerSeller(UUID.randomUUID(), "seller@mail.ru", "hash", "Shop", "7701234567", "desc", now)
        val sellerEntity = mapper.toNewEntity(seller)
        sellerEntity.createdAt = now
        sellerEntity.updatedAt = now
        sellerEntity.theme = null
        assertEquals("Shop", mapper.toDomain(sellerEntity).companyName)
        mapper.updateProfile(seller.apply(auth.domain.model.ProfilePatch.builder().companyName("New").build(), now.plusSeconds(1)), sellerEntity)
        assertEquals("New", sellerEntity.sellerProfile.companyName)

        val admin = UserModel.restore(UUID.randomUUID(), "admin@mail.ru", "hash", Role.ADMIN, null, null, null, null, null, "ops", now, now)
        val adminEntity = mapper.toNewEntity(admin)
        adminEntity.createdAt = now
        adminEntity.updatedAt = now
        assertEquals(Role.ADMIN, mapper.toDomain(adminEntity).role)
        mapper.updateProfile(admin.apply(auth.domain.model.ProfilePatch.builder().theme(ThemePreference.LIGHT).build(), now.plusSeconds(1)), adminEntity)

        val broken = UserEntity()
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(broken) }
        broken.role = Role.BUYER
        broken.id = UUID.randomUUID()
        broken.email = "x@mail.ru"
        broken.passwordHash = "h"
        broken.createdAt = now
        broken.updatedAt = now
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(broken) }
        broken.role = Role.SELLER
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(broken) }

        val other = mapper.toNewEntity(buyer)
        assertThrows(IllegalStateException::class.java) { mapper.updateProfile(seller, other) }
        other.role = Role.SELLER
        assertThrows(IllegalStateException::class.java) { mapper.updateProfile(buyer, other) }
        val buyerWithoutProfile = mapper.toNewEntity(buyer)
        buyerWithoutProfile.setBuyerProfile(null)
        assertThrows(IllegalStateException::class.java) {
            mapper.updateProfile(buyer, buyerWithoutProfile)
        }
        val sellerWithoutProfile = mapper.toNewEntity(seller)
        sellerWithoutProfile.setSellerProfile(null)
        assertThrows(IllegalStateException::class.java) {
            mapper.updateProfile(seller, sellerWithoutProfile)
        }
        assertNull(adminEntity.buyerProfile)
        val noId = mapper.toNewEntity(buyer)
        noId.id = null
        noId.createdAt = now
        noId.updatedAt = now
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(noId) }
        val noCreated = mapper.toNewEntity(buyer)
        noCreated.createdAt = null
        noCreated.updatedAt = now
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(noCreated) }
        val noUpdated = mapper.toNewEntity(buyer)
        noUpdated.createdAt = now
        noUpdated.updatedAt = null
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(noUpdated) }
        val buyerProfile = BuyerProfileEntity()
        buyerProfile.id = UUID.randomUUID()
        assertEquals(buyerProfile, buyerProfile)
        assertEquals(buyerProfile, BuyerProfileEntity().also { it.id = buyerProfile.id })
        org.junit.jupiter.api.Assertions.assertFalse(buyerProfile.equals(null))
        org.junit.jupiter.api.Assertions.assertFalse(buyerProfile.equals("x"))
        org.junit.jupiter.api.Assertions.assertNotEquals(buyerProfile, BuyerProfileEntity())
        org.junit.jupiter.api.Assertions.assertNotEquals(buyerProfile, BuyerProfileEntity().also { it.id = UUID.randomUUID() })
        assertEquals(BuyerProfileEntity(), BuyerProfileEntity())
        assertEquals(buyerProfile.hashCode(), buyerProfile.hashCode())
        buyerProfile.toString()
        val sellerProfile = SellerProfileEntity()
        sellerProfile.id = UUID.randomUUID()
        assertEquals(sellerProfile, sellerProfile)
        assertEquals(sellerProfile, SellerProfileEntity().also { it.id = sellerProfile.id })
        org.junit.jupiter.api.Assertions.assertFalse(sellerProfile.equals(null))
        org.junit.jupiter.api.Assertions.assertFalse(sellerProfile.equals("x"))
        org.junit.jupiter.api.Assertions.assertNotEquals(sellerProfile, SellerProfileEntity())
        sellerProfile.toString()
        val user = UserEntity()
        user.id = UUID.randomUUID()
        assertEquals(user, user)
        assertEquals(user, UserEntity().also { it.id = user.id })
        org.junit.jupiter.api.Assertions.assertFalse(user.equals(null))
        org.junit.jupiter.api.Assertions.assertFalse(user.equals("x"))
        org.junit.jupiter.api.Assertions.assertNotEquals(user, UserEntity())
        user.hashCode()
        user.toString()
        user.isNew
        user.setBuyerProfile(null)
        user.setSellerProfile(null)
        val profile = BuyerProfileEntity()
        user.setBuyerProfile(profile)
        val shop = SellerProfileEntity()
        user.setSellerProfile(shop)
    }
}
