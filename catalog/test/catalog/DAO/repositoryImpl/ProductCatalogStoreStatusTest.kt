package catalog.DAO.repositoryImpl

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductModel
import catalog.exception.ProductStockConflictException
import catalog.infrastructure.persistence.repository.DatabaseUnitTestConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import java.time.Instant
import java.util.UUID

/** Как остаток меняет статус товара: в витрину возвращается только товар, скрытый из-за нуля. */
@Import(ProductCatalogStoreImpl::class)
class ProductCatalogStoreStatusTest : DatabaseUnitTestConfiguration() {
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
    @DisplayName("Изменение остатка: без значения, до нуля и с нуля в разных статусах")
    fun updateStockKeepsManualStatuses() {
        fun after(status: ProductStatus, from: Int, to: Int?) = store.updateStock(saved(status, from), to, null, now).status
        assertEquals(ProductStatus.ACTIVE, after(ProductStatus.ACTIVE, 3, null))
        assertEquals(ProductStatus.HIDDEN, after(ProductStatus.ACTIVE, 3, 0))
        assertEquals(ProductStatus.REJECTED, after(ProductStatus.REJECTED, 3, 0))
        assertEquals(ProductStatus.HIDDEN, after(ProductStatus.HIDDEN, 0, 0))
        assertEquals(ProductStatus.ACTIVE, after(ProductStatus.HIDDEN, 0, 2))
        assertEquals(ProductStatus.REJECTED, after(ProductStatus.REJECTED, 0, 2))
        assertEquals(ProductStatus.HIDDEN, after(ProductStatus.HIDDEN, 1, 2))
    }

    @Test
    @DisplayName("Резерв: скрытый товар недоступен, частичный резерв оставляет товар активным")
    fun reserveChecksStatusAndKeepsActive() {
        val hidden = saved(ProductStatus.HIDDEN, 5)
        assertThrows(ProductStockConflictException::class.java) {
            store.reserveStock(mapOf(hidden to 1), setOf(categoryId), now)
        }
        val reserved = store.reserveStock(mapOf(saved(ProductStatus.ACTIVE, 5) to 2), setOf(categoryId), now).single()
        assertEquals(3, reserved.remainingStock)
        assertEquals(ProductStatus.ACTIVE, reserved.status)
    }

    @Test
    @DisplayName("Возврат остатка не публикует товар, который скрыли вручную")
    fun releaseKeepsManuallyHiddenProduct() {
        val active = saved(ProductStatus.ACTIVE, 1)
        val manuallyHidden = saved(ProductStatus.HIDDEN, 1)
        val soldOut = saved(ProductStatus.HIDDEN, 0)
        val untouched = saved(ProductStatus.HIDDEN, 0)
        store.releaseStock(mapOf(active to 1, manuallyHidden to 1, soldOut to 1, untouched to 0), now)
        assertEquals("ACTIVE", status(active))
        assertEquals("HIDDEN", status(manuallyHidden))
        assertEquals("ACTIVE", status(soldOut))
        assertEquals("HIDDEN", status(untouched))
    }

    private fun saved(status: ProductStatus, stock: Int): UUID {
        val id = UUID.randomUUID()
        store.save(ProductModel(id, sellerId, categoryId, "Книга", null, 10, status, stock, emptyList(), now, now))
        return id
    }

    private fun status(id: UUID): String? =
        jdbcTemplate.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, id)
}
