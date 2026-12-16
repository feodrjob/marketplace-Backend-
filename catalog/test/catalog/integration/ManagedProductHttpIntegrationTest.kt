package catalog.integration

import catalog.CatalogApplication
import com.sun.net.httpserver.HttpServer
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.*
import java.time.Instant
import java.util.*
import tools.jackson.databind.json.JsonMapper

@SpringBootTest(classes = [CatalogApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["catalog.search.initialize-on-startup=false", "catalog.search.sync-enabled=false"])
class ManagedProductHttpIntegrationTest {
    @Value("\${local.server.port}") private var port: Int = 0
    @Autowired private lateinit var jdbc: JdbcTemplate
    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()
    private val owner = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private val category = UUID.randomUUID()
    private val own = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val foreign = UUID.fromString("00000000-0000-0000-0000-000000000002")

    @BeforeEach fun seed() {
        mediaItems = "[]"; mediaStatus = 200; historyBody = "{\"hasOrders\":false}"; historyStatus = 200
        jdbc.execute("TRUNCATE catalog.products, catalog.categories CASCADE")
        jdbc.update("INSERT INTO catalog.categories(id,name,slug) VALUES (?,?,?)", category, "Books", "books")
        for ((id, seller, status) in listOf(Triple(own, owner, "HIDDEN"), Triple(foreign, other, "ARCHIVED"))) {
            jdbc.update("INSERT INTO catalog.products(id,seller_id,category_id,title,price,stock,status,created_at) VALUES (?,?,?,?,?,10,?, '2026-12-01T00:00:00Z')",
                id, seller, category, "Book", 10, status)
        }
    }

    @Test fun enforcesAuthenticationAndOwnership() {
        assertEquals(401, call("GET", "/seller/products").statusCode())
        assertEquals(401, call("GET", "/seller/products", jwt = "invalid").statusCode())
        assertEquals(401, call("GET", "/seller/products", jwt = token(expires = Instant.now().minusSeconds(1))).statusCode())
        assertEquals(401, call("GET", "/seller/products", jwt = token(use = "REFRESH")).statusCode())
        assertEquals(403, call("GET", "/seller/products", jwt = token(role = "ROLE_BUYER")).statusCode())
        assertEquals(403, call("GET", "/admin/products", jwt = token()).statusCode())
        assertEquals(403, call("GET", "/seller/products/$foreign", jwt = token()).statusCode())
        assertEquals(404, call("GET", "/seller/products/${UUID.randomUUID()}", jwt = token()).statusCode())
        assertEquals(200, call("GET", "/admin/products/$foreign", jwt = token(role = "ROLE_ADMIN")).statusCode())
    }

    @Test fun listsAllStatusesWithFiltersAndStablePagination() {
        val ownPage = call("GET", "/seller/products", jwt = token())
        assertEquals(200, ownPage.statusCode(), ownPage.body())
        val page = json.readTree(ownPage.body())
        assertEquals(1, page["total"].asInt())
        assertEquals(own.toString(), page["items"][0]["id"].asText())
        assertEquals("HIDDEN", page["items"][0]["status"].asText())
        assertEquals("Books", page["items"][0]["categoryName"].asText())
        assertEquals(0, json.readTree(call("GET", "/seller/products?f%5Bstatus%5D=ACTIVE", jwt = token()).body())["total"].asInt())
        val admin = token(role = "ROLE_ADMIN")
        val second = json.readTree(call("GET", "/admin/products?size=1&page=1", jwt = admin).body())
        assertEquals(2, second["total"].asInt())
        assertEquals(foreign.toString(), second["items"][0]["id"].asText())
        val filtered = call("GET", "/admin/products?f%5Bstatus%5D=ARCHIVED&f%5BsellerId%5D=$other&f%5Bcategory%5D=books", jwt = admin)
        assertEquals(1, json.readTree(filtered.body())["total"].asInt())
        for (query in listOf("size=101", "page=-1", "size=1&size=2", "f%5Bstatus%5D=WRONG", "q=x", "f%5BsellerId%5D=$other")) {
            val response = call("GET", "/seller/products?$query", jwt = token())
            assertEquals(400, response.statusCode(), query + response.body())
            assertTrue(response.headers().firstValue("Content-Type").get().startsWith("application/problem+json"))
        }
    }

    @Test fun createsAndFullyReplacesWithoutChangingOwnerOrStatus() {
        val created = call("POST", "/seller/products", draft("  New book  "), token())
        assertEquals(201, created.statusCode(), created.body())
        val product = json.readTree(created.body())
        val id = product["id"].asText()
        assertEquals("/api/v1/seller/products/$id", created.headers().firstValue("Location").get())
        assertEquals("New book", product["title"].asText())
        assertEquals("ACTIVE", product["status"].asText())
        assertEquals(owner.toString(), product["sellerId"].asText())
        val updated = call("PUT", "/seller/products/$id", draft("Replacement"), token())
        assertEquals(200, updated.statusCode(), updated.body())
        assertEquals("Replacement", json.readTree(call("GET", "/seller/products/$id", jwt = token()).body())["title"].asText())
        assertEquals(403, call("PUT", "/seller/products/$foreign", draft("Denied"), token()).statusCode())
        assertEquals(422, call("POST", "/admin/products", draft("No seller"), token(role = "ROLE_ADMIN")).statusCode())
        val adminCreated = call("POST", "/admin/products", draft("Admin").dropLast(1) + ",\"sellerId\":\"$other\"}", token(role = "ROLE_ADMIN"))
        assertEquals(201, adminCreated.statusCode(), adminCreated.body())
        assertEquals(other.toString(), json.readTree(adminCreated.body())["sellerId"].asText())
        assertEquals(422, call("PUT", "/admin/products/$id", draft("Owner change").dropLast(1) + ",\"sellerId\":\"$other\"}", token(role = "ROLE_ADMIN")).statusCode())
    }

    @Test fun rejectsInvalidFieldsAndValidatesMediaOwnershipAndOrder() {
        for (body in listOf("{}", draft("   "), draft("x".repeat(256)), draft("Invalid", 0),
            draft("Invalid", -1))) {
            val response = call("POST", "/seller/products", body, token())
            assertEquals(422, response.statusCode(), response.body())
        }
        assertEquals(400, call("POST", "/seller/products", draft("Invalid").replace("10", "1.5"), token()).statusCode())
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        mediaItems = """[{"id":"$first","ownerId":"$owner","status":"CONFIRMED"},{"id":"$second","ownerId":"$owner","status":"CONFIRMED"}]"""
        val body = draft("Pictures").dropLast(1) + ",\"imageIds\":[\"$second\",\"$first\"]}"
        val created = call("POST", "/seller/products", body, token())
        assertEquals(201, created.statusCode(), created.body())
        val data = json.readTree(created.body())
        assertEquals(second.toString(), data["images"][0]["mediaId"].asText())
        assertEquals(0, data["images"][0]["sortOrder"].asInt())
        val id = data["id"].asText()
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM catalog.product_images WHERE product_id=?", Int::class.java, UUID.fromString(id)))
        assertEquals(200, call("PUT", "/seller/products/$id", draft("No pictures"), token()).statusCode())
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM catalog.product_images WHERE product_id=?", Int::class.java, UUID.fromString(id)))
        for (items in listOf("[]", mediaItems.replace("CONFIRMED", "PENDING"), mediaItems.replace(owner.toString(), other.toString()))) {
            mediaItems = items
            assertEquals(422, call("POST", "/seller/products", body, token()).statusCode())
        }
        mediaStatus = 503
        assertEquals(503, call("POST", "/seller/products", body, token()).statusCode())
    }

    @Test fun changesStatusAndKeepsArchivedTerminal() {
        val hidden = """{"status":"HIDDEN"}"""
        val active = """{"status":"ACTIVE"}"""
        assertEquals(200, call("PATCH", "/seller/products/$own/status", hidden, token()).statusCode())
        assertEquals(200, call("PATCH", "/seller/products/$own/status", active, token()).statusCode())
        assertEquals(200, call("PATCH", "/admin/products/$own/status", hidden, token(role = "ROLE_ADMIN")).statusCode())
        assertEquals(403, call("PATCH", "/seller/products/$foreign/status", active, token()).statusCode())
        assertEquals(409, call("PATCH", "/admin/products/$foreign/status", active, token(role = "ROLE_ADMIN")).statusCode())
        assertEquals(400, call("PATCH", "/seller/products/$own/status", """{"status":"ARCHIVED"}""", token()).statusCode())
        assertEquals(400, call("PATCH", "/seller/products/$own/status", "{}", token()).statusCode())
    }

    @Test fun deletesUnorderedAndCommitsArchiveForOrderedProduct() {
        assertEquals(403, call("DELETE", "/seller/products/$foreign", jwt = token()).statusCode())
        val deleted = call("DELETE", "/seller/products/$own", jwt = token())
        assertEquals(204, deleted.statusCode(), deleted.body())
        assertTrue(deleted.body().isEmpty())
        assertEquals(404, call("GET", "/seller/products/$own", jwt = token()).statusCode())
        historyBody = """{"hasOrders":true}"""
        val created = json.readTree(call("POST", "/seller/products", draft("Ordered"), token()).body())
        val id = created["id"].asText()
        val archived = call("DELETE", "/seller/products/$id", jwt = token())
        assertEquals(409, archived.statusCode(), archived.body())
        assertTrue(archived.headers().firstValue("Content-Type").get().startsWith("application/problem+json"))
        assertEquals("ARCHIVED", json.readTree(call("GET", "/seller/products/$id", jwt = token()).body())["status"].asText())
        assertEquals(409, call("PATCH", "/seller/products/$id/status", """{"status":"ACTIVE"}""", token()).statusCode())
    }

    @Test fun blocksDeletionWhenCommerceFailsOrReturnsMissingBoolean() {
        for (body in listOf("{}", "{\"hasOrders\":null}", "{\"hasOrders\":\"false\"}", "{\"hasOrders\":0}", "malformed")) {
            historyBody = body
            assertEquals(503, call("DELETE", "/seller/products/$own", jwt = token()).statusCode(), body)
            assertEquals("HIDDEN", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, own))
        }
        historyStatus = 503
        assertEquals(503, call("DELETE", "/seller/products/$own", jwt = token()).statusCode())
        assertEquals(200, call("GET", "/seller/products/$own", jwt = token()).statusCode())
    }

    @Test fun adminSellerDirectoryRequiresRoleAndForwardsAccessToken() {
        assertEquals(401, call("GET", "/admin/sellers").statusCode())
        assertEquals(403, call("GET", "/admin/sellers", jwt = token()).statusCode())
        val response = call("GET", "/admin/sellers?q=Shop%20%2B%20%26%20test&page=0&size=1", jwt = token(role = "ROLE_ADMIN"))
        assertEquals(200, response.statusCode(), response.body())
        assertEquals("shop@example.org", json.readTree(response.body())["items"][0]["email"].asText())
        assertTrue(java.net.URLDecoder.decode(directoryQuery, Charsets.UTF_8).contains("q=Shop + & test"), directoryQuery)
        assertTrue(directoryAuth.startsWith("Bearer "))
        assertEquals(400, call("GET", "/admin/sellers?size=101", jwt = token(role = "ROLE_ADMIN")).statusCode())
    }

    @Test fun updatesStockAtomicallyAndTransitionsVisibilityAndReserves() {
        val created = json.readTree(call("POST", "/seller/products", draft("Арбуз", stock = 0), token()).body())
        val id = created["id"].asText()
        assertEquals("HIDDEN", created["status"].asText())
        assertEquals(0, created["stock"].asInt())
        val zeroStatusResp = call("PATCH", "/seller/products/$id/status", """{"status":"ACTIVE"}""", token())
        assertEquals(409, zeroStatusResp.statusCode())
        assertEquals("Нельзя опубликовать товар с нулевым остатком", json.readTree(zeroStatusResp.body())["detail"].asText())

        val editedToActive = json.readTree(call("PUT", "/seller/products/$id", draft("Арбуз 2", stock = 2), token()).body())
        assertEquals(2, editedToActive["stock"].asInt())
        assertEquals("ACTIVE", editedToActive["status"].asText())

        val editedToZero = json.readTree(call("PUT", "/seller/products/$id", draft("Арбуз 0", stock = 0), token()).body())
        assertEquals(0, editedToZero["stock"].asInt())
        assertEquals("HIDDEN", editedToZero["status"].asText())

        val stocked = json.readTree(call("PATCH", "/seller/products/$id/stock", """{"stock":100}""", token()).body())
        assertEquals(100, stocked["stock"].asInt())
        assertEquals("ACTIVE", stocked["status"].asText())

        val replenished = json.readTree(call("PATCH", "/seller/products/$id/stock", """{"delta":50}""", token()).body())
        assertEquals(150, replenished["stock"].asInt())

        val reserveAll = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/products/reserve-stock"))
                .header("Content-Type", "application/json")
                .header("X-Internal-Token", "test-internal-token")
                .POST(HttpRequest.BodyPublishers.ofString("""{"items":[{"productId":"$id","quantity":150}]}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, reserveAll.statusCode(), reserveAll.body())
        val afterSoldOut = json.readTree(call("GET", "/seller/products/$id", jwt = token()).body())
        assertEquals(0, afterSoldOut["stock"].asInt())
        assertEquals("HIDDEN", afterSoldOut["status"].asText())

        val released = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/products/release-stock"))
                .header("Content-Type", "application/json")
                .header("X-Internal-Token", "test-internal-token")
                .POST(HttpRequest.BodyPublishers.ofString("""{"items":[{"productId":"$id","quantity":20}]}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(204, released.statusCode())
        val afterCancel = json.readTree(call("GET", "/seller/products/$id", jwt = token()).body())
        assertEquals(20, afterCancel["stock"].asInt())
        assertEquals("ACTIVE", afterCancel["status"].asText())
    }

    @Test fun internalValidateBatchChecksTokenAndReturnsProductsAndImages() {
        val activeId = UUID.randomUUID()
        val coverId = UUID.randomUUID()
        val secondId = UUID.randomUUID()
        jdbc.update(
            "INSERT INTO catalog.products(id,seller_id,category_id,title,price,stock,status,created_at) VALUES (?,?,?,?,?,10,'ACTIVE','2026-12-01T00:00:00Z')",
            activeId, owner, category, "Active Book", 350,
        )
        jdbc.update(
            "INSERT INTO catalog.product_images(product_id,media_id,sort_order) VALUES (?,?,2),(?,?,0)",
            activeId, secondId, activeId, coverId,
        )

        val unauthorized = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/products/validate-batch"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""{"productIds":["$activeId"]}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, unauthorized.statusCode())

        val valid = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/products/validate-batch"))
                .header("Content-Type", "application/json")
                .header("X-Internal-Token", "test-internal-token")
                .POST(HttpRequest.BodyPublishers.ofString("""{"productIds":["$activeId","$own","${UUID.randomUUID()}"]}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, valid.statusCode(), valid.body())
        val items = json.readTree(valid.body())["items"]
        assertEquals(2, items.size())
        assertEquals(activeId.toString(), items[0]["productId"].stringValue())
        assertEquals("Shop", items[0]["companyName"].stringValue())
        assertEquals(350L, items[0]["price"].asLong())
        assertTrue(items[0]["available"].asBoolean())
        assertEquals(coverId.toString(), items[0]["imageMediaId"].stringValue())
        assertEquals(own.toString(), items[1]["productId"].stringValue())
        assertFalse(items[1]["available"].asBoolean())
    }

    private fun draft(title: String, price: Long = 10, stock: Int = 10) = """{"title":"$title","price":$price,"stock":$stock,"categoryId":"$category"}"""

    private fun call(method: String, path: String, body: String? = null, jwt: String? = null): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/api/v1$path"))
        if (jwt != null) builder.header("Authorization", "Bearer $jwt")
        if (body != null) builder.header("Content-Type", "application/json")
        return http.send(builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun token(role: String = "ROLE_SELLER", use: String = "ACCESS", expires: Instant = Instant.now().plusSeconds(120)): String =
        Jwts.builder().issuer("marketplace_auth").subject(owner.toString()).claim("role", role).claim("token_use", use)
            .expiration(Date.from(expires)).signWith(Keys.hmacShaKeyFor(SECRET.toByteArray())).compact()

    companion object {
        @Volatile private var directoryQuery = ""
        @Volatile private var directoryAuth = ""
        @Volatile private var historyBody = "{\"hasOrders\":false}"
        @Volatile private var historyStatus = 200
        @Volatile private var mediaItems = "[]"
        @Volatile private var mediaStatus = 200
        private const val SECRET = "marketplace-auth-default-secret-key-for-development-32bytes!"
        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine").apply { start() }
        private val auth = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/v1/sellers/") { exchange ->
                val seller = exchange.requestURI.path.split('/')[4]
                val bytes = """{"sellerId":"$seller","companyName":"Shop","description":null}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            createContext("/api/v1/admin/sellers") { exchange ->
                directoryQuery = exchange.requestURI.rawQuery ?: ""
                directoryAuth = exchange.requestHeaders.getFirst("Authorization") ?: ""
                val bytes = """{"items":[{"sellerId":"00000000-0000-0000-0000-000000000001","companyName":"Shop","email":"shop@example.org"}],"page":0,"size":1,"total":1}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            createContext("/internal/orders/has-product/") { exchange ->
                assertEquals("test-internal-token", exchange.requestHeaders.getFirst("X-Internal-Token"))
                val bytes = historyBody.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(historyStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            createContext("/internal/media/lookup") { exchange ->
                assertEquals("test-internal-token", exchange.requestHeaders.getFirst("X-Internal-Token"))
                val bytes = """{"items":$mediaItems}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(mediaStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }
        @JvmStatic @DynamicPropertySource fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("catalog.commerce.internal-token") { "test-internal-token" }
            registry.add("catalog.commerce.base-url") { "http://127.0.0.1:${auth.address.port}" }
            registry.add("catalog.media.internal-token") { "test-internal-token" }
            registry.add("catalog.media.base-url") { "http://127.0.0.1:${auth.address.port}" }
            registry.add("catalog.auth.base-url") { "http://127.0.0.1:${auth.address.port}" }
        }
    }
}
