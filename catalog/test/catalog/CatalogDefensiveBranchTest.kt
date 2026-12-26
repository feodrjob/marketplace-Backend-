package catalog

import catalog.DAO.mapper.ProductEntityMapper
import catalog.DAO.repositoryImpl.ProductModelRepositoryImpl
import catalog.common.enums.ProductStatus
import catalog.config.SecurityConfig
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductListingQuery
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.SellerShop
import catalog.domain.model.StockAdjustmentItem
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ManagedProductFilter
import catalog.domain.repository.ManagedProductSlice
import catalog.domain.service.InternalProductValidationService
import catalog.domain.service.ManagedProductReader
import catalog.domain.service.ProductCatalogService
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ProductAccessDeniedException
import catalog.infrastructure.auth.AuthRestrictionsClient
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.infrastructure.media.CatalogMediaEnricher.MediaFileInfo
import catalog.infrastructure.persistence.entity.CategoryEntity
import catalog.infrastructure.persistence.entity.ProductEntity
import catalog.infrastructure.search.ElasticsearchProductIndexRepository
import catalog.infrastructure.search.ElasticsearchProductSearchRepository
import catalog.infrastructure.search.ProductIndexEntityListener
import catalog.infrastructure.search.ProductIndexEvent
import catalog.infrastructure.search.ProductIndexInitializer
import catalog.infrastructure.search.ProductIndexSyncListener
import catalog.web.dto.MediaVariantsResponse
import catalog.web.exception.GlobalExceptionHandler
import catalog.web.mapper.ManagedPageQuery
import catalog.web.mapper.ManagedProductMapper
import catalog.web.security.JwtAuthenticationFilter
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer
import org.springframework.data.domain.PageImpl
import org.springframework.data.elasticsearch.client.elc.NativeQuery
import org.springframework.data.elasticsearch.core.ElasticsearchOperations
import org.springframework.data.elasticsearch.core.IndexOperations
import org.springframework.data.elasticsearch.core.SearchHits
import org.springframework.data.elasticsearch.core.document.Document
import org.springframework.http.MediaType
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.anything
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.time.Instant
import java.util.Date
import java.util.UUID
import catalog.infrastructure.persistence.repository.CategoryRepository as JpaCategoryRepository
import catalog.infrastructure.persistence.repository.ProductRepository as JpaProductRepository

