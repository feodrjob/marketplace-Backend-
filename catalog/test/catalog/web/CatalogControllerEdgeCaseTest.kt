package catalog.web

import catalog.common.enums.ProductStatus
import catalog.domain.mapper.PublicProductMapper
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.domain.model.ProductPage
import catalog.domain.model.ProductRemoval
import catalog.domain.model.PublicProductCard
import catalog.domain.model.SellerShop
import catalog.domain.service.CategoryVisibility
import catalog.domain.service.InternalProductValidationService
import catalog.domain.service.ProductCatalogService
import catalog.domain.service.PublicCatalogService
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ProductNotFoundException
import catalog.exception.ProductStockConflictException
import catalog.infrastructure.auth.AuthRestrictionsClient
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.infrastructure.persistence.repository.ProductImageRepository
import catalog.web.controller.CategoryController
import catalog.web.controller.FavoritesController
import catalog.web.controller.InternalProductsController
import catalog.web.controller.MediaUsageController
import catalog.web.controller.ModerationController
import catalog.web.controller.ProductLifecycleController
import catalog.web.controller.ProductSuggestController
import catalog.web.controller.ProductWriteController
import catalog.web.controller.PublicSellerController
import catalog.web.controller.ReportsController
import catalog.web.controller.ReviewsController
import catalog.web.controller.parseSellerDirectoryParams
import catalog.web.dto.SaveProductRequest
import catalog.web.dto.error.ProblemResponse
import catalog.web.mapper.CategoryDtoMapper
import catalog.web.mapper.ManagedProductMapper
import catalog.web.mapper.ProductDtoMapper
import catalog.web.mapper.ProductQueryMapper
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
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.stubbing.Answer
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.jdbc.core.RowMapper
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.lang.reflect.Proxy
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** Граничные случаи контроллеров: пустые ответы базы, чужой principal, пустые комментарии и неверные токены. */
class CatalogControllerEdgeCaseTest {
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val timestamp = Timestamp.from(now)
    private val userId = UUID.fromString("00000000-0000-0000-0000-000000000021")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000031")
    private val adminId = UUID.fromString("00000000-0000-0000-0000-000000000041")
    private val categoryId = UUID.fromString("00000000-0000-0000-0000-000000000051")
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000061")
    private val entryId = UUID.fromString("00000000-0000-0000-0000-000000000071")
    private val admin = CatalogActor(adminId, CatalogRole.ADMIN)
    private val request = MockHttpServletRequest("GET", "/api/v1/test")
    private val rest = RestClient.builder().baseUrl("http://127.0.0.1:1").build()
    private val enricher = CatalogMediaEnricher(rest, "")
    private val noRestrictions = AuthRestrictionsClient(rest, "")

    @Test
    @DisplayName("Избранное: неизвестный principal, пустой COUNT и товар без фото")
    fun favoritesHandleUnknownPrincipalAndEmptyDatabaseAnswers() {
        val empty = FavoritesController(FakeJdbc().template, enricher)
        assertThrows(IllegalArgumentException::class.java) { empty.list("guest", 0, 20) }
        assertThrows(IllegalArgumentException::class.java) { empty.ids("guest") }
        assertThrows(IllegalArgumentException::class.java) { empty.add("guest", productId) }
        assertThrows(IllegalArgumentException::class.java) { empty.remove("guest", productId) }
        assertThrows(ProductNotFoundException::class.java) { empty.add(userId, productId) }
        assertEquals(0L, empty.list(userId, 0, 20).total)

        val withoutPhoto = FavoritesController(
            FakeJdbc(rows = { sql -> if ("FROM catalog.favorites" in sql) listOf(favoriteRow()) else emptyList() }).template,
            enricher,
        )
        val item = withoutPhoto.list(userId, 0, 20).items.single()
        assertEquals(productId, item.id)
        assertTrue(item.media.isEmpty())
        assertTrue(item.images.isEmpty())
    }

