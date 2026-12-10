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
        jdbc.execute("TRUNCATE catalog.products, catalog.categories CASCADE")
        jdbc.update("INSERT INTO catalog.categories(id,name,slug) VALUES (?,?,?)", category, "Books", "books")
        for ((id, seller, status) in listOf(Triple(own, owner, "HIDDEN"), Triple(foreign, other, "ARCHIVED"))) {
            jdbc.update("INSERT INTO catalog.products(id,seller_id,category_id,title,price,status,created_at) VALUES (?,?,?,?,?,?, '2026-12-01T00:00:00Z')",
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
            start()
        }
        @JvmStatic @DynamicPropertySource fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("catalog.auth.base-url") { "http://127.0.0.1:${auth.address.port}" }
        }
    }
}
