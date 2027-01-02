package auth.web

import auth.AuthApplication
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.Date
import java.util.UUID

/** Админ-список пользователей, баны и внутренний API ограничений. */
@SpringBootTest(classes = [AuthApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminUserRestrictionsIntegrationTest {
    @Value("\${local.server.port}") private var port: Int = 0
    @Autowired private lateinit var jdbc: JdbcTemplate
    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()
    private val buyer = UUID.fromString("00000000-0000-0000-0000-000000000021")
    private val seller = UUID.fromString("00000000-0000-0000-0000-000000000031")
    private val admin = UUID.fromString("00000000-0000-0000-0000-000000000041")

    @BeforeEach
    fun seed() {
        jdbc.execute("TRUNCATE auth.users CASCADE")
        jdbc.update("INSERT INTO auth.users(id,email,password_hash,role,theme) VALUES (?,?,?,'BUYER','DARK')", buyer, "buyer@example.org", "unused")
        jdbc.update("INSERT INTO auth.buyer_profiles(user_id,full_name,phone) VALUES (?,?,?)", buyer, "Ivan Buyer", "+7000")
        jdbc.update("INSERT INTO auth.users(id,email,password_hash,role) VALUES (?,?,?,'SELLER')", seller, "seller@example.org", "unused")
        jdbc.update("INSERT INTO auth.seller_profiles(user_id,company_name,inn,description) VALUES (?,?,?,?)", seller, "Romashka", "7701234567", "shop")
        jdbc.update("INSERT INTO auth.users(id,email,password_hash,role) VALUES (?,?,?,'ADMIN')", admin, "admin@example.org", "unused")
    }

    @Test
    @DisplayName("Админ ищет аккаунты, ставит и снимает ограничения")
    fun listsUsersAndManagesRestrictions() {
        assertEquals(401, call("GET", "/api/v1/admin/users").statusCode())
        assertEquals(403, call("GET", "/api/v1/admin/users", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(422, call("GET", "/api/v1/admin/users?page=-1", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(422, call("GET", "/api/v1/admin/users?size=0", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(422, call("GET", "/api/v1/admin/users?size=101", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/api/v1/admin/users?q=%20", jwt = token(admin, "ROLE_ADMIN")).statusCode())

        val all = json.readTree(call("GET", "/api/v1/admin/users", jwt = token(admin, "ROLE_ADMIN")).body())
        assertEquals(3, all["total"].asInt())
        assertEquals(1, json.readTree(call("GET", "/api/v1/admin/users?q=romashka", jwt = token(admin, "ROLE_ADMIN")).body())["total"].asInt())
        assertEquals(1, json.readTree(call("GET", "/api/v1/admin/users?q=ivan", jwt = token(admin, "ROLE_ADMIN")).body())["total"].asInt())
        assertEquals(1, json.readTree(call("GET", "/api/v1/admin/users?role=SELLER", jwt = token(admin, "ROLE_ADMIN")).body())["total"].asInt())
        assertEquals(3, json.readTree(call("GET", "/api/v1/admin/users?status=ACTIVE", jwt = token(admin, "ROLE_ADMIN")).body())["total"].asInt())
        assertEquals(0, json.readTree(call("GET", "/api/v1/admin/users?status=BANNED", jwt = token(admin, "ROLE_ADMIN")).body())["total"].asInt())

        val card = json.readTree(call("GET", "/api/v1/admin/users/$buyer", jwt = token(admin, "ROLE_ADMIN")).body())
        assertEquals("buyer@example.org", card["email"].asText())
        assertEquals("DARK", card["theme"].asText())
        assertEquals(404, call("GET", "/api/v1/admin/users/${UUID.randomUUID()}", jwt = token(admin, "ROLE_ADMIN")).statusCode())

        assertEquals(422, call("POST", "/api/v1/admin/users/$buyer/restrictions", "{}", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(422, call("POST", "/api/v1/admin/users/$buyer/restrictions", """{"type":"LOGIN"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(422, call("POST", "/api/v1/admin/users/$buyer/restrictions", """{"type":"LOGIN","reason":"  "}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(
            422,
            call(
                "POST",
                "/api/v1/admin/users/$buyer/restrictions",
                """{"type":"LOGIN","reason":"spam","expiresAt":"2020-01-01T00:00:00Z"}""",
                token(admin, "ROLE_ADMIN"),
            ).statusCode(),
        )
        assertEquals(
            404,
            call("POST", "/api/v1/admin/users/${UUID.randomUUID()}/restrictions", """{"type":"LOGIN","reason":"spam"}""", token(admin, "ROLE_ADMIN")).statusCode(),
        )

        val banned = call(
            "POST",
            "/api/v1/admin/users/$buyer/restrictions",
            """{"type":"LOGIN","reason":"fraud","expiresAt":"${Instant.now().plusSeconds(30L * 86400)}"}""",
            token(admin, "ROLE_ADMIN"),
        )
        assertEquals(200, banned.statusCode(), banned.body())
        assertEquals("LOGIN", json.readTree(banned.body())["type"].asText())
        assertEquals(1, json.readTree(call("GET", "/api/v1/admin/users?status=BANNED", jwt = token(admin, "ROLE_ADMIN")).body())["total"].asInt())
        assertEquals("BANNED", json.readTree(call("GET", "/api/v1/admin/users/$buyer", jwt = token(admin, "ROLE_ADMIN")).body())["status"].asText())

        val reviews = call("POST", "/api/v1/admin/users/$buyer/restrictions", """{"type":"REVIEWS","reason":"toxic"}""", token(admin, "ROLE_ADMIN"))
        assertEquals(200, reviews.statusCode(), reviews.body())
        val updated = call("POST", "/api/v1/admin/users/$buyer/restrictions", """{"type":"REVIEWS","reason":"still toxic"}""", token(admin, "ROLE_ADMIN"))
        assertEquals("still toxic", json.readTree(updated.body())["reason"].asText())

        assertEquals(403, internal(buyer, null).statusCode())
        assertEquals(403, internal(buyer, "wrong").statusCode())
        val internalOk = internal(buyer, "test-internal-token")
        assertEquals(200, internalOk.statusCode(), internalOk.body())
        assertEquals(2, json.readTree(internalOk.body())["restrictions"].size())
        assertEquals(404, internal(UUID.randomUUID(), "test-internal-token").statusCode())

        assertEquals(404, call("DELETE", "/api/v1/admin/users/${UUID.randomUUID()}/restrictions/LOGIN", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(204, call("DELETE", "/api/v1/admin/users/$buyer/restrictions/LOGIN", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(204, call("DELETE", "/api/v1/admin/users/$buyer/restrictions/REVIEWS", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("ACTIVE", json.readTree(call("GET", "/api/v1/admin/users/$buyer", jwt = token(admin, "ROLE_ADMIN")).body())["status"].asText())
        assertTrue(json.readTree(internal(buyer, "test-internal-token").body())["restrictions"].isEmpty)
    }

    private fun call(method: String, path: String, body: String? = null, jwt: String? = null): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        if (jwt != null) builder.header("Authorization", "Bearer $jwt")
        if (body != null) builder.header("Content-Type", "application/json")
        return http.send(
            builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    private fun internal(userId: UUID, token: String?): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/internal/users/$userId/restrictions")).GET()
        if (token != null) builder.header("X-Internal-Token", token)
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun token(subject: UUID, role: String): String =
        Jwts.builder().issuer("marketplace_auth").subject(subject.toString()).claim("email", "admin@example.org")
            .claim("role", role).claim("token_use", "ACCESS").expiration(Date.from(Instant.now().plusSeconds(180)))
            .signWith(Keys.hmacShaKeyFor(SECRET.toByteArray())).compact()

    companion object {
        private const val SECRET = "marketplace-auth-default-secret-key-for-development-32bytes!"
        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine").apply { start() }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("auth.catalog.internal-token") { "test-internal-token" }
        }
    }
}