    @Test
    @DisplayName("Отзывы: границы страницы и оценки, пустые агрегаты и неизвестный principal")
    fun reviewsRejectBoundariesAndSurviveEmptyAggregates() {
        val events = mock(ApplicationEventPublisher::class.java)
        val nothing = ReviewsController(FakeJdbc().template, noRestrictions, enricher, events)
        val valid = ReviewsController.SaveReviewRequest(rating = 5)
        assertThrows(InvalidCatalogQueryException::class.java) { nothing.listByProduct(productId, "createdAt,desc", 0, 0, null) }
        assertThrows(InvalidCatalogQueryException::class.java) { nothing.listAdmin(null, null, null, 0, 101) }
        assertThrows(ProductNotFoundException::class.java) { nothing.listByProduct(productId, "createdAt,desc", 0, 20, null) }
        assertThrows(ProductNotFoundException::class.java) { nothing.create(productId, valid, userId, request) }
        assertThrows(IllegalArgumentException::class.java) { nothing.create(productId, valid, "guest", request) }
        assertThrows(IllegalArgumentException::class.java) { nothing.update(entryId, valid, "guest", request) }
        assertThrows(IllegalArgumentException::class.java) { nothing.delete(entryId, "guest", request) }
        assertThrows(InvalidCatalogQueryException::class.java) {
            nothing.create(productId, ReviewsController.SaveReviewRequest(rating = 6), userId, request)
        }
        assertEquals(0L, nothing.listAdmin(null, null, null, 0, 20).total)

        val onlyProduct = ReviewsController(
            FakeJdbc(count = { sql -> if ("catalog.products" in sql) 1L else null }).template,
            noRestrictions, enricher, events,
        )
        val page = onlyProduct.listByProduct(productId, "createdAt,desc", 0, 20, null)
        assertEquals(0L, page.total)
        assertEquals(0.0, page.ratingAvg)
        assertTrue(page.items.isEmpty())
        verifyNoInteractions(events)
    }

    @Test
    @DisplayName("Отзывы: пустой текст сохраняется как null, событие без товара не публикуется")
    fun reviewsNormalizeBlankTextAndSkipEventForMissingProduct() {
        val events = mock(ApplicationEventPublisher::class.java)
        val jdbc = FakeJdbc(
            count = { sql -> if ("catalog.products" in sql) 1L else null },
            rows = { sql -> if ("FROM catalog.reviews" in sql) listOf(reviewRow()) else emptyList() },
        )
        val controller = ReviewsController(jdbc.template, noRestrictions, enricher, events)

        for ((raw, stored) in listOf(null to null, "   " to null, "  Хорошо " to "Хорошо")) {
            jdbc.updates.clear()
            val body = ReviewsController.SaveReviewRequest(rating = 5, bodyMarkdown = raw, authorName = raw)
            assertEquals(201, controller.create(productId, body, userId, request).statusCode.value())
            val insert = jdbc.updates.single { "INSERT INTO catalog.reviews" in it.first }.second
            assertEquals(stored, insert[3], "имя автора из '$raw'")
            assertEquals(stored, insert[5], "текст отзыва из '$raw'")

            assertEquals(200, controller.update(entryId, body, userId, request).statusCode.value())
            val update = jdbc.updates.single { "SET rating = ?, body_markdown" in it.first }.second
            assertEquals(stored, update[1])
        }
        verifyNoInteractions(events)
    }

    @Test
    @DisplayName("Жалобы: цель без заголовка, пустой комментарий и границы страницы")
    fun reportsHandleMissingTitleAndBlankComments() {
        val jdbc = FakeJdbc(
            rows = { sql ->
                when {
                    "FROM catalog.reviews" in sql -> listOf(mapOf("body_markdown" to null, "author_id" to sellerId))
                    "FROM catalog.reports" in sql -> listOf(reportRow("REVIEW", sellerId))
                    else -> emptyList()
                }
            },
        )
        val controller = ReportsController(jdbc.template, noRestrictions)
        fun report(comment: String?) = ReportsController.CreateReportRequest("REVIEW", entryId, "SPAM", comment)
        assertThrows(IllegalArgumentException::class.java) { controller.create(report(null), "guest", request) }
        for ((raw, stored) in listOf(null to null, "  " to null, " спам " to "спам")) {
            jdbc.updates.clear()
            assertEquals(201, controller.create(report(raw), userId, request).statusCode.value())
            val arguments = jdbc.updates.single().second
            assertNull(arguments[4])
            assertEquals(stored, arguments[7])
        }

        assertThrows(InvalidCatalogQueryException::class.java) { controller.listAdmin(null, null, null, 0, 0) }
        assertEquals(0L, controller.listAdmin(null, null, null, 0, 20).total)
        for (blank in listOf(null, "   ")) {
            assertThrows(InvalidCatalogQueryException::class.java) {
                controller.resolve(entryId, ReportsController.ResolveReportRequest("DISMISS", blank), admin, null, request)
            }
            assertThrows(InvalidCatalogQueryException::class.java) {
                controller.blockProduct(productId, ReportsController.BlockProductRequest(blank), request)
            }
        }
    }

