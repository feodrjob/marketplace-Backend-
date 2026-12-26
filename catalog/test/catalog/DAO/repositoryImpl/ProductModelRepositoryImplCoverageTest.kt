package catalog.DAO.repositoryImpl

import catalog.DAO.mapper.ProductEntityMapper
import catalog.common.enums.ProductStatus
import catalog.domain.repository.ManagedProductFilter
import catalog.infrastructure.persistence.repository.DatabaseUnitTestConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Import(ProductModelRepositoryImpl::class, ProductEntityMapper::class)
class ProductModelRepositoryImplCoverageTest : DatabaseUnitTestConfiguration() {
    @Autowired
    private lateinit var products: ProductModelRepositoryImpl

    private val categoryId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")

    @BeforeEach
    fun seed() {
        jdbcTemplate.update(
            "INSERT INTO catalog.categories (id, name, slug, sort_order, is_active) VALUES (?, ?, ?, ?, ?)",
            categoryId, "Books", "books", 1, true,
        )
    }

    @Test
    @DisplayName("JPA-адаптер читает пачку, кабинет и пустую страницу за концом")
    fun readsBatchManagedAndEmptyTail() {
        assertTrue(products.findAllByIds(emptyList()).isEmpty())
        val first = insert("One", ProductStatus.ACTIVE, Instant.parse("2026-12-01T00:00:00Z"))
        val second = insert("Two", ProductStatus.HIDDEN, Instant.parse("2026-12-02T00:00:00Z"))
        assertEquals(2, products.findAllByIds(listOf(first, second, UUID.randomUUID())).size)
        assertEquals(2, products.findManaged(ManagedProductFilter(), 0, 10).total)
        assertEquals(1, products.findManaged(ManagedProductFilter(statuses = setOf(ProductStatus.HIDDEN)), 0, 10).items.size)
        assertEquals(0, products.findManaged(ManagedProductFilter(sellerIds = setOf(UUID.randomUUID())), 0, 10).total)
        val tail = products.findManaged(ManagedProductFilter(), 5, 10)
        assertEquals(2, tail.total)
        assertTrue(tail.items.isEmpty())
        assertEquals(first, products.findById(first)?.id)
    }

    private fun insert(title: String, status: ProductStatus, createdAt: Instant): UUID {
        val id = UUID.randomUUID()
        val timestamp = Timestamp.from(createdAt)
        jdbcTemplate.update(
            """
            INSERT INTO catalog.products
                (id, seller_id, category_id, title, price, stock, status, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            id, sellerId, categoryId, title, 10L, 2, status.name, timestamp, timestamp,
        )
        return id
    }
}
