package catalog.domain.repository

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductModel
import catalog.domain.repository.ManagedProductFilter
import catalog.domain.support.InMemoryProductRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ProductRepositoryDefaultTest {
    @Test
    @DisplayName("findAllByIds пропускает отсутствующие товары")
    fun findAllByIdsSkipsMissing() {
        val repo = InMemoryProductRepository()
        val id = UUID.fromString("00000000-0000-0000-0000-000000000061")
        val seller = UUID.fromString("00000000-0000-0000-0000-000000000031")
        val category = UUID.fromString("00000000-0000-0000-0000-000000000051")
        repo.save(
            ProductModel(
                id, seller, category, "Phone", null, 10, ProductStatus.ACTIVE, 1, emptyList(),
                Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"),
            ),
        )
        val found = repo.findAllByIds(listOf(id, UUID.randomUUID()))
        assertEquals(listOf(id), found.map { it.id })
    }

    @Test
    @DisplayName("findManaged фильтрует продавца, категорию и статус и режет страницу")
    fun findManagedFiltersAndPages() {
        val repo = InMemoryProductRepository()
        val seller = UUID.fromString("00000000-0000-0000-0000-000000000031")
        val other = UUID.fromString("00000000-0000-0000-0000-000000000032")
        val books = UUID.fromString("00000000-0000-0000-0000-000000000051")
        val auto = UUID.fromString("00000000-0000-0000-0000-000000000052")
        val first = UUID.fromString("00000000-0000-0000-0000-000000000061")
        val second = UUID.fromString("00000000-0000-0000-0000-000000000062")
        repo.save(product(first, seller, books, ProductStatus.ACTIVE, Instant.parse("2026-12-02T00:00:00Z")))
        repo.save(product(second, other, auto, ProductStatus.HIDDEN, Instant.parse("2026-12-01T00:00:00Z")))

        val all = repo.findManaged(ManagedProductFilter(), 0, 10)
        assertEquals(listOf(first, second), all.items.map { it.id })
        assertEquals(2, all.total)
        assertEquals(listOf(first), repo.findManaged(ManagedProductFilter(sellerIds = setOf(seller)), 0, 10).items.map { it.id })
        assertEquals(listOf(second), repo.findManaged(ManagedProductFilter(categoryIds = setOf(auto)), 0, 10).items.map { it.id })
        assertEquals(listOf(first), repo.findManaged(ManagedProductFilter(statuses = setOf(ProductStatus.ACTIVE)), 0, 10).items.map { it.id })
        assertEquals(0, repo.findManaged(ManagedProductFilter(sellerIds = setOf(seller), categoryIds = setOf(auto)), 0, 10).total)
        val page = repo.findManaged(ManagedProductFilter(), 1, 1)
        assertEquals(listOf(second), page.items.map { it.id })
        assertEquals(0, repo.findManaged(ManagedProductFilter(), 5, 10).items.size)
    }

    private fun product(id: UUID, seller: UUID, category: UUID, status: ProductStatus, created: Instant) = ProductModel(
        id, seller, category, "Item", null, 10, status, 1, emptyList(), created, created,
    )
}