    @Test
    @DisplayName("Жалобы: автора банят только при известном авторе и заголовке администратора")
    fun reportsBanAuthorOnlyWithAuthorAndBearer() {
        val body = ReportsController.ResolveReportRequest("BLOCK_ENTITY", "нарушение", banAuthor = true)
        fun controller(author: UUID?, type: String, auth: AuthRestrictionsClient) = ReportsController(
            FakeJdbc(rows = { listOf(reportRow(type, author)) }).template, auth,
        )
        val untouched = mock(AuthRestrictionsClient::class.java)
        assertEquals(200, controller(null, "PRODUCT", untouched).resolve(entryId, body, admin, "Bearer x", request).statusCode.value())
        assertEquals(200, controller(sellerId, "PRODUCT", untouched).resolve(entryId, body, admin, null, request).statusCode.value())
        assertEquals(200, controller(sellerId, "PRODUCT", untouched).resolve(entryId, body, admin, "  ", request).statusCode.value())
        verifyNoInteractions(untouched)

        val productBan = mock(AuthRestrictionsClient::class.java)
        controller(sellerId, "PRODUCT", productBan).resolve(entryId, body, admin, "Bearer x", request)
        verify(productBan).applyRestriction(sellerId, "LOGIN", "нарушение", null, "Bearer x")
        val reviewBan = mock(AuthRestrictionsClient::class.java)
        controller(sellerId, "REVIEW", reviewBan).resolve(entryId, body, admin, "Bearer x", request)
        verify(reviewBan).applyRestriction(sellerId, "REVIEWS", "нарушение", null, "Bearer x")
    }

    @Test
    @DisplayName("Модерация: администратор видит чужой товар, снимок без полей не ломает повторную отправку")
    fun moderationLetsAdminResubmitAndComparesSnapshots() {
        var snapshot: String? = null
        val jdbc = FakeJdbc(
            rows = { sql ->
                when {
                    "FROM catalog.products" in sql -> listOf(productRow())
                    "FROM catalog.moderation_cases" in sql -> listOf(caseRow("PRODUCT", snapshot))
                    else -> emptyList()
                }
            },
        )
        val controller = ModerationController(jdbc.template)
        assertThrows(InvalidCatalogQueryException::class.java) { controller.list(null, null, 0, 0) }
        assertEquals(0L, controller.list(null, null, 0, 20).total)

        val seen = controller.getSeller(entryId, admin, request)
        assertEquals(200, seen.statusCode.value())
        assertNull((seen.body as ModerationController.ModerationCaseDetailResponse).entitySnapshot)

        val comments = listOf(null, ModerationController.ModerationCommentRequest(null), ModerationController.ModerationCommentRequest("  "))
        for (comment in comments) {
            jdbc.updates.clear()
            assertEquals(200, controller.resubmit(productId, comment, admin, request).statusCode.value())
            val update = jdbc.updates.single { "SET status = 'PENDING'" in it.first }.second
            assertNull(update[0])
            assertEquals("[]", update[2])
        }

        for ((stored, changed) in listOf("   " to "[]", """{"title":"Книга"}""" to """["id","price","stock","categoryId","status"]""")) {
            snapshot = stored
            jdbc.updates.clear()
            controller.resubmit(productId, ModerationController.ModerationCommentRequest(" готово "), admin, request)
            val update = jdbc.updates.single { "SET status = 'PENDING'" in it.first }.second
            assertEquals("готово", update[0])
            assertEquals(changed, update[2])
        }
    }

    @Test
    @DisplayName("Модерация: пустые комментарии и неизвестный тип сущности")
    fun moderationHandlesBlankCommentsAndUnknownEntity() {
        val jdbc = FakeJdbc(rows = { sql -> if ("moderation_cases" in sql) listOf(caseRow("OTHER", "{}")) else emptyList() })
        val controller = ModerationController(jdbc.template)
        for (blank in listOf(null, "  ")) {
            val body = ModerationController.RejectModerationRequest(blank)
            assertThrows(InvalidCatalogQueryException::class.java) { controller.comment(entryId, body, admin, request) }
            assertThrows(InvalidCatalogQueryException::class.java) { controller.reject(entryId, body, admin, request) }
            jdbc.updates.clear()
            val approved = controller.approve(entryId, ModerationController.ModerationCommentRequest(blank), admin, request)
            assertEquals(200, approved.statusCode.value())
            assertNull(jdbc.updates.first().second[0])
        }
        jdbc.updates.clear()
        controller.approve(entryId, null, admin, request)
        controller.reject(entryId, ModerationController.RejectModerationRequest("нет"), admin, request)
        assertTrue(jdbc.updates.none { "UPDATE catalog.products" in it.first || "UPDATE catalog.reviews" in it.first })
    }

