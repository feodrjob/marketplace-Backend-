package catalog.domain.service

import catalog.common.enums.ProductStatus
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.CatalogTextScore
import catalog.domain.model.CategoryListingQuery
import catalog.domain.model.CategoryModel
import catalog.domain.model.MediaFile
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductListingQuery
import catalog.domain.model.ProductModel
import catalog.domain.model.ProductSearchResult
import catalog.domain.model.ProductSort
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.SellerShop
import catalog.domain.model.StockAdjustmentItem
import catalog.domain.repository.ProductSearchRepository
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ProductAccessDeniedException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductStockConflictException
import catalog.exception.SellerNotFoundException
import catalog.web.mapper.ManagedPageQuery
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.util.LinkedMultiValueMap
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class CatalogDomainCoverageTest {
    private val books = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val auto = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val otherId = UUID.fromString("00000000-0000-0000-0000-000000000011")
    private val seller = CatalogActor(sellerId, CatalogRole.SELLER)
    private val otherSeller = CatalogActor(otherId, CatalogRole.SELLER)
    private val admin = CatalogActor(UUID.fromString("00000000-0000-0000-0000-000000000099"), CatalogRole.ADMIN)
    private val clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC)

    @Test
    @DisplayName("Витрина фильтрует, сортирует, ищет и открывает магазин")
    fun storefrontFiltersSortsAndSearchFallback() {
        val categories = InMemoryCategoryRepository()
        val products = InMemoryProductRepository()
        val shops = InMemorySellerShopLookup()
        categories.save(CategoryModel(books, null, "Books", "books", 1, true))
        categories.save(CategoryModel(auto, null, "Auto", "auto", 2, true))
        shops.save(SellerShop(sellerId, "Romashka", null))
        val cheap = product("Phone case", "cover", 10, books, Instant.parse("2026-12-01T00:00:00Z"), rating = 0.0, reviews = 0)
        val pricey = product("Phone", "smartphone", 40, auto, Instant.parse("2026-12-02T00:00:00Z"), rating = 4.5, reviews = 3)
        products.save(cheap)
        products.save(pricey)
        val catalog = PublicCatalogService(categories, products, shops)

        val filtered = catalog.listProducts(
            ProductListingQuery.parse(
                text = "phone",
                filters = listOf(
                    ProductFilterClause("price", "5,50", false),
                    ProductFilterClause("sellerId", sellerId.toString(), false),
                    ProductFilterClause("category", "books,auto", false),
                    ProductFilterClause("categoryId", books.toString() + "," + auto, false),
                    ProductFilterClause("sellerId", otherId.toString(), true),
                    ProductFilterClause("category", "none", true),
                    ProductFilterClause("categoryId", UUID.randomUUID().toString(), true),
                ),
                sort = "price,asc",
                page = "0",
                size = "10",
            ),
        )
        assertEquals(listOf("Phone case", "Phone"), filtered.items.map { it.title })
        assertEquals(listOf("Phone", "Phone case"), catalog.listProducts(ProductListingQuery.parse(sort = "price,desc")).items.map { it.title })
        assertEquals(0, catalog.listProducts(ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "100,200", false)))).total)
        assertEquals(0, catalog.listProducts(ProductListingQuery.parse(filters = listOf(ProductFilterClause("category", "missing", false)))).total)
        assertEquals(0, catalog.listProducts(ProductListingQuery.parse(filters = listOf(ProductFilterClause("category", "books", true)))).items.count { it.categorySlug == "books" })
        assertEquals(0, catalog.listProducts(ProductListingQuery.parse(filters = listOf(ProductFilterClause("categoryId", books.toString(), true)))).items.count { it.categoryId == books })
        assertEquals(0, catalog.listProducts(ProductListingQuery.parse(filters = listOf(ProductFilterClause("categoryId", UUID.randomUUID().toString(), false)))).total)
        assertEquals(1, catalog.listProducts(ProductListingQuery(null, 20, null, emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), null, 0, 10, false)).total)
        assertEquals(1, catalog.listProducts(ProductListingQuery(null, null, 20, emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), null, 0, 10, false)).total)
        assertEquals(0, catalog.listProducts(ProductListingQuery(null, null, null, setOf(otherId), emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), null, 0, 10, false)).total)
        assertEquals(0, catalog.listProducts(ProductListingQuery(null, null, null, emptySet(), emptySet(), setOf("missing"), emptySet(), emptySet(), emptySet(), null, 0, 10, false)).total)
        assertEquals(0, catalog.listProducts(ProductListingQuery(null, null, null, emptySet(), emptySet(), emptySet(), setOf("books"), emptySet(), emptySet(), null, 0, 10, false)).items.count { it.categorySlug == "books" })
        assertEquals(0, catalog.listProducts(ProductListingQuery(null, null, null, emptySet(), emptySet(), emptySet(), emptySet(), setOf(UUID.randomUUID()), emptySet(), null, 0, 10, false)).total)
        assertEquals(0, catalog.listProducts(ProductListingQuery(null, null, null, emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), setOf(books), null, 0, 10, false)).items.count { it.categoryId == books })
        assertThrows(IllegalArgumentException::class.java) { SellerShop(sellerId, " ", null) }
        assertThrows(IllegalArgumentException::class.java) { SellerShop(sellerId, "x".repeat(256), null) }
        assertEquals(2, catalog.listProducts(ProductListingQuery.parse(sort = "createdAt,asc")).items.size)
        assertEquals(2, catalog.listProducts(ProductListingQuery.parse(sort = "createdAt,desc")).items.size)
        assertEquals(2, catalog.listProducts(ProductListingQuery.parse(sort = "rating,asc")).items.size)
        assertEquals("Phone", catalog.listProducts(ProductListingQuery.parse(sort = "rating,desc")).items.first().title)
        assertEquals(0, catalog.listProducts(ProductListingQuery.parse(page = "9", size = "10")).items.size)
        assertEquals("Romashka", catalog.getSeller(sellerId).companyName)
        assertThrows(SellerNotFoundException::class.java) { catalog.getSeller(otherId) }
        assertEquals(1, catalog.listSellers("Roma", 0, 10).items.size)
        assertEquals(2, catalog.listSellerProducts(sellerId, ProductListingQuery.parse()).total)
        catalog.listCategories(CategoryListingQuery(tree = false, parentId = books))

        val search = ProductSearchRepository { ProductSearchResult(listOf(pricey.id, UUID.randomUUID(), cheap.id), 3) }
        val searched = PublicCatalogService(categories, products, shops, search = search)
        assertEquals(2, searched.listProducts(ProductListingQuery.parse()).items.size)
        assertEquals(2, searched.listProducts(ProductListingQuery.parse(size = "1").let {
            ProductListingQuery(it.text, it.priceMin, it.priceMax, it.sellerIds, it.excludedSellerIds, it.categorySlugs, it.excludedCategorySlugs, it.categoryIds, it.excludedCategoryIds, it.sort, it.page, it.size, true)
        }).size)

        assertTrue(CatalogTextScore.score("Phone", "smart phone", "phone") > 0)
        assertEquals(0.0, CatalogTextScore.score("Phone", null, "zzz"))
        assertEquals(0.0, CatalogTextScore.score("Phone", null, "   "))
        assertEquals(0.0, CatalogTextScore.score("", "desc", "phone"))
        assertEquals(0.0, CatalogTextScore.score("Phone", "desc", "!!!"))
        assertTrue(CatalogTextScore.score("Phon", null, "phone") >= 0.0)
        assertEquals(emptyList<String>(), CatalogTextScore.tokens("   "))
    }

    @Test
    @DisplayName("Разбор фильтров витрины и кабинета отвергает битые значения")
    fun rejectsInvalidQueries() {
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(text = "!!!") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("q", "1", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "1,2", false), ProductFilterClause("price", "1,3", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "1,2", true))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", " ", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "1", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "a,2", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "-1,2", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "5,1", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("sellerId", "bad", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(filters = listOf(ProductFilterClause("category", "a,,b", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(sort = "price") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(sort = "title,asc") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(page = "x") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(page = "-1") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(size = "x") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(size = "0") }

        assertThrows(InvalidCatalogQueryException::class.java) { SellerProductQuery.parse(listOf(ProductFilterClause("sellerId", sellerId.toString(), false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", true))) }
        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", false), ProductFilterClause("status", "HIDDEN", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) { SellerProductQuery.parse(listOf(ProductFilterClause("status", " ", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { SellerProductQuery.parse(listOf(ProductFilterClause("status", "NOPE", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { AdminProductQuery.parse(listOf(ProductFilterClause("sellerId", "bad", false))) }
        assertThrows(InvalidCatalogQueryException::class.java) { AdminProductQuery.parse(listOf(ProductFilterClause("category", ",", false))) }
        assertEquals(setOf(ProductStatus.HIDDEN), AdminProductQuery.parse(listOf(ProductFilterClause("status", "HIDDEN", false))).statuses)

        val params = LinkedMultiValueMap<String, String>()
        params.add("page", "1")
        params.add("size", "5")
        params.add("f[status]", "ACTIVE")
        assertEquals(1, ManagedPageQuery.parse(params).page)
        val dup = LinkedMultiValueMap<String, String>()
        dup.add("page", "0")
        dup.add("page", "1")
        assertThrows(InvalidCatalogQueryException::class.java) { ManagedPageQuery.parse(dup) }
        val unknown = LinkedMultiValueMap<String, String>()
        unknown.add("q", "x")
        assertThrows(InvalidCatalogQueryException::class.java) { ManagedPageQuery.parse(unknown) }
        val badPage = LinkedMultiValueMap<String, String>()
        badPage.add("page", "x")
        assertThrows(InvalidCatalogQueryException::class.java) { ManagedPageQuery.parse(badPage) }
        val badSize = LinkedMultiValueMap<String, String>()
        badSize.add("size", "0")
        assertThrows(InvalidCatalogQueryException::class.java) { ManagedPageQuery.parse(badSize) }
    }

    @Test
    @DisplayName("Кабинет закрывает оставшиеся отказы создания, статуса и остатка")
    fun cabinetRejectsRemainingCommands() {
        val categories = InMemoryCategoryRepository()
        val products = InMemoryProductRepository()
        val sellers = InMemorySellerShopLookup()
        val media = InMemoryMediaFileLookup()
        val orders = InMemoryOrderHistoryLookup()
        categories.save(CategoryModel(books, null, "Books", "books", 1, true))
        sellers.save(SellerShop(sellerId, "Shop", null))
        val cover = UUID.randomUUID()
        media.save(MediaFile(cover, sellerId, true))
        val catalog = ProductCatalogService(categories, products, products, sellers, media, orders, clock)

        assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(admin, ProductDraft("Book", null, 10, books, emptyList(), 1), null)
        }
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(seller, ProductDraft("Book", null, 10, UUID.randomUUID(), emptyList(), 1), null)
        }
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(admin, ProductDraft("Book", null, 10, books, emptyList(), 1), otherId)
        }
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(seller, ProductDraft("x".repeat(256), null, 10, books, emptyList(), 1), null)
        }
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(seller, ProductDraft("Book", null, 10, books, emptyList(), -1), null)
        }
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(seller, ProductDraft("Book", null, 10, books, listOf(cover, cover), 1), null)
        }
        val created = catalog.create(seller, ProductDraft("Book", null, 10, books, listOf(cover), 2), sellerId)
        assertEquals(created.status, catalog.changeStatus(seller, created.id, ProductStatus.ACTIVE).status)
        assertThrows(InvalidCatalogQueryException::class.java) { catalog.changeStock(seller, created.id, null, null) }
        assertThrows(InvalidCatalogQueryException::class.java) { catalog.changeStock(seller, created.id, 1, 1) }
        assertThrows(InvalidProductCommandException::class.java) { catalog.changeStock(seller, created.id, -1, null) }
        assertThrows(InvalidCatalogQueryException::class.java) { catalog.changeStock(seller, created.id, null, 0) }
        assertThrows(ProductAccessDeniedException::class.java) { catalog.changeStock(otherSeller, created.id, 1, null) }
        orders.markOrdered(created.id)
        catalog.remove(seller, created.id)
        assertThrows(ProductArchivedException::class.java) { catalog.changeStock(seller, created.id, 1, null) }
        assertThrows(ProductArchivedException::class.java) {
            catalog.update(seller, created.id, ProductDraft("Book", null, 10, books, emptyList(), 1))
        }
        val zero = catalog.create(seller, ProductDraft("Zero", null, 10, books, emptyList(), 0), null)
        assertThrows(ProductStockConflictException::class.java) {
            catalog.changeStatus(seller, zero.id, ProductStatus.ACTIVE)
        }
        assertTrue(created.id in catalog.listOwn(seller, SellerProductQuery(emptySet(), setOf("books"))).map { it.id })
        assertEquals(emptyList<java.util.UUID>(), catalog.listOwn(seller, SellerProductQuery(setOf(auto), emptySet())).map { it.id })
        assertEquals(emptyList<java.util.UUID>(), catalog.listAll(admin, AdminProductQuery(emptySet(), emptySet(), setOf(auto), emptySet())).map { it.id })
        assertEquals(emptyList<java.util.UUID>(), catalog.listOwn(seller, SellerProductQuery(emptySet(), setOf("auto"))).map { it.id })
        assertEquals(emptyList<java.util.UUID>(), catalog.listAll(admin, AdminProductQuery(emptySet(), setOf(otherId), emptySet(), emptySet())).map { it.id })

        val validation = InternalProductValidationService(products, categories, sellers, storedProducts = products, clock = clock)
        assertTrue(validation.validateBatch(emptyList()).isEmpty())
        assertTrue(validation.validateBatch(listOf(UUID.randomUUID())).isEmpty())
        val live = catalog.create(seller, ProductDraft("Live", null, 10, books, emptyList(), 2), null)
        assertEquals(1, validation.validateBatch(listOf(live.id, live.id)).size)
        assertThrows(InvalidCatalogQueryException::class.java) { validation.reserveStock(emptyList()) }
        assertThrows(InvalidCatalogQueryException::class.java) { validation.reserveStock(listOf(StockAdjustmentItem(live.id, 0))) }
        assertEquals(1, validation.reserveStock(listOf(StockAdjustmentItem(live.id, 1), StockAdjustmentItem(live.id, 0).copy(quantity = 1))).size)
        validation.releaseStock(listOf(StockAdjustmentItem(live.id, 1)))
        assertThrows(IllegalStateException::class.java) {
            InternalProductValidationService(products, categories, sellers).reserveStock(listOf(StockAdjustmentItem(live.id, 1)))
        }
    }

    @Test
    @DisplayName("Модель товара и категория отвергают битые поля")
    fun modelGuards() {
        val id = UUID.randomUUID()
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(id, sellerId, books, " ", null, 1, ProductStatus.ACTIVE, 1, emptyList(), clock.instant(), clock.instant())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(id, sellerId, books, "x".repeat(256), null, 1, ProductStatus.ACTIVE, 1, emptyList(), clock.instant(), clock.instant())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(id, sellerId, books, "Book", null, -1, ProductStatus.ACTIVE, 1, emptyList(), clock.instant(), clock.instant())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(id, sellerId, books, "Book", null, 1, ProductStatus.ACTIVE, -1, emptyList(), clock.instant(), clock.instant())
        }
        val media = UUID.randomUUID()
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(id, sellerId, books, "Book", null, 1, ProductStatus.ACTIVE, 1, listOf(ProductImageRef(UUID.randomUUID(), media, 0)), clock.instant(), clock.instant())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(
                id, sellerId, books, "Book", null, 1, ProductStatus.ACTIVE, 1,
                listOf(ProductImageRef(id, media, 0), ProductImageRef(id, media, 1)),
                clock.instant(), clock.instant(),
            )
        }
        ProductSort("price", true)
        CategoryListingQuery.storefront()
    }

    private fun product(title: String, description: String, price: Long, category: UUID, created: Instant, rating: Double, reviews: Int) =
        ProductModel(
            UUID.randomUUID(), sellerId, category, title, description, price, ProductStatus.ACTIVE, 2, emptyList(),
            created, created, rating, reviews,
        )
}