/** Ветки каталога на неполных данных: нет магазина, категории, публикатора событий, текста ошибки. */
class CatalogDefensiveBranchTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val books = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val games = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val seller = CatalogActor(sellerId, CatalogRole.SELLER)

    @Test
    @DisplayName("Ошибки без текста получают запасное описание")
    fun problemsWithoutMessageUseFallback() {
        val handler = GlobalExceptionHandler()
        val request = MockHttpServletRequest("GET", "/api/v1/catalog/products")
        assertEquals("Invalid catalog query", handler.handleBadRequest(mock(InvalidCatalogQueryException::class.java), request).body!!.detail)
        assertEquals("Resource not found", handler.handleNotFound(RuntimeException(), request).body!!.detail)
        assertEquals("Forbidden", handler.forbidden(mock(ProductAccessDeniedException::class.java), request).body!!.detail)
        assertEquals("Invalid product", handler.invalidProduct(mock(InvalidProductCommandException::class.java), request).body!!.detail)
        assertEquals("Conflict", handler.conflict(RuntimeException(), request).body!!.detail)
    }

    @Test
    @DisplayName("JWT без subject не даёт входа, пустые CORS origins отбрасываются")
    fun jwtWithoutSubjectAndBlankOrigins() {
        SecurityContextHolder.clearContext()
        val token = Jwts.builder().issuer("marketplace_auth").claim("token_use", "ACCESS").claim("role", "ROLE_SELLER")
            .expiration(Date.from(Instant.now().plusSeconds(600))).signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()
        val request = MockHttpServletRequest().apply { addHeader("Authorization", "Bearer $token") }
        JwtAuthenticationFilter(secret).doFilter(request, MockHttpServletResponse(), FilterChain { _, _ -> })
        assertNull(SecurityContextHolder.getContext().authentication)

        val cors = SecurityConfig().corsConfigurationSource("http://a.test, ,http://b.test")
        assertEquals(listOf("http://a.test", "http://b.test"), cors.corsConfigurations.values.single().allowedOrigins)
    }

    @Test
    @DisplayName("Кабинет: нет магазина и медиасервиса, потерянная категория и параметр без значения")
    fun managedMapperHandlesMissingShopAndCategory() {
        val categories = InMemoryCategoryRepository().apply { save(CategoryModel(books, null, "Books", "books", 0, true)) }
        val mapper = ManagedProductMapper(categories, InMemorySellerShopLookup())
        val mediaId = UUID.randomUUID()
        val product = product(books, images = listOf(mediaId))
        val query = ManagedPageQuery(0, 20, emptyList())
        for (response in listOf(
            mapper.response(product),
            mapper.page(listOf(product), query).items.single(),
            mapper.page(ManagedProductSlice(listOf(product), 1), query).items.single(),
        )) {
            assertNull(response.companyName)
            assertNull(response.sellerDescription)
            assertEquals(mediaId, response.media.single().mediaId)
        }
        val orphan = product(games)
        assertThrows(IllegalStateException::class.java) { mapper.response(orphan) }
        assertThrows(IllegalStateException::class.java) { mapper.page(listOf(orphan), query) }
        assertThrows(IllegalStateException::class.java) { mapper.page(ManagedProductSlice(listOf(orphan), 1), query) }

        @Suppress("UNCHECKED_CAST")
        val emptyValue = mutableListOf<String?>(null) as MutableList<String>
        val withoutValue = LinkedMultiValueMap<String, String>().apply { put("page", emptyValue) }
        assertThrows(InvalidCatalogQueryException::class.java) { ManagedPageQuery.parse(withoutValue) }
    }

    @Test
    @DisplayName("Кабинет продавца: фильтр статуса и категории, возврат из нулевого остатка")
    fun cabinetFiltersAndStatusAfterRestock() {
        val categories = InMemoryCategoryRepository().apply {
            save(CategoryModel(books, null, "Books", "books", 0, true))
            save(CategoryModel(games, null, "Games", "games", 1, true))
        }
        val products = InMemoryProductRepository()
        val shops = InMemorySellerShopLookup().apply { save(SellerShop(sellerId, "Shop", null)) }
        val service = ProductCatalogService(categories, products, products, shops, InMemoryMediaFileLookup(), InMemoryOrderHistoryLookup())
        val active = product(books, ProductStatus.ACTIVE, 2)
        val hidden = product(books, ProductStatus.HIDDEN, 0)
        val rejected = product(games, ProductStatus.REJECTED, 0)
        val stocked = product(games, ProductStatus.HIDDEN, 3)
        val foreign = product(books, owner = UUID.randomUUID())
        listOf(active, hidden, rejected, stocked, foreign).forEach(products::save)

        val reader = ManagedProductReader(products, categories)
        val onlyActive = SellerProductQuery(emptySet(), emptySet(), setOf(ProductStatus.ACTIVE))
        assertEquals(listOf(active.id), service.listOwn(seller, onlyActive).map { it.id })
        assertEquals(listOf(active.id), reader.own(seller, onlyActive).map { it.id })
        assertEquals(4, reader.own(seller, SellerProductQuery.all()).size)
        val onlyBooks = SellerProductQuery(setOf(books), emptySet())
        assertEquals(setOf(active.id, hidden.id), service.listOwn(seller, onlyBooks).map { it.id }.toSet())

        fun statusAfter(id: UUID, stock: Int) = service.update(seller, id, ProductDraft("Книга", null, 10, books, null, stock)).status
        assertEquals(ProductStatus.ACTIVE, statusAfter(hidden.id, 5))
        assertEquals(ProductStatus.REJECTED, statusAfter(rejected.id, 5))
        assertEquals(ProductStatus.HIDDEN, statusAfter(stocked.id, 5))
        assertEquals(ProductStatus.HIDDEN, statusAfter(active.id, 0))
    }

    @Test
    @DisplayName("Проверка для Commerce: товар без магазина и остатка, сервис без хранилища")
    fun internalValidationWithoutShopStockOrStore() {
        val categories = InMemoryCategoryRepository().apply { save(CategoryModel(books, null, "Books", "books", 0, true)) }
        val products = InMemoryProductRepository()
        val empty = product(books, ProductStatus.ACTIVE, 0).also(products::save)
        val service = InternalProductValidationService(products, categories, InMemorySellerShopLookup())
        val checked = service.validateBatch(listOf(empty.id)).single()
        assertNull(checked.companyName)
        assertFalse(checked.available)
        val items = listOf(StockAdjustmentItem(empty.id, 1))
        assertThrows(IllegalStateException::class.java) { service.reserveStock(items) }
        assertThrows(IllegalStateException::class.java) { service.releaseStock(items) }
    }

    @Test
    @DisplayName("Диапазон цены: нечисловая и отрицательная верхняя граница")
    fun priceRangeRejectsBadMaximum() {
        for (value in listOf("1,b", "1,-2")) {
            assertThrows(InvalidCatalogQueryException::class.java, {
                ProductListingQuery.parse(filters = listOf(ProductFilterClause("price", value, false)))
            }, value)
        }
        assertEquals(0, CategoryEntity().hashCode())
    }

    @Test
    @DisplayName("Media и Auth: пустой ответ, чужое ограничение и обложки видео")
    fun mediaAndAuthClientsHandlePartialAnswers() {
        val id = UUID.randomUUID()
        for (body in listOf("", """{"items":null}""", "{}")) {
            assertTrue(CatalogMediaEnricher(answering(body), "token").lookup(listOf(id)).isEmpty(), body)
        }
        val userId = UUID.randomUUID()
        val login = """{"userId":"$userId","status":"BANNED","restrictions":[{"id":"$id","type":"LOGIN","reason":"спам","expiresAt":null}]}"""
        for (body in listOf("", "{}", login)) {
            assertNull(AuthRestrictionsClient(answering(body), "token").getActiveReviewRestriction(userId), body)
        }

        val enricher = CatalogMediaEnricher(answering(""), "")
        val video = MediaFileInfo(id, "CONFIRMED", "video/mp4", null)
        val item = enricher.toMediaItem(id, 0, video)
        assertEquals("VIDEO", item.kind)
        assertNull(item.variants)
        assertNull(enricher.thumbnailUrl(video))
        assertEquals("p", enricher.thumbnailUrl(video.copy(variants = MediaVariantsResponse(poster = "p"))))
        assertEquals("poster", enricher.thumbnailUrl(video.copy(contentType = "image/png", kind = "VIDEO", posterUrl = "poster")))
        assertEquals("url", enricher.thumbnailUrl(video.copy(contentType = "image/png", kind = "IMAGE", publicUrl = "url")))
    }

    @Test
    @DisplayName("Пустой COUNT в кабинете читается как ноль")
    fun managedPageTreatsMissingCountAsZero() {
        val repository = ProductModelRepositoryImpl(
            mock(JpaProductRepository::class.java), ProductEntityMapper(), mock(NamedParameterJdbcTemplate::class.java),
        )
        val slice = repository.findManaged(ManagedProductFilter(), 0, 20)
        assertEquals(0L, slice.total)
        assertTrue(slice.items.isEmpty())
    }

    @Test
    @DisplayName("Индексация останавливается на товаре без категории, id или даты")
    fun indexingFailsOnIncompleteEntities() {
        val category = CategoryModel(books, null, "Books", "books", 0, true)
        fun initialize(entity: ProductEntity) {
            val products = mock(JpaProductRepository::class.java, Answer<Any?> { PageImpl(listOf(entity)) })
            val categories = mock(CategoryRepository::class.java)
            `when`(categories.findAll()).thenReturn(listOf(category))
            ProductIndexInitializer(products, categories, mock(ElasticsearchProductIndexRepository::class.java)).initialize()
        }
        fun entity(id: UUID?, categoryId: UUID, createdAt: Instant?) =
            ProductEntity(id = id, categoryId = categoryId, title = "Книга", price = 10).apply { this.createdAt = createdAt }
        assertDoesNotThrow { initialize(entity(UUID.randomUUID(), books, now)) }
        assertThrows(IllegalStateException::class.java) { initialize(entity(UUID.randomUUID(), games, now)) }
        assertThrows(IllegalStateException::class.java) { initialize(entity(null, books, now)) }
        assertThrows(IllegalStateException::class.java) { initialize(entity(UUID.randomUUID(), books, null)) }

        val categories = mock(JpaCategoryRepository::class.java)
        `when`(categories.findAll()).thenReturn(listOf(CategoryEntity()))
        val listener = ProductIndexSyncListener(categories, mock(ElasticsearchProductIndexRepository::class.java))
        val event = ProductIndexEvent.Saved(UUID.randomUUID(), sellerId, books, ProductStatus.ACTIVE, "Книга", null, 10, 1, now)
        assertThrows(IllegalStateException::class.java) { listener.onProductSaved(event) }
    }

    @Test
    @DisplayName("Слушатель сущностей молчит, пока Spring не передал публикатор")
    fun entityListenerWithoutPublisherDoesNothing() {
        val field = ProductIndexEntityListener::class.java.getDeclaredField("eventPublisher").apply { isAccessible = true }
        val previous = field.get(null)
        try {
            field.set(null, null)
            val entity = ProductEntity(id = UUID.randomUUID(), title = "Книга")
            assertDoesNotThrow {
                ProductIndexEntityListener().onSaved(entity)
                ProductIndexEntityListener().onDeleted(entity)
            }
        } finally {
            field.set(null, previous)
        }
    }

    @Test
    @DisplayName("Поиск строит открытый с одной стороны диапазон цены")
    fun searchBuildsHalfOpenPriceRange() {
        val captured = mutableListOf<NativeQuery>()
        val operations = mock(ElasticsearchOperations::class.java, Answer<Any?> { call ->
            val query = call.arguments.firstOrNull()
            if (query is NativeQuery) {
                captured.add(query)
                mock(SearchHits::class.java)
            } else {
                RETURNS_DEFAULTS.answer(call)
            }
        })
        val repository = ElasticsearchProductSearchRepository(operations)
        fun range(min: Long?, max: Long?): String {
            val query = ProductListingQuery(
                null, min, max, emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), null, 0, 20, false,
            )
            assertEquals(0, repository.search(query).total)
            return captured.last().query.toString()
        }
        val from = range(100, null)
        assertTrue("\"gte\"" in from && "\"lte\"" !in from, from)
        val to = range(null, 500)
        assertTrue("\"lte\"" in to && "\"gte\"" !in to, to)
        assertFalse("\"range\"" in range(null, null))
    }

    @Test
    @DisplayName("Индекс создаётся, даже если в mapping нет properties или title")
    fun indexMappingWithoutTitleIsKept() {
        val withoutTitle = Document.create().apply { this["properties"] = mapOf("price" to mapOf("type" to "long")) }
        for (mapping in listOf(Document.create(), withoutTitle)) {
            val index = mock(IndexOperations::class.java)
            `when`(index.createMapping()).thenReturn(mapping)
            val operations = mock(ElasticsearchOperations::class.java, Answer<Any?> { index })
            ElasticsearchProductIndexRepository(operations).ensureIndexExists()
            verify(index).create()
            verify(index).putMapping(mapping)
        }
    }

    private fun answering(body: String): RestClient {
        val builder = RestClient.builder().baseUrl("http://stub")
        MockRestServiceServer.bindTo(builder).build().expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON))
        return builder.build()
    }

    private fun product(
        category: UUID,
        status: ProductStatus = ProductStatus.ACTIVE,
        stock: Int = 1,
        images: List<UUID> = emptyList(),
        owner: UUID = sellerId,
    ): ProductModel {
        val id = UUID.randomUUID()
        val refs = images.mapIndexed { index, mediaId -> ProductImageRef(id, mediaId, index) }
        return ProductModel(id, owner, category, "Книга", null, 10, status, stock, refs, now, now)
    }
}
