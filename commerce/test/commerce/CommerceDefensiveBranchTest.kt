package commerce

import commerce.DAO.repositoryImpl.BonusTransactionRepositoryImpl
import commerce.DAO.repositoryImpl.CartRepositoryImpl
import commerce.DAO.repositoryImpl.OrderRepositoryImpl
import commerce.common.enums.BonusOperationType
import commerce.common.enums.CartProductStatus
import commerce.common.enums.OrderStatus
import commerce.config.SecurityConfig
import commerce.domain.model.AdminOrderQuery
import commerce.domain.model.BonusTransactionQuery
import commerce.domain.model.BuyerOrderQuery
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.model.SellerOrderQuery
import commerce.domain.service.CheckoutService
import commerce.domain.service.OrderService
import commerce.domain.service.WalletService
import commerce.domain.support.DirectTransactionRunner
import commerce.domain.support.InMemoryBonusTransactionRepository
import commerce.domain.support.InMemoryCartRepository
import commerce.domain.support.InMemoryCatalogProductLookup
import commerce.domain.support.InMemoryIdempotencyRepository
import commerce.domain.support.InMemoryOrderRepository
import commerce.domain.support.InMemoryWalletRepository
import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.FieldValidationException
import commerce.exception.InvalidCommerceQueryException
import commerce.exception.ResourceNotFoundException
import commerce.exception.ValidationBusinessException
import commerce.infrastructure.catalog.CatalogInternalClient
import commerce.infrastructure.persistence.TransactionRunnerImpl
import commerce.web.controller.InternalOrderController
import commerce.web.controller.InternalWalletController
import commerce.web.exception.GlobalExceptionHandler
import commerce.web.mapper.CommerceQueryMapper
import commerce.web.security.JwtAuthenticationFilter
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
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer
import org.springframework.core.MethodParameter
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.anything
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.client.RestClient
import java.lang.reflect.Proxy
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.Date
import java.util.UUID

