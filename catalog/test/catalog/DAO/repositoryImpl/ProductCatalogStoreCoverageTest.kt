package catalog.DAO.repositoryImpl

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.exception.InvalidProductCommandException
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductStockConflictException
import catalog.infrastructure.persistence.repository.DatabaseUnitTestConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import java.time.Instant
import java.util.UUID

@Import(ProductCatalogStoreImpl::class)
class ProductCatalogStoreCoverageTest : DatabaseUnitTestConfiguration() {
    @Autowired
    private lateinit var store: ProductCatalogStoreImpl

    private val categoryId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val now = Instant.parse("2026-12-26T00:00:00Z")

    @BeforeEach
    fun seedCategory() {
        jdbcTemplate.update(
            "INSERT INTO catalog.categories (id, name, slug, sort_order, is_active) VALUES (?, ?, ?, ?, ?)",
            categoryId, "Books", "books", 1, true,
        )
    }

    @Test
    @DisplayName("Склад JDBC закрывает архив, конфликты резерва, overflow и фото")
    fun coversStockReserveReleaseAndImages() {
        val mediaId = UUID.randomUUID()
        val product = product("Book", 4, ProductStatus.ACTIVE, listOf(mediaId))
        store.save(product)
        store.save(
            ProductModel(
                product.id, sellerId, categoryId, "Book 2", null, 10, ProductStatus.ACTIVE, 4,
                product.images, now, now,
            ),
        )

        val loaded = store.updateStock(product.id, 4, null, now)
        assertEquals(1, loaded.images.size)
        assertEquals(mediaId, loaded.images.single().mediaId)

        assertThrows(ManagedProductNotFoundException::class.java) {
            store.updateStock(UUID.randomUUID(), 1, null, now)
        }
        store.updateStock(product.id, 0, null, now)
        assertEquals(ProductStatus.HIDDEN, status(product.id))
        store.updateStock(product.id, null, 2, now)
        assertEquals(ProductStatus.ACTIVE, status(product.id))
        assertThrows(InvalidProductCommandException::class.java) {
            store.updateStock(product.id, null, -10, now)
        }
        store.updateStock(product.id, Int.MAX_VALUE, null, now)
        assertThrows(InvalidProductCommandException::class.java) {
            store.updateStock(product.id, null, 1, now)
        }

        jdbcTemplate.update("UPDATE catalog.products SET status='ARCHIVED' WHERE id=?", product.id)
        assertThrows(ProductArchivedException::class.java) {
            store.updateStock(product.id, 1, null, now)
        }

        val live = product("Live", 3, ProductStatus.ACTIVE, emptyList())
        store.save(live)
        assertTrue(store.reserveStock(emptyMap(), setOf(categoryId), now).isEmpty())
        assertThrows(ProductStockConflictException::class.java) {
            store.reserveStock(mapOf(UUID.randomUUID() to 1), setOf(categoryId), now)
        }
        assertThrows(ProductStockConflictException::class.java) {
            store.reserveStock(mapOf(live.id to 1), emptySet(), now)
        }
        assertThrows(ProductStockConflictException::class.java) {
            store.reserveStock(mapOf(live.id to 9), setOf(categoryId), now)
        }
        val reserved = store.reserveStock(mapOf(live.id to 3), setOf(categoryId), now)
        assertEquals(ProductStatus.HIDDEN, reserved.single().status)
        store.releaseStock(emptyMap(), now)
        store.releaseStock(mapOf(UUID.randomUUID() to 1), now)
        store.releaseStock(mapOf(live.id to 2), now)
        assertEquals(ProductStatus.ACTIVE, status(live.id))

        store.updateStock(live.id, Int.MAX_VALUE, null, now)
        store.releaseStock(mapOf(live.id to 5), now)
        assertEquals(Int.MAX_VALUE, stock(live.id))

        store.delete(live.id)
        store.delete(product.id)
    }

    private fun product(title: String, stock: Int, status: ProductStatus, mediaIds: List<UUID>): ProductModel {
        val id = UUID.randomUUID()
        return ProductModel(
            id, sellerId, categoryId, title, null, 10, status, stock,
            mediaIds.mapIndexed { index, mediaId -> ProductImageRef(id, mediaId, index) },
            now, now,
        )
    }

    private fun status(id: UUID) = ProductStatus.valueOf(
        jdbcTemplate.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, id)!!,
    )

    private fun stock(id: UUID) =
        jdbcTemplate.queryForObject("SELECT stock FROM catalog.products WHERE id=?", Int::class.java, id)!!
}
