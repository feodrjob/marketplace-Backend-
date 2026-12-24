package auth.web

import auth.AuthApplication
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
import java.net.URI
import java.net.http.*
import java.time.Instant
import java.util.*
import tools.jackson.databind.json.JsonMapper

@SpringBootTest(classes = [AuthApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminSellerDirectoryIntegrationTest {
    @Value("\${local.server.port}") private var port: Int = 0
    @Autowired private lateinit var jdbc: JdbcTemplate
    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    @BeforeEach fun seed() {
        jdbc.execute("TRUNCATE auth.users CASCADE")
        for (i in 1..2) {
            val id = UUID.fromString("00000000-0000-0000-0000-00000000000$i")
            jdbc.update("INSERT INTO auth.users(id,email,password_hash,role) VALUES (?,?,?,'SELLER')", id, "seller$i@example.org", "unused")
            jdbc.update("INSERT INTO auth.seller_profiles(user_id,company_name,inn) VALUES (?,?,?)", id, "Company $i", "770123456$i")
        }
        jdbc.update("INSERT INTO auth.users(email,password_hash,role) VALUES ('buyer@example.org','unused','BUYER')")
    }

    @Test fun requiresAdminAndBoundsParameters() {
        assertEquals(401, call("").statusCode())
        assertEquals(403, call("", "ROLE_SELLER").statusCode())
        val forbidden = call("", "ROLE_BUYER")
        assertEquals(403, forbidden.statusCode())
        assertTrue(forbidden.headers().firstValue("Content-Type").get().startsWith("application/problem+json"))
        val problem = json.readTree(forbidden.body())
        assertEquals("about:blank", problem["type"].asText())
        assertEquals(403, problem["status"].asInt())
        assertEquals("Доступ запрещён", problem["title"].asText())
        assertEquals("Недостаточно прав для выполнения операции", problem["detail"].asText())
        for (query in listOf("size=101", "page=-1", "size=x", "q=a&q=b", "unknown=1")) {
            val response = call(query, "ROLE_ADMIN")
            assertEquals(400, response.statusCode(), response.body())
            assertTrue(response.headers().firstValue("Content-Type").get().startsWith("application/problem+json"))
        }
    }

    @Test fun filtersCompanyAndEmailWithStablePagination() {
        val all = call("size=1&page=1", "ROLE_ADMIN")
        assertEquals(200, all.statusCode(), all.body())
        val data = json.readTree(all.body())
        assertEquals(2, data["total"].asInt())
        assertEquals("Company 2", data["items"][0]["companyName"].asText())
        assertEquals("seller2@example.org", data["items"][0]["email"].asText())
        for (query in listOf("q=COMPANY%202", "q=seller2%40example.org"))
            assertEquals(1, json.readTree(call(query, "ROLE_ADMIN").body())["total"].asInt())
        assertEquals(0, json.readTree(call("q=%25", "ROLE_ADMIN").body())["total"].asInt())

        val publicResponse = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/sellers?q=Company%202")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, publicResponse.statusCode(), publicResponse.body())
        val publicJson = json.readTree(publicResponse.body())
        assertEquals(1, publicJson["total"].asInt())
        assertEquals("Company 2", publicJson["items"][0]["companyName"].asText())
        assertFalse(publicJson["items"][0].has("email"))
        val byEmail = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/sellers?q=seller2%40example.org")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(0, json.readTree(byEmail.body())["total"].asInt())
    }

    private fun call(query: String, role: String? = null): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/admin/sellers?$query"))
        if (role != null) {
            val token = Jwts.builder().issuer("marketplace_auth").subject(UUID.randomUUID().toString())
                .claim("email", "admin@example.org").claim("role", role).claim("token_use", "ACCESS").expiration(Date.from(Instant.now().plusSeconds(120)))
                .signWith(Keys.hmacShaKeyFor("marketplace-auth-default-secret-key-for-development-32bytes!".toByteArray())).compact()
            builder.header("Authorization", "Bearer $token")
        }
        return http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString())
    }

    companion object {
        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine").apply { start() }
        @JvmStatic @DynamicPropertySource fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
}