    @Test
    @DisplayName("Служебные ручки: пустой, отсутствующий и неверный токен")
    fun internalEndpointsRejectBadTokens() {
        val images = mock(ProductImageRepository::class.java)
        val usage = MediaUsageController(images, FakeJdbc().template, "secret")
        assertEquals(403, MediaUsageController(images, FakeJdbc().template, " ").usage(entryId, "secret").statusCode.value())
        assertEquals(403, usage.usage(entryId, null).statusCode.value())
        assertEquals(403, usage.usage(entryId, "wrong").statusCode.value())
        assertFalse((usage.usage(entryId, "secret").body as MediaUsageController.UsageResponse).inUse)

        val silentConflict = mock(ProductStockConflictException::class.java)
        val validation = mock(InternalProductValidationService::class.java, Answer<Any?> { throw silentConflict })
        val products = InternalProductsController(validation, "secret")
        val body = InternalProductsController.StockAdjustmentRequest(
            listOf(InternalProductsController.StockAdjustmentEntry(productId, 1)),
        )
        assertEquals(403, products.reserveStock(null, body, request).statusCode.value())
        assertEquals(403, products.reserveStock("wrong", body, request).statusCode.value())
        val conflict = products.reserveStock("secret", body, request)
        assertEquals(409, conflict.statusCode.value())
        assertEquals("Insufficient stock", (conflict.body as ProblemResponse).detail)
    }

    @Test
    @DisplayName("Подсказки: товар без фото, несовпавший заголовок и пустая категория")
    fun suggestSkipsUnmatchedTitlesAndBlankCategories() {
        val cards = listOf(card("A чехол", " "), card("Совсем другое", "Books"))
        val service = mock(PublicCatalogService::class.java, Answer<Any?> { ProductPage(cards, 0, 10, cards.size) })
        val controller = ProductSuggestController(service, enricher)
        val full = controller.suggest("чехол", 10)
        assertEquals(listOf("чехол", "books"), full.queries)
        assertNull(full.products.first().thumbnailUrl)
        assertEquals(listOf("чехол", "books"), controller.suggest("чехол", 2).queries)
        assertEquals(listOf("чехол"), controller.suggest("чехол", 1).queries)
    }

    @Test
    @DisplayName("Поиск продавцов: параметры без значения, дубли и границы страницы")
    fun sellerDirectoryParamsAreValidated() {
        assertEquals("", parseSellerDirectoryParams(params("q" to null)).query)
        assertEquals("shop", parseSellerDirectoryParams(params("q" to " shop ")).query)
        val invalid = listOf(
            params("page" to null), params("page" to "x"), params("page" to "-1"),
            params("size" to "0"), params("size" to "101"), params("other" to "1"), params("q" to "a", "q" to "b"),
        )
        for (parameters in invalid) {
            assertThrows(InvalidCatalogQueryException::class.java, { parseSellerDirectoryParams(parameters) }, "$parameters")
        }
    }

    @Test
    @DisplayName("Кабинет и витрина: продавец в теле, исключение продавца в фильтре и архив без причины")
    fun managedAndPublicControllersCoverRoleRules() {
        val categories = InMemoryCategoryRepository().apply { save(CategoryModel(categoryId, null, "Books", "books", 0, true)) }
        val products = InMemoryProductRepository()
        val shops = InMemorySellerShopLookup().apply { save(SellerShop(sellerId, "Shop", null)) }
        val service = ProductCatalogService(categories, products, products, shops, InMemoryMediaFileLookup(), InMemoryOrderHistoryLookup())
        val mapper = ManagedProductMapper(categories, shops)
        val write = ProductWriteController(service, mapper)
        val seller = CatalogActor(sellerId, CatalogRole.SELLER)
        val own = SaveProductRequest(title = "Книга", price = 10, categoryId = categoryId, stock = 1)
        val foreign = own.copy(sellerId = sellerId)
        assertThrows(InvalidProductCommandException::class.java) { write.create(seller, foreign, request) }
        assertThrows(InvalidProductCommandException::class.java) { write.create(admin, own, request) }
        assertEquals(201, write.create(seller, own, request).statusCode.value())
        assertEquals(sellerId, write.create(admin, foreign, request).body!!.sellerId)

        val archived = ProductModel(productId, sellerId, categoryId, "Книга", null, 10, ProductStatus.ARCHIVED, 0, null, now, now)
        val removing = mock(ProductCatalogService::class.java, Answer<Any?> { ProductRemoval(productId, archived, null) })
        val removed = ProductLifecycleController(removing, mapper).delete(seller, productId, request)
        assertEquals(409, removed.statusCode.value())
        assertEquals("Product archived", (removed.body as ProblemResponse).detail)

        val catalog = PublicCatalogService(categories, products, shops, CategoryVisibility(), PublicProductMapper(), null)
        val storefront = PublicSellerController(catalog, ProductDtoMapper(), ProductQueryMapper())
        for (name in listOf("f[sellerId]", "f[sellerId]!")) {
            assertThrows(InvalidCatalogQueryException::class.java, {
                storefront.listSellerProducts(sellerId, params(name to sellerId.toString()))
            }, name)
        }
        assertEquals(2, storefront.listSellerProducts(sellerId, params()).items.size)
        assertEquals(1, CategoryController(catalog, CategoryDtoMapper()).listCategories(params("tree" to "true")).size)
    }

