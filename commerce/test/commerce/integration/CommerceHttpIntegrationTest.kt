package commerce.integration

import com.sun.net.httpserver.HttpServer
import commerce.CommerceApplication
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.Date
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@SpringBootTest(
    classes = [CommerceApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
class CommerceHttpIntegrationTest {
    @Value("\${local.server.port}")
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private val buyer = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val otherBuyer = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val sellerA = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val sellerB = UUID.fromString("00000000-0000-0000-0000-000000000011")
    private val admin = UUID.fromString("00000000-0000-0000-0000-000000000099")
    private val productA = UUID.fromString("00000000-0000-0000-0000-000000000101")
    private val productB = UUID.fromString("00000000-0000-0000-0000-000000000102")
    private val mediaA = UUID.fromString("00000000-0000-0000-0000-000000000201")

    @BeforeEach
    fun reset() {
        catalogStatus = 200
        catalogItems = defaultCatalogItems()
        jdbc.execute(
            "TRUNCATE commerce.idempotency_keys, commerce.cart_items, commerce.bonus_transactions, commerce.order_items, commerce.orders, commerce.wallets CASCADE",
        )
    }

    @Test
    fun enforcesJwtRolesInternalTokenAndOpenApi() {
        assertEquals(401, call("GET", "/api/v1/cart").statusCode())
        assertEquals(401, call("GET", "/api/v1/cart", jwt = token(buyer, use = "REFRESH")).statusCode())
        assertEquals(403, call("GET", "/api/v1/cart", jwt = token(sellerA, role = "ROLE_SELLER")).statusCode())
        assertEquals(403, call("GET", "/api/v1/seller/orders", jwt = token(buyer, role = "ROLE_BUYER")).statusCode())
        assertEquals(403, call("GET", "/api/v1/admin/orders", jwt = token(sellerA, role = "ROLE_SELLER")).statusCode())

        val unauthorizedInternal = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/orders/has-product/$productA")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, unauthorizedInternal.statusCode())

        val apiDocs = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/v3/api-docs")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, apiDocs.statusCode())
        assertFalse(apiDocs.body().contains("/internal/orders/has-product"))

        val staticYaml = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/openapi/commerce.yaml")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, staticYaml.statusCode())
    }

    @Test
    fun fullMarketplaceFlowTopUpCartCheckoutSplitCancelSellerStatsAndInternalCheck() {
        val buyerJwt = token(buyer, role = "ROLE_BUYER")
        val sellerAJwt = token(sellerA, role = "ROLE_SELLER")
        val sellerBJwt = token(sellerB, role = "ROLE_SELLER")
        val adminJwt = token(admin, role = "ROLE_ADMIN")

        // Validation 422 details & 400 checks
        val invalidTopUp = call(
            "POST",
            "/api/v1/wallet/top-up",
            body = """{"amount":60000,"method":"FAKE_SBP"}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(422, invalidTopUp.statusCode(), invalidTopUp.body())
        assertEquals("ValidationError", json.readTree(invalidTopUp.body())["type"].stringValue())
        assertTrue(json.readTree(invalidTopUp.body())["details"].has("amount"))

        val floatAmount = call(
            "POST",
            "/api/v1/wallet/top-up",
            body = """{"amount":10.5,"method":"FAKE_SBP"}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(400, floatAmount.statusCode())

        // Self top-up + Admin top-up with idempotency
        val selfKey = UUID.randomUUID().toString()
        val selfTopUp = call(
            "POST",
            "/api/v1/wallet/top-up",
            body = """{"amount":1000,"method":"FAKE_SBP"}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to selfKey),
        )
        assertEquals(200, selfTopUp.statusCode(), selfTopUp.body())
        assertEquals(1000L, json.readTree(selfTopUp.body())["wallet"]["balance"].asLong())

        val adminTopUp = call(
            "POST",
            "/api/v1/admin/wallets/$buyer/top-up",
            body = """{"amount":500,"reason":"Bonus"}""",
            jwt = adminJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(200, adminTopUp.statusCode(), adminTopUp.body())
        assertEquals(1500L, json.readTree(adminTopUp.body())["wallet"]["balance"].asLong())

        // Add items from two sellers
        assertEquals(
            201,
            call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":2}""", buyerJwt).statusCode(),
        )
        val cartRes = call("POST", "/api/v1/cart/items", """{"productId":"$productB","quantity":1}""", buyerJwt)
        assertEquals(201, cartRes.statusCode(), cartRes.body())
        assertEquals(1200L, json.readTree(cartRes.body())["totalAmount"].asLong())

        // Checkout with split across 2 sellers
        val checkoutKey = UUID.randomUUID().toString()
        val checkout = call(
            "POST",
            "/api/v1/orders/checkout",
            body = """{"expectedTotalAmount":1200}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to checkoutKey),
        )
        assertEquals(201, checkout.statusCode(), checkout.body())
        val checkoutJson = json.readTree(checkout.body())
        assertEquals(2, checkoutJson["orders"].size())
        assertEquals(2, checkoutJson["transactions"].size())
        assertEquals(300L, checkoutJson["remainingBalance"].asLong())

        val orderAId = checkoutJson["orders"].first { it["sellerId"].stringValue() == sellerA.toString() }["id"].stringValue()
        val orderBId = checkoutJson["orders"].first { it["sellerId"].stringValue() == sellerB.toString() }["id"].stringValue()

        // Internal has-product check
        val hasProduct = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/orders/has-product/$productA"))
                .header("X-Internal-Token", "test-internal-token")
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, hasProduct.statusCode())
        assertTrue(json.readTree(hasProduct.body())["hasOrders"].asBoolean())

        // Buyer cancels orderA -> gets refund 1000 (balance 300 + 1000 = 1300)
        val cancelled = call("POST", "/api/v1/orders/$orderAId/cancel", jwt = buyerJwt)
        assertEquals(200, cancelled.statusCode(), cancelled.body())
        assertEquals("CANCELLED", json.readTree(cancelled.body())["status"].stringValue())
        assertEquals(1300L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())

        // Seller B progresses orderB to COMPLETED and checks stats
        assertEquals(403, call("GET", "/api/v1/seller/orders/$orderBId", jwt = sellerAJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/seller/orders/$orderBId", jwt = sellerBJwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/seller/orders/$orderBId/status", """{"status":"IN_PROGRESS"}""", sellerBJwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/seller/orders/$orderBId/status", """{"status":"COMPLETED"}""", sellerBJwt).statusCode())

        val stats = json.readTree(call("GET", "/api/v1/seller/orders/stats", jwt = sellerBJwt).body())
        assertEquals(1L, stats["completedOrders"].asLong())
        assertEquals(200L, stats["earnedAmount"].asLong())
        assertEquals(0L, stats["activeOrders"].asLong())

        // Admin filters, search, wallet history, cart patch/delete, and unknown query param 400
        val buyerOrdersByTitle = call("GET", "/api/v1/orders?q=Item%20B", jwt = buyerJwt)
        assertEquals(200, buyerOrdersByTitle.statusCode())
        assertEquals(1, json.readTree(buyerOrdersByTitle.body())["total"].asInt())

        val walletHistory = call("GET", "/api/v1/wallet/transactions?f%5BoperationType%5D=SELF_TOPUP,ORDER_REFUND", jwt = buyerJwt)
        assertEquals(200, walletHistory.statusCode())
        assertEquals(2, json.readTree(walletHistory.body())["total"].asInt())

        val adminOrderDetail = call("GET", "/api/v1/admin/orders/$orderBId", jwt = adminJwt)
        assertEquals(200, adminOrderDetail.statusCode())
        assertEquals(409, call("PATCH", "/api/v1/admin/orders/$orderBId/status", """{"status":"IN_PROGRESS"}""", adminJwt).statusCode())

        val adminFiltered = call("GET", "/api/v1/admin/orders?f%5BsellerId%5D=$sellerB&f%5Bstatus%5D=COMPLETED", jwt = adminJwt)
        assertEquals(200, adminFiltered.statusCode())
        assertEquals(1, json.readTree(adminFiltered.body())["total"].asInt())
        assertEquals(400, call("GET", "/api/v1/orders?unknown=1", jwt = buyerJwt).statusCode())

        // Cart update, clear, and empty-body checkout without Content-Type
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        val updatedCart = call("PATCH", "/api/v1/cart/items/$productA", """{"quantity":4}""", buyerJwt)
        assertEquals(200, updatedCart.statusCode())
        assertEquals(2000L, json.readTree(updatedCart.body())["totalAmount"].asLong())
        assertEquals(204, call("DELETE", "/api/v1/cart", jwt = buyerJwt).statusCode())
        assertEquals(0, json.readTree(call("GET", "/api/v1/cart", jwt = buyerJwt).body())["items"].size())

        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productB","quantity":1}""", buyerJwt).statusCode())
        val emptyBodyCheckout = call(
            "POST",
            "/api/v1/orders/checkout",
            body = null,
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(201, emptyBodyCheckout.statusCode(), emptyBodyCheckout.body())

        // Balance == sum(journal)
        val walletBalance = jdbc.queryForObject("SELECT balance FROM commerce.wallets WHERE buyer_id=?", Long::class.java, buyer)
        val journalSum = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM commerce.bonus_transactions WHERE buyer_id=?", Long::class.java, buyer)
        assertEquals(walletBalance, journalSum)
    }

    @Test
    fun concurrentCheckoutsAndCancellationsRespectRowLocks() {
        val buyerJwt = token(buyer, role = "ROLE_BUYER")
        val sellerAJwt = token(sellerA, role = "ROLE_SELLER")

        // Top-up exactly 1000 (enough for 1 checkout of productA x2 = 1000, not 2)
        call(
            "POST",
            "/api/v1/wallet/top-up",
            body = """{"amount":1000,"method":"FAKE_SBP"}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":2}""", buyerJwt)

        val pool = Executors.newFixedThreadPool(2)
        val checkoutFutures = listOf(
            Callable {
                call(
                    "POST",
                    "/api/v1/orders/checkout",
                    body = "{}",
                    jwt = buyerJwt,
                    headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
                ).statusCode()
            },
            Callable {
                call(
                    "POST",
                    "/api/v1/orders/checkout",
                    body = "{}",
                    jwt = buyerJwt,
                    headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
                ).statusCode()
            },
        ).map { pool.submit(it) }

        val checkoutStatuses = checkoutFutures.map { it.get() }.sorted()
        assertEquals(listOf(201, 422), checkoutStatuses)
        assertEquals(0L, jdbc.queryForObject("SELECT balance FROM commerce.wallets WHERE buyer_id=?", Long::class.java, buyer))

        val orderId = jdbc.queryForObject("SELECT id FROM commerce.orders WHERE buyer_id=?", UUID::class.java, buyer)!!
        call("PATCH", "/api/v1/seller/orders/$orderId/status", """{"status":"IN_PROGRESS"}""", sellerAJwt)

        // Race: buyer cancels vs seller completes (PS-15)
        val raceFutures = listOf(
            Callable { call("POST", "/api/v1/orders/$orderId/cancel", jwt = buyerJwt).statusCode() },
            Callable { call("PATCH", "/api/v1/seller/orders/$orderId/status", """{"status":"COMPLETED"}""", sellerAJwt).statusCode() },
        ).map { pool.submit(it) }
        val raceStatuses = raceFutures.map { it.get() }.sorted()
        assertEquals(listOf(200, 409), raceStatuses)

        val finalStatus = jdbc.queryForObject("SELECT status FROM commerce.orders WHERE id=?", String::class.java, orderId)
        val finalBalance = jdbc.queryForObject("SELECT balance FROM commerce.wallets WHERE buyer_id=?", Long::class.java, buyer)!!
        val journalSum = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM commerce.bonus_transactions WHERE buyer_id=?", Long::class.java, buyer)!!
        assertEquals(finalBalance, journalSum)
        assertTrue((finalStatus == "CANCELLED" && finalBalance == 1000L) || (finalStatus == "COMPLETED" && finalBalance == 0L))
        pool.shutdown()
    }

    @Test
    fun returns503WhenCatalogIsUnavailable() {
        val buyerJwt = token(buyer, role = "ROLE_BUYER")
        catalogStatus = 503
        val response = call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt)
        assertEquals(503, response.statusCode())
    }

    private fun call(
        method: String,
        path: String,
        body: String? = null,
        jwt: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        if (jwt != null) builder.header("Authorization", "Bearer $jwt")
        if (body != null) builder.header("Content-Type", "application/json")
        headers.forEach { (k, v) -> builder.header(k, v) }
        return http.send(
            builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    private fun token(
        subject: UUID,
        role: String = "ROLE_BUYER",
        use: String = "ACCESS",
        expires: Instant = Instant.now().plusSeconds(120),
    ): String = Jwts.builder()
        .issuer("marketplace_auth")
        .subject(subject.toString())
        .claim("role", role)
        .claim("token_use", use)
        .expiration(Date.from(expires))
        .signWith(Keys.hmacShaKeyFor(SECRET.toByteArray()))
        .compact()

    private fun defaultCatalogItems(): String = """
        {"items":[
            {"productId":"$productA","sellerId":"$sellerA","companyName":"Shop A","title":"Item A","price":500,"stock":10,"status":"ACTIVE","available":true,"imageMediaId":"$mediaA"},
            {"productId":"$productB","sellerId":"$sellerB","companyName":"Shop B","title":"Item B","price":200,"stock":10,"status":"ACTIVE","available":true,"imageMediaId":null}
        ]}
    """.trimIndent()

    companion object {
        private const val SECRET = "marketplace-auth-default-secret-key-for-development-32bytes!"

        @Volatile
        private var catalogStatus = 200

        @Volatile
        private var reserveConflict = false

        @Volatile
        private var catalogItems = "{\"items\":[]}"

        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine").apply { start() }

        private val catalogServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/internal/products/validate-batch") { exchange ->
                assertEquals("test-internal-token", exchange.requestHeaders.getFirst("X-Internal-Token"))
                val bytes = catalogItems.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(catalogStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            createContext("/internal/products/reserve-stock") { exchange ->
                assertEquals("test-internal-token", exchange.requestHeaders.getFirst("X-Internal-Token"))
                val status = if (reserveConflict) 409 else catalogStatus
                val body = if (reserveConflict) """{"detail":"Недостаточно товара на складе"}""" else """{"items":[]}"""
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", if (reserveConflict) "application/problem+json" else "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            createContext("/internal/products/release-stock") { exchange ->
                assertEquals("test-internal-token", exchange.requestHeaders.getFirst("X-Internal-Token"))
                exchange.sendResponseHeaders(if (catalogStatus == 200) 204 else catalogStatus, -1)
                exchange.responseBody.close()
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("commerce.internal.token") { "test-internal-token" }
            registry.add("commerce.catalog.internal-token") { "test-internal-token" }
            registry.add("commerce.catalog.base-url") { "http://127.0.0.1:${catalogServer.address.port}" }
        }
    }
}
