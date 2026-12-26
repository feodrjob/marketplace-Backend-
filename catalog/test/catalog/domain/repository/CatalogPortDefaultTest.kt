package catalog.domain.repository

import catalog.DAO.mapper.CategoryEntityMapper
import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerShop
import catalog.exception.InvalidProductCommandException
import catalog.infrastructure.persistence.entity.CategoryEntity
import catalog.web.dto.SaveProductRequest
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.UUID

class CatalogPortDefaultTest {
    @Test
    @DisplayName("Значения портов каталога и слишком длинный список фото")
    fun coversDefaultsAndMediaLimit() {
        val lookup = object : SellerShopLookup {
            override fun findBySellerId(sellerId: UUID): SellerShop? = null
        }
        assertEquals(0, lookup.searchPublic("shop", 1, 5).total)
        val products = object : ProductRepository {
            private val item = ProductModel(
                UUID.fromString("00000000-0000-0000-0000-000000000061"),
                UUID.fromString("00000000-0000-0000-0000-000000000031"),
                UUID.fromString("00000000-0000-0000-0000-000000000051"),
                "Book", null, 10, ProductStatus.ACTIVE, 1, emptyList(),
                Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"),
            )
            override fun findAll() = listOf(item)
            override fun findById(id: UUID) = item.takeIf { it.id == id }
        }
        assertEquals(1, products.findAllByIds(listOf(products.findAll().first().id, UUID.randomUUID())).size)
        assertEquals(1, products.findManaged(ManagedProductFilter(statuses = setOf(ProductStatus.ACTIVE)), 0, 10).total)
        assertEquals(0, products.findManaged(ManagedProductFilter(sellerIds = setOf(UUID.randomUUID())), 0, 10).total)
        assertThrows(IllegalStateException::class.java) { CategoryEntityMapper().toDomain(CategoryEntity()) }
        assertThrows(InvalidProductCommandException::class.java) {
            SaveProductRequest(
                title = "Book",
                price = 10,
                categoryId = UUID.randomUUID(),
                mediaIds = List(11) { UUID.randomUUID() },
            ).draft()
        }
    }
}
