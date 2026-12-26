package catalog.domain.service

import catalog.common.enums.ProductStatus
import catalog.domain.mapper.PublicProductMapper
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.CategoryListingQuery
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductListingQuery
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.SellerShop
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ManagedProductFilter
import catalog.domain.repository.MediaFileLookup
import catalog.domain.repository.OrderHistoryLookup
import catalog.domain.repository.ProductCatalogStore
import catalog.domain.repository.ProductRepository
import catalog.domain.repository.SellerShopLookup
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class CatalogRemainingMethodCoverageTest {
    private val books = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000101")
    private val clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC)

    @Test
    @DisplayName("Сервисы каталога вызывают все публичные методы и порты")
    fun coversPublicServiceAndPortMethods() {
        val categories = InMemoryCategoryRepository()
        val products = InMemoryProductRepository()
        val shops = InMemorySellerShopLookup()
        val media = InMemoryMediaFileLookup()
        val orders = InMemoryOrderHistoryLookup()
        categories.save(CategoryModel(books, null, "Books", "books", 0, true))
        shops.save(SellerShop(sellerId, "Shop", "desc"))
        val product = ProductModel(
            productId, sellerId, books, "Book", "text", 10, ProductStatus.ACTIVE, 2, emptyList(),
            clock.instant(), clock.instant(),
        )
        products.save(product)

        val categoryPort: CategoryRepository = categories
        val productPort: ProductRepository = products
        val shopPort: SellerShopLookup = shops
        val mediaPort: MediaFileLookup = media
        val orderPort: OrderHistoryLookup = orders
        val storePort: ProductCatalogStore = products
        assertEquals(1, categoryPort.findAll().size)
        assertEquals(books, categoryPort.findById(books)?.id)
        assertEquals(1, productPort.findAll().size)
        assertEquals(productId, productPort.findById(productId)?.id)
        assertEquals(1, productPort.findAllByIds(listOf(productId, UUID.randomUUID())).size)
        assertEquals(1, productPort.findManaged(ManagedProductFilter(), 0, 10).total)
        assertEquals("Shop", shopPort.findBySellerId(sellerId)?.companyName)
        assertEquals(1, shopPort.searchPublic("Shop", 0, 10).total)
        assertEquals(0, mediaPort.findByIds(emptyList()).size)
        assertEquals(false, orderPort.hasOrders(productId))
        storePort.save(product)
        storePort.updateStock(productId, 2, null, clock.instant())

        val catalog = PublicCatalogService(
            categories,
            products,
            shops,
            CategoryVisibility(),
            PublicProductMapper(),
            null,
        )
        assertEquals(1, catalog.listCategories(CategoryListingQuery(tree = true, parentId = null)).size)
        assertEquals(1, catalog.listProducts().size)
        assertEquals(1, catalog.listProducts(ProductListingQuery.parse()).total)
        assertEquals("Book", catalog.getProduct(productId).title)
        assertEquals(1, catalog.listSellers("Shop", 0, 10).total)
        assertEquals("Shop", catalog.getSeller(sellerId).companyName)
        assertEquals(1, catalog.listSellerProducts(sellerId, ProductListingQuery.parse()).total)

        val cabinet = ProductCatalogService(categories, products, products, shops, media, orders)
        val seller = CatalogActor(sellerId, CatalogRole.SELLER)
        val admin = CatalogActor(UUID.fromString("00000000-0000-0000-0000-000000000099"), CatalogRole.ADMIN)
        assertEquals(1, cabinet.listOwn(seller, SellerProductQuery.all()).size)
        assertEquals(1, cabinet.listAll(admin, AdminProductQuery.all()).size)
        val created = cabinet.create(seller, ProductDraft("New", null, 12, books, emptyList(), 1), null)
        val updated = cabinet.update(seller, created.id, ProductDraft("New2", "d", 13, books, emptyList(), 1))
        assertEquals("New2", updated.title)
        assertEquals(ProductStatus.HIDDEN, cabinet.changeStatus(seller, created.id, ProductStatus.HIDDEN).status)
        assertEquals(3, cabinet.changeStock(seller, created.id, 3, null).stock)
        assertTrue(cabinet.remove(seller, created.id).removed)

        val reader = ManagedProductReader(products, categories)
        assertEquals(productId, reader.get(seller, productId).id)
        assertEquals(1, reader.own(seller, SellerProductQuery.all()).size)
        assertEquals(1, reader.ownPage(seller, SellerProductQuery.all(), 0, 10).total)
        assertTrue(reader.all(admin, AdminProductQuery.all()).isNotEmpty())
        assertTrue(reader.allPage(admin, AdminProductQuery.all(), 0, 10).total >= 1)

        val validation = InternalProductValidationService(products, categories, shops)
        assertEquals(1, validation.validateBatch(listOf(productId)).size)
    }
}