/** Ветки commerce на неполных данных: пустые ответы базы, ошибки без текста и неверные токены. */
class CommerceDefensiveBranchTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val buyerId = UUID.fromString("00000000-0000-0000-0000-000000000020")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000101")

    @Test
    @DisplayName("Служебные ручки: пустой, отсутствующий и неверный токен")
    fun internalEndpointsRejectBadTokens() {
        val orders = orderService()
        val wallets = walletService()
        assertEquals(403, InternalOrderController(orders, " ").hasProduct(productId, "secret").statusCode.value())
        assertEquals(403, InternalWalletController(wallets, " ").openWallet(buyerId, "secret").statusCode.value())
        for (supplied in listOf(null, "wrong")) {
            assertEquals(403, InternalOrderController(orders, "secret").hasProduct(productId, supplied).statusCode.value())
            assertEquals(403, InternalWalletController(wallets, "secret").openWallet(buyerId, supplied).statusCode.value())
        }
        val answer = InternalOrderController(orders, "secret").hasProduct(productId, "secret").body
        assertFalse((answer as InternalOrderController.HasOrdersResponse).hasOrders)
        assertEquals(204, InternalWalletController(wallets, "secret").openWallet(buyerId, "secret").statusCode.value())
    }

    @Test
    @DisplayName("Ошибки без текста получают запасное описание")
    fun problemsWithoutMessageUseFallback() {
        val handler = GlobalExceptionHandler()
        val request = MockHttpServletRequest("GET", "/api/v1/orders")
        fun badRequest(exception: Exception) = handler.handleBadRequest(exception, request).body!!.detail
        assertEquals("Invalid request parameter", badRequest(mock(InvalidCommerceQueryException::class.java)))
        assertEquals("Invalid path, query, header, or JSON body", badRequest(IllegalStateException("x")))
        val parameter = MethodParameter(String::class.java.getMethod("length"), -1)
        assertEquals("Required header 'Idempotency-Key' is missing", badRequest(MissingRequestHeaderException("Idempotency-Key", parameter)))
        assertEquals("Access denied", handler.handleForbidden(mock(CommerceAccessDeniedException::class.java), request).body!!.detail)
        assertEquals("Resource not found", handler.handleNotFound(mock(ResourceNotFoundException::class.java), request).body!!.detail)
        assertEquals("Business conflict", handler.handleConflict(mock(BusinessConflictException::class.java), request).body!!.detail)
        assertEquals("Validation failed", handler.handleFieldValidation(mock(FieldValidationException::class.java), request).body!!.detail)
        assertEquals(
            "Unprocessable entity",
            handler.handleValidationBusiness(mock(ValidationBusinessException::class.java), request).body!!.detail,
        )
    }

    @Test
    @DisplayName("JWT без subject не даёт входа, пустые CORS origins отбрасываются")
    fun jwtWithoutSubjectAndBlankOrigins() {
        SecurityContextHolder.clearContext()
        val token = Jwts.builder().issuer("marketplace_auth").claim("token_use", "ACCESS").claim("role", "ROLE_BUYER")
            .expiration(Date.from(Instant.now().plusSeconds(600))).signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()
        val request = MockHttpServletRequest().apply { addHeader("Authorization", "Bearer $token") }
        JwtAuthenticationFilter(secret).doFilter(request, MockHttpServletResponse(), FilterChain { _, _ -> })
        assertNull(SecurityContextHolder.getContext().authentication)

        val cors = SecurityConfig().corsConfigurationSource("http://a.test, ,http://b.test")
        assertEquals(listOf("http://a.test", "http://b.test"), cors.corsConfigurations.values.single().allowedOrigins)
    }

    @Test
    @DisplayName("Корзина и бонусы: ноль изменённых строк и пустой COUNT")
    fun cartAndBonusRepositoriesHandleEmptyAnswers() {
        for (changed in listOf(0, 1)) {
            val cart = CartRepositoryImpl(mock(JdbcTemplate::class.java, Answer<Any?> { changed }))
            assertEquals(changed == 1, cart.updateQuantity(buyerId, productId, 2, now))
            assertEquals(changed == 1, cart.deleteItem(buyerId, productId))
        }
        val jdbc = NamedJdbc()
        val transactions = BonusTransactionRepositoryImpl(jdbc.template)
        assertEquals(0L, transactions.findByBuyerId(buyerId, BonusTransactionQuery()).total)
        assertFalse("operation_type IN" in jdbc.statements.first())
        jdbc.statements.clear()
        transactions.findByBuyerId(buyerId, BonusTransactionQuery(operationTypes = setOf(BonusOperationType.SELF_TOPUP)))
        assertTrue("operation_type IN" in jdbc.statements.first())
    }

    @Test
    @DisplayName("Заказы: поиск, фильтр статуса, пустой COUNT и заказ без позиций")
    fun orderRepositoryBuildsFiltersAndHandlesEmptyAnswers() {
        val empty = NamedJdbc()
        val repository = OrderRepositoryImpl(mock(JdbcTemplate::class.java), empty.template)
        for (blank in listOf(null, "   ")) {
            assertEquals(0L, repository.findBuyerOrders(buyerId, BuyerOrderQuery(q = blank)).total)
        }
        assertTrue(empty.statements.none { "ILIKE" in it })
        repository.findBuyerOrders(buyerId, BuyerOrderQuery(q = " 50% "))
        assertEquals("%50\\%%", empty.parameters.last().getValue("qPattern"))
        repository.findSellerOrders(sellerId, SellerOrderQuery())
        assertFalse("o.status IN" in empty.statements.last())
        repository.findSellerOrders(sellerId, SellerOrderQuery(statuses = setOf(OrderStatus.PAID)))
        assertTrue("o.status IN" in empty.statements.last())

        val orderId = UUID.randomUUID()
        val withoutItems = NamedJdbc(
            count = 1L,
            rows = listOf(
                mapOf(
                    "id" to orderId, "order_number" to "ORD-1", "buyer_id" to buyerId, "seller_id" to sellerId,
                    "total_amount" to 100L, "status" to "PAID", "created_at" to Timestamp.from(now), "updated_at" to Timestamp.from(now),
                ),
            ),
        )
        val order = OrderRepositoryImpl(mock(JdbcTemplate::class.java), withoutItems.template).findAdminOrders(AdminOrderQuery()).items.single()
        assertEquals(orderId, order.id)
        assertTrue(order.items.isEmpty())
    }

    @Test
    @DisplayName("Размер страницы больше ста и пустые значения списков отклоняются")
    fun queryMapperRejectsBoundaries() {
        val mapper = CommerceQueryMapper()
        val cases = listOf("size" to "101", "page" to "-1", "f[status]" to "PAID,", "f[sellerId]" to ",$sellerId")
        for ((name, value) in cases) {
            val request = MockHttpServletRequest().apply { addParameter(name, value) }
            assertThrows(InvalidCommerceQueryException::class.java, { mapper.adminOrderQuery(request) }, name)
        }
    }

    @Test
    @DisplayName("Транзакция без результата считается ошибкой")
    fun transactionRunnerRejectsNullResult() {
        val manager = mock(PlatformTransactionManager::class.java)
        `when`(manager.getTransaction(any())).thenReturn(SimpleTransactionStatus())
        val runner = TransactionRunnerImpl(manager)
        assertEquals("ok", runner.inTransaction { "ok" })
        assertThrows(IllegalStateException::class.java) { runner.inTransaction<String?> { null } }
    }

    @Test
    @DisplayName("Конфликт резерва без detail получает понятный текст")
    fun reserveConflictWithoutDetailUsesFallback() {
        for (body in listOf("""{"title":"Conflict"}""", """{"detail":null}""")) {
            val builder = RestClient.builder().baseUrl("http://stub")
            MockRestServiceServer.bindTo(builder).build().expect(anything())
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(body))
            val conflict = assertThrows(BusinessConflictException::class.java) {
                CatalogInternalClient(builder.build(), "token")
                    .reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
            }
            assertEquals("Недостаточно товара на складе", conflict.message, body)
        }
    }

    @Test
    @DisplayName("Заказ не найден, товар закончился или скрыт, причина начисления пуста")
    fun domainServicesRejectMissingData() {
        val orders = orderService()
        assertThrows(ResourceNotFoundException::class.java) { orders.cancelOrder(buyerId, UUID.randomUUID()) }
        assertThrows(ResourceNotFoundException::class.java) {
            orders.updateSellerOrderStatus(sellerId, UUID.randomUUID(), OrderStatus.IN_PROGRESS)
        }

        for ((stock, available) in listOf(0 to true, 5 to false)) {
            val cart = InMemoryCartRepository().apply { addOrIncrement(buyerId, productId, 1, now) }
            val catalog = InMemoryCatalogProductLookup().apply {
                put(CatalogProductSnapshot(productId, sellerId, "Shop", "Книга", 10, stock, CartProductStatus.ACTIVE, available, null))
            }
            val checkout = CheckoutService(
                cart, InMemoryWalletRepository(), InMemoryBonusTransactionRepository(), InMemoryOrderRepository(),
                InMemoryIdempotencyRepository(), catalog, DirectTransactionRunner(),
            )
            assertThrows(BusinessConflictException::class.java) { checkout.checkout(buyerId, UUID.randomUUID().toString(), null) }
        }

        for (reason in listOf(null, "   ")) {
            val error = assertThrows(FieldValidationException::class.java) {
                walletService().adminTopUp(sellerId, buyerId, UUID.randomUUID().toString(), 10, reason)
            }
            assertEquals(setOf("reason"), error.details.keys)
        }
    }

    private fun orderService() = OrderService(
        InMemoryOrderRepository(), InMemoryWalletRepository(), InMemoryBonusTransactionRepository(),
        InMemoryCatalogProductLookup(), DirectTransactionRunner(),
    )

    private fun walletService() = WalletService(
        InMemoryWalletRepository(), InMemoryBonusTransactionRepository(), InMemoryIdempotencyRepository(), DirectTransactionRunner(),
    )

    /** NamedParameterJdbcTemplate без базы: запоминает SQL и параметры, строки отдаёт только RowMapper. */
    private class NamedJdbc(private val count: Long? = null, private val rows: List<Map<String, Any?>> = emptyList()) {
        val statements = mutableListOf<String>()
        val parameters = mutableListOf<MapSqlParameterSource>()
        val template: NamedParameterJdbcTemplate = mock(NamedParameterJdbcTemplate::class.java, Answer<Any?> { call ->
            val sql = call.arguments.firstOrNull() as? String
            if (sql == null) {
                RETURNS_DEFAULTS.answer(call)
            } else {
                statements.add(sql)
                (call.arguments[1] as? MapSqlParameterSource)?.let(parameters::add)
                val reader = call.arguments.getOrNull(2)
                when {
                    call.method.name == "queryForObject" -> count
                    reader is RowMapper<*> -> rows.mapIndexed { index, row -> reader.mapRow(resultSet(row), index) }
                    else -> null
                }
            }
        })

        private fun resultSet(row: Map<String, Any?>): ResultSet =
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ResultSet::class.java)) { _, method, arguments ->
                val value = row[arguments?.firstOrNull()]
                when (method.returnType) {
                    Int::class.javaPrimitiveType -> (value as? Number)?.toInt() ?: 0
                    Long::class.javaPrimitiveType -> (value as? Number)?.toLong() ?: 0L
                    else -> value
                }
            } as ResultSet
    }
}
