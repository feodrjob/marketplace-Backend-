package catalog.domain.service

import catalog.common.enums.ProductStatus
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerProductQuery
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryProductRepository
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductAccessDeniedException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ManagedProductReaderTest {
    private val categories = InMemoryCategoryRepository()
    private val products = InMemoryProductRepository()
    private val reader = ManagedProductReader(products, categories)
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000031")
    private val other = UUID.fromString("00000000-0000-0000-0000-000000000032")
    private val books = UUID.fromString("00000000-0000-0000-0000-000000000051")
    private val auto = UUID.fromString("00000000-0000-0000-0000-000000000052")
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000061")
    private val seller = CatalogActor(sellerId, CatalogRole.SELLER)
    private val admin = CatalogActor(other, CatalogRole.ADMIN)

    @Test
    @DisplayName("Кабинет фильтрует свои товары и отказывает чужой роли")
    fun filtersOwnAndAdminLists() {
        categories.save(CategoryModel(books, null, "Books", "books", 0, true))
        categories.save(CategoryModel(auto, null, "Auto", "auto", 1, true))
        products.save(product(productId, sellerId, books, ProductStatus.ACTIVE, Instant.parse("2026-12-02T00:00:00Z")))
        products.save(product(UUID.randomUUID(), other, auto, ProductStatus.HIDDEN, Instant.parse("2026-12-01T00:00:00Z")))

        assertEquals(productId, reader.get(seller, productId).id)
        assertEquals(productId, reader.get(admin, productId).id)
        assertThrows(ManagedProductNotFoundException::class.java) { reader.get(seller, UUID.randomUUID()) }
        assertThrows(ProductAccessDeniedException::class.java) { reader.get(seller, products.findAll().first { it.sellerId == other }.id) }

        val own = reader.own(seller, SellerProductQuery(setOf(books), emptySet(), setOf(ProductStatus.ACTIVE)))
        assertEquals(1, own.size)
        assertEquals(0, reader.own(seller, SellerProductQuery(emptySet(), setOf("missing"))).size)
        assertEquals(1, reader.ownPage(seller, SellerProductQuery.all(), 0, 20).total)
        assertEquals(0, reader.ownPage(seller, SellerProductQuery(emptySet(), setOf("missing")), 0, 20).total)
        assertThrows(ProductAccessDeniedException::class.java) { reader.own(admin, SellerProductQuery.all()) }
        assertThrows(ProductAccessDeniedException::class.java) { reader.ownPage(admin, SellerProductQuery.all(), 0, 20) }

        val all = reader.all(admin, AdminProductQuery(setOf(ProductStatus.HIDDEN), setOf(other), emptySet(), emptySet()))
        assertEquals(1, all.size)
        assertEquals(2, reader.allPage(admin, AdminProductQuery.all(), 0, 20).total)
        assertEquals(1, reader.allPage(admin, AdminProductQuery(emptySet(), emptySet(), setOf(books), setOf("books")), 0, 20).total)
        assertEquals(0, reader.allPage(admin, AdminProductQuery(emptySet(), emptySet(), setOf(auto), setOf("books")), 0, 20).total)
        assertEquals(0, reader.allPage(admin, AdminProductQuery(emptySet(), emptySet(), emptySet(), setOf("none")), 0, 20).total)
        val intersected = reader.all(
            admin,
            AdminProductQuery(emptySet(), emptySet(), setOf(books), setOf("books")),
        )
        assertEquals(1, intersected.size)
        assertEquals(0, reader.all(admin, AdminProductQuery(emptySet(), emptySet(), setOf(auto), setOf("books"))).size)
        assertThrows(ProductAccessDeniedException::class.java) { reader.all(seller, AdminProductQuery.all()) }
        assertThrows(ProductAccessDeniedException::class.java) { reader.allPage(seller, AdminProductQuery.all(), 0, 20) }

        val page = products.findManaged(
            catalog.domain.repository.ManagedProductFilter(sellerIds = setOf(sellerId), statuses = setOf(ProductStatus.ACTIVE)),
            0,
            1,
        )
        assertEquals(1, page.total)
        val emptyFilter = products.findManaged(catalog.domain.repository.ManagedProductFilter(), 5, 10)
        assertEquals(0, emptyFilter.items.size)
        assertEquals(2, emptyFilter.total)
    }

    private fun product(id: UUID, owner: UUID, category: UUID, status: ProductStatus, created: Instant) = ProductModel(
        id, owner, category, "Item", null, 10, status, 1, emptyList(), created, created,
    )
}
