package commerce.integration

import com.sun.net.httpserver.HttpServer
import commerce.CommerceApplication
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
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

/** Общий HTTP-контур Commerce: PostgreSQL и заглушка внутреннего API Catalog. */
@SpringBootTest(
    classes = [CommerceApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
abstract class CommerceHttpIntegrationSupport {
    @Value("\${local.server.port}")
    protected var port: Int = 0

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    protected val http: HttpClient = HttpClient.newHttpClient()
    protected val json: JsonMapper = JsonMapper.builder().build()

    protected val buyer: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    protected val otherBuyer: UUID = UUID.fromString("00000000-0000-0000-0000-000000000002")
    protected val sellerA: UUID = UUID.fromString("00000000-0000-0000-0000-000000000010")
    protected val sellerB: UUID = UUID.fromString("00000000-0000-0000-0000-000000000011")
    protected val admin: UUID = UUID.fromString("00000000-0000-0000-0000-000000000099")
    protected val productA: UUID = UUID.fromString("00000000-0000-0000-0000-000000000101")
    protected val productB: UUID = UUID.fromString("00000000-0000-0000-0000-000000000102")
    protected val mediaA: UUID = UUID.fromString("00000000-0000-0000-0000-000000000201")

    @BeforeEach
    fun resetCommerce() {
        catalogStatus = 200
        reserveConflict = false
        catalogItems = defaultCatalogItems()
        jdbc.execute(
            "TRUNCATE commerce.idempotency_keys, commerce.cart_items, commerce.bonus_transactions, commerce.order_items, commerce.orders, commerce.wallets CASCADE",
        )
    }

    protected fun call(
        method: String,
        path: String,
        body: String? = null,
        jwt: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        if (jwt != null) builder.header("Authorization", "Bearer $jwt")
        if (body != null) builder.header("Content-Type", "application/json")
        headers.forEach { (name, value) -> builder.header(name, value) }
        return http.send(
            builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    protected fun token(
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

    protected fun defaultCatalogItems(): String = catalogJson(
        product(productA, sellerA, "Shop A", "Item A", 500, 10, "ACTIVE", true, mediaA),
        product(productB, sellerB, "Shop B", "Item B", 200, 10, "ACTIVE", true, null),
    )

    protected fun catalogJson(vararg items: String): String =
        """{"items":[${items.joinToString(",")}]}"""

    protected fun product(
        productId: UUID,
        sellerId: UUID,
        companyName: String,
        title: String,
        price: Long,
        stock: Int,
        status: String,
        available: Boolean,
        imageMediaId: UUID?,
    ): String {
        val image = imageMediaId?.let { "\"$it\"" } ?: "null"
        return """{"productId":"$productId","sellerId":"$sellerId","companyName":"$companyName","title":"$title","price":$price,"stock":$stock,"status":"$status","available":$available,"imageMediaId":$image}"""
    }

    protected fun topUp(jwt: String, amount: Long) {
        val response = call(
            "POST",
            "/api/v1/wallet/top-up",
            body = """{"amount":$amount,"method":"FAKE_SBP"}""",
            jwt = jwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(200, response.statusCode(), response.body())
    }

    companion object {
        private const val SECRET = "marketplace-auth-default-secret-key-for-development-32bytes!"

        @Volatile
        @JvmStatic
        protected var catalogStatus = 200

        @Volatile
        @JvmStatic
        protected var reserveConflict = false

        @Volatile
        @JvmStatic
        protected var catalogItems = "{\"items\":[]}"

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