    private fun card(title: String, category: String) = PublicProductCard(
        UUID.randomUUID(), title, null, 10, 1, categoryId, category, "books", emptyList<ProductImageRef>(),
        sellerId, "Shop", null, now, now,
    )

    private fun params(vararg values: Pair<String, String?>): LinkedMultiValueMap<String, String> {
        val result = LinkedMultiValueMap<String, String>()
        values.groupBy({ it.first }, { it.second }).forEach { (name, items) ->
            @Suppress("UNCHECKED_CAST")
            result.put(name, items.toMutableList() as MutableList<String>)
        }
        return result
    }

    private fun favoriteRow() = mapOf(
        "id" to productId, "title" to "Книга", "description" to null, "price" to 10L, "stock" to 1,
        "category_id" to categoryId, "category_name" to "Books", "category_slug" to "books", "seller_id" to sellerId,
        "status" to "ACTIVE", "rating_avg" to 0.0, "reviews_count" to 0, "created_at" to timestamp, "updated_at" to timestamp,
    )

    private fun reviewRow() = mapOf(
        "id" to entryId, "product_id" to productId, "author_id" to userId, "author_name" to null, "rating" to 5,
        "body_markdown" to null, "status" to "VISIBLE", "created_at" to timestamp, "updated_at" to timestamp,
    )

    private fun reportRow(type: String, author: UUID?) = mapOf(
        "id" to entryId, "entity_type" to type, "entity_id" to productId, "target_author_id" to author,
        "reporter_id" to userId, "reason_category" to "SPAM", "status" to "OPEN", "created_at" to timestamp,
    )

    private fun productRow() = mapOf(
        "id" to productId, "seller_id" to sellerId, "title" to "Книга", "description" to null, "price" to 10L,
        "stock" to 1, "category_id" to categoryId, "status" to "ACTIVE",
    )

    private fun caseRow(type: String, snapshot: String?) = mapOf(
        "id" to entryId, "entity_type" to type, "entity_id" to productId, "status" to "PENDING",
        "entity_snapshot" to snapshot, "created_at" to timestamp, "updated_at" to timestamp,
    )

    /** JdbcTemplate без базы: строки и COUNT задаёт тест, аргументы UPDATE и INSERT сохраняются. */
    private class FakeJdbc(
        private val count: (String) -> Long? = { null },
        private val rows: (String) -> List<Map<String, Any?>> = { emptyList() },
    ) {
        val updates = mutableListOf<Pair<String, List<Any?>>>()
        val template: JdbcTemplate = mock(JdbcTemplate::class.java, Answer<Any?> { call ->
            val sql = call.arguments.firstOrNull() as? String
            when {
                sql == null -> RETURNS_DEFAULTS.answer(call)
                call.method.name == "queryForObject" -> count(sql)
                call.method.name == "update" -> {
                    updates.add(sql to call.arguments.drop(1))
                    1
                }
                call.method.name == "query" -> when (val reader = call.arguments[1]) {
                    is RowMapper<*> -> rows(sql).mapIndexed { index, row -> reader.mapRow(resultSet(row), index) }
                    is RowCallbackHandler -> {
                        rows(sql).forEach { reader.processRow(resultSet(it)) }
                        null
                    }
                    else -> null
                }
                else -> RETURNS_DEFAULTS.answer(call)
            }
        })

        private fun resultSet(row: Map<String, Any?>): ResultSet =
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ResultSet::class.java)) { _, method, arguments ->
                val value = row[arguments?.firstOrNull()]
                when (method.returnType) {
                    Int::class.javaPrimitiveType -> (value as? Number)?.toInt() ?: 0
                    Long::class.javaPrimitiveType -> (value as? Number)?.toLong() ?: 0L
                    Double::class.javaPrimitiveType -> (value as? Number)?.toDouble() ?: 0.0
                    else -> value
                }
            } as ResultSet
    }
}
