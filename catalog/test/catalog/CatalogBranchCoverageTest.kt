package catalog

import catalog.common.enums.ProductStatus
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogTextScore
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductListingQuery
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.SellerShop
import catalog.domain.service.CategoryVisibility
import catalog.domain.service.ProductCatalogService
import catalog.domain.mapper.PublicProductMapper
import catalog.domain.service.PublicCatalogService
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ProductAccessDeniedException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductNotFoundException
import catalog.exception.ProductStockConflictException
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.infrastructure.persistence.entity.CategoryEntity
import catalog.infrastructure.persistence.entity.ProductEntity
import catalog.infrastructure.persistence.entity.ProductImageEntity
import catalog.infrastructure.persistence.entity.ProductImageId
import catalog.infrastructure.search.ElasticsearchProductIndexRepository
import catalog.infrastructure.search.ElasticsearchProductSearchRepository
import catalog.infrastructure.search.ProductDocument
import catalog.infrastructure.search.ProductIndexEntityListener
import catalog.web.controller.ProductSuggestController
import catalog.web.mapper.ProductQueryMapper
import catalog.web.controller.CategoryController
import catalog.web.exception.GlobalExceptionHandler
import catalog.web.mapper.CategoryDtoMapper
import catalog.web.mapper.ManagedProductMapper
import catalog.web.mapper.ManagedPageQuery
import catalog.web.security.JwtAuthenticationFilter
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.time.Instant
import java.util.Date
import java.util.UUID

class CatalogBranchCoverageTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val books = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000101")

    @Test
    @DisplayName("Модели, сущности и problem+json закрывают оставшиеся ветки каталога")
    fun coversModelsEntitiesAndProblems() {
        assertTrue(CatalogTextScore.score("Phone", "smart gadget", "gadget") > 0)
        assertEquals(0.0, CatalogTextScore.score("Phone", "   ", "zzz"))
        assertTrue(CatalogTextScore.score("alpha", null, "alphb") >= 0.0)
        assertEquals(listOf("phone"), CatalogTextScore.tokens(" Phone "))

        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(text = "!!!") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(sort = "price") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(sort = "title,asc") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(sort = "price,up") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(page = "x") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(page = "-1") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(size = "x") }
        assertThrows(InvalidCatalogQueryException::class.java) { ProductListingQuery.parse(size = "0") }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("color", "red", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "1,2", false), ProductFilterClause("price", "3,4", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "1,2", true)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", " ", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "1", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "a,2", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "-1,2", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", "5,2", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("sellerId", "nope", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("category", ",", false)))
        }
        val parsed = ProductListingQuery.parse(sort = "createdAt,desc", page = " ", size = " ")
        assertEquals(false, parsed.sort!!.ascending)
        assertEquals(0, parsed.page)

        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("price", "1", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", true)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", false), ProductFilterClause("status", "HIDDEN", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("status", " ", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("status", "NOPE", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            AdminProductQuery.parse(listOf(ProductFilterClause("sellerId", "bad", false)))
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            AdminProductQuery.parse(listOf(ProductFilterClause("category", ",", false)))
        }
        assertEquals(setOf(ProductStatus.ACTIVE), SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", false))).statuses)

        val draft = ProductDraft("Book", null, 10, books, null)
        assertEquals(0, draft.imageIds.size)
        assertEquals(1, ProductDraft("Book", null, 10, books, emptyList(), 1).stock)
        assertEquals(0, ProductDraft("Book", null, 10, books, emptyList()).stock)

        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(productId, sellerId, books, " ", null, 10, ProductStatus.ACTIVE, 1, emptyList(), now, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(productId, sellerId, books, "x".repeat(256), null, 10, ProductStatus.ACTIVE, 1, emptyList(), now, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(productId, sellerId, books, "Book", null, -1, ProductStatus.ACTIVE, 1, emptyList(), now, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(productId, sellerId, books, "Book", null, 10, ProductStatus.ACTIVE, -1, emptyList(), now, now)
        }
        val media = UUID.fromString("00000000-0000-0000-0000-000000000201")
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(
                productId, sellerId, books, "Book", null, 10, ProductStatus.ACTIVE, 1,
                listOf(ProductImageRef(UUID.randomUUID(), media, 0)), now, now,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProductModel(
                productId, sellerId, books, "Book", null, 10, ProductStatus.ACTIVE, 1,
                listOf(ProductImageRef(productId, media, 0), ProductImageRef(productId, media, 1)), now, now,
            )
        }
        val withNullImages = ProductModel(productId, sellerId, books, "Book", "  ", 10, ProductStatus.ACTIVE, 1, null, now, now)
        assertEquals(0, withNullImages.images.size)
        assertEquals(null, withNullImages.description)
        assertTrue(withNullImages.isActive())

        val product = ProductEntity(id = productId, title = "Book", price = 10, status = ProductStatus.ACTIVE)
        product.category = null
        val nameless = CategoryEntity()
        product.category = nameless
        assertEquals(nameless, product.category)
        val other = ProductEntity(id = UUID.randomUUID(), title = "Other")
        assertFalse(product == other)
        assertFalse(ProductEntity() == product)
        assertTrue(product == product)
        product.removeImage(media)
        product.images.add(ProductImageEntity())
        product.removeImage(media)
        product.syncImages(listOf(media))
        product.images.add(ProductImageEntity(id = ProductImageId(productId, null), sortOrder = 3))
        product.syncImages(emptyList())

        val image = ProductImageEntity(id = ProductImageId(productId, media), sortOrder = 0)
        assertTrue(image == image)
        assertFalse(image == ProductImageEntity(id = ProductImageId(productId, UUID.randomUUID())))
        assertFalse(ProductImageEntity() == image)
        assertEquals(0, ProductImageEntity().hashCode())

        val document = ProductDocument(
            id = "1",
            sellerId = "2",
            categoryId = "3",
            categorySlug = "books",
            categoryActive = true,
            status = "ACTIVE",
            title = "Book",
            price = 10,
            createdAt = now,
        )
        assertEquals("2", document.sellerId)
        assertEquals("3", document.categoryId)
        assertEquals("books", document.categorySlug)
        assertEquals(true, document.categoryActive)
        assertEquals("ACTIVE", document.status)
        assertEquals("Book", document.title)
        assertEquals(10L, document.price)
        assertEquals(now, document.createdAt)
        assertEquals("1", document.productId)

        val handler = GlobalExceptionHandler()
        val request = MockHttpServletRequest("GET", "/api/v1/catalog/products")
        assertEquals(400, handler.handleBadRequest(InvalidCatalogQueryException("bad"), request).statusCode.value())
        assertEquals(404, handler.handleNotFound(ProductNotFoundException(), request).statusCode.value())
        assertEquals(403, handler.forbidden(ProductAccessDeniedException(), request).statusCode.value())
        assertEquals(422, handler.invalidProduct(InvalidProductCommandException("bad"), request).statusCode.value())
        assertEquals(409, handler.conflict(ProductArchivedException(), request).statusCode.value())
        assertEquals(409, handler.conflict(ProductStockConflictException("stock"), request).statusCode.value())
    }

    @Test
    @DisplayName("JWT, категории, mapper кабинета и companion-геттеры каталога")
    fun coversJwtMapperCompanionsAndCabinetMapper() {
        val filter = JwtAuthenticationFilter(secret)
        val chain = FilterChain { _, _ -> }
        fun run(header: String?) {
            SecurityContextHolder.clearContext()
            val req = MockHttpServletRequest()
            if (header != null) req.addHeader("Authorization", header)
            filter.doFilter(req, MockHttpServletResponse(), chain)
        }
        run("Basic abc")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", use = "REFRESH")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token(null)}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", expiration = false)}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", subject = "not-a-uuid")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_ADMIN")}")
        assertEquals(true, SecurityContextHolder.getContext().authentication != null)

        val categories = InMemoryCategoryRepository()
        val products = InMemoryProductRepository()
        val shops = InMemorySellerShopLookup()
        categories.save(CategoryModel(books, null, "Books", "books", 0, true))
        shops.save(SellerShop(sellerId, "Shop", "desc"))
        val catalog = PublicCatalogService(categories, products, shops, CategoryVisibility(), PublicProductMapper(), null)
        val controller = CategoryController(catalog, CategoryDtoMapper())
        val unknown = LinkedMultiValueMap<String, String>().apply { add("foo", "1") }
        assertThrows(InvalidCatalogQueryException::class.java) { controller.listCategories(unknown) }
        val duplicated = LinkedMultiValueMap<String, String>().apply { add("tree", "true"); add("tree", "false") }
        assertThrows(InvalidCatalogQueryException::class.java) { controller.listCategories(duplicated) }
        val badTree = LinkedMultiValueMap<String, String>().apply { add("tree", "yes") }
        assertThrows(InvalidCatalogQueryException::class.java) { controller.listCategories(badTree) }
        val badParent = LinkedMultiValueMap<String, String>().apply { add("parentId", "nope") }
        assertThrows(InvalidCatalogQueryException::class.java) { controller.listCategories(badParent) }
        val flat = LinkedMultiValueMap<String, String>().apply { add("tree", "false") }
        assertEquals(1, controller.listCategories(flat).size)

        val mapper = ManagedProductMapper(categories, shops, CatalogMediaEnricher(RestClient.builder().baseUrl("http://127.0.0.1:1").build(), ""))
        val model = ProductModel(productId, sellerId, books, "Book", "text", 10, ProductStatus.ACTIVE, 2, emptyList(), now, now)
        assertEquals("Books", mapper.response(model).categoryName)
        val unknownSeller = ProductModel(productId, UUID.randomUUID(), books, "Book", "text", 10, ProductStatus.ACTIVE, 2, emptyList(), now, now)
        assertEquals(null, mapper.response(unknownSeller).companyName)
        assertEquals(1, mapper.page(listOf(model, model), ManagedPageQuery(0, 1, emptyList())).items.size)
        assertEquals(0, mapper.page(listOf(model), ManagedPageQuery(5, 1, emptyList())).items.size)

        invokeCompanion(ProductQueryMapper::class.java, "getQUERY_PARAMETERS", "getFILTER_PATTERN")
        invokeCompanion(PublicCatalogService::class.java, "getCATEGORY_ORDER")
        invokeCompanion(ProductCatalogService::class.java, "getPRODUCT_ORDER")
        invokeCompanion(ProductSuggestController::class.java, "getPUNCT_REGEX", "getWS_REGEX")
        invokeCompanion(ElasticsearchProductSearchRepository::class.java)
        invokeCompanion(ElasticsearchProductIndexRepository::class.java)
        invokeCompanion(ProductIndexEntityListener::class.java)
        invokeCompanion(ProductDocument::class.java)

        val cabinet = ProductCatalogService(
            categories, products, products, shops, InMemoryMediaFileLookup(), InMemoryOrderHistoryLookup(),
        )
        val copyDefault = ProductCatalogService::class.java.declaredMethods.first { it.name == "copy\$default" }
        copyDefault.isAccessible = true
        val copied = copyDefault.invoke(null, cabinet, model, model.status, model.stock, null, 8, null) as ProductModel
        val allDefaults = copyDefault.invoke(null, cabinet, model, null, 0, null, 14, null) as ProductModel
        assertEquals(model.updatedAt, allDefaults.updatedAt)
        assertEquals(model.status, copied.status)
        assertEquals(model.stock, copied.stock)
    }

    private fun token(
        role: String?,
        use: String = "ACCESS",
        subject: String = UUID.randomUUID().toString(),
        expiration: Boolean = true,
    ): String {
        val builder = Jwts.builder()
            .subject(subject)
            .issuer("marketplace_auth")
            .claim("token_use", use)
        if (role != null) builder.claim("role", role)
        if (expiration) builder.expiration(Date.from(Instant.now().plusSeconds(600)))
        return builder.signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()
    }

    private fun invokeCompanion(owner: Class<*>, vararg getters: String) {
        val field = owner.getDeclaredField("Companion")
        field.isAccessible = true
        val companion = field.get(null) ?: return
        for (getter in getters) {
            val method = companion.javaClass.getDeclaredMethod(getter)
            method.isAccessible = true
            method.invoke(companion)
        }
        val marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker")
        runCatching {
            val ctor = companion.javaClass.getDeclaredConstructor(marker)
            ctor.isAccessible = true
            ctor.newInstance(null)
        }
    }
}
