package catalog.infrastructure.auth

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Instant
import java.util.UUID

class AuthRestrictionsClientTest {
    private val userId = UUID.fromString("00000000-0000-0000-0000-000000000021")

    @Test
    @DisplayName("Без токена ограничение отзывов не запрашивается")
    fun blankTokenSkipsAuth() {
        val client = AuthRestrictionsClient(RestClient.builder().baseUrl(baseUrl).build(), "")
        assertNull(client.getActiveReviewRestriction(userId))
    }

    @Test
    @DisplayName("Читает REVIEWS, игнорирует сбой Auth и отправляет бан")
    fun readsReviewsRestrictionAndAppliesBan() {
        restrictionStatus = 200
        restrictionBody = """{"userId":"$userId","status":"ACTIVE","restrictions":[{"id":"$restrictionId","type":"LOGIN","reason":"ban","expiresAt":null},{"id":"$restrictionId","type":"REVIEWS","reason":"spam","expiresAt":"2026-12-31T00:00:00Z"}]}"""
        val client = AuthRestrictionsClient(RestClient.builder().baseUrl(baseUrl).build(), "token")
        val restriction = client.getActiveReviewRestriction(userId)!!
        assertEquals("spam", restriction.reason)
        assertEquals(Instant.parse("2026-12-31T00:00:00Z"), restriction.expiresAt)

        restrictionBody = """{"userId":"$userId","status":"ACTIVE","restrictions":[{"id":"$restrictionId","type":"LOGIN","reason":"ban","expiresAt":null}]}"""
        assertNull(client.getActiveReviewRestriction(userId))

        restrictionStatus = 500
        assertNull(client.getActiveReviewRestriction(userId))

        applyStatus = 200
        client.applyRestriction(userId, "LOGIN", "spam", Instant.parse("2026-12-31T00:00:00Z"), "Bearer admin")
        assertEquals("Bearer admin", lastAuthorization)
    }

    companion object {
        private val restrictionId = UUID.fromString("00000000-0000-0000-0000-000000000081")
        @Volatile private var restrictionStatus = 200
        @Volatile private var restrictionBody = """{"restrictions":[]}"""
        @Volatile private var applyStatus = 200
        @Volatile private var lastAuthorization = ""
        private lateinit var server: HttpServer
        private lateinit var baseUrl: String

        @JvmStatic
        @BeforeAll
        fun start() {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/internal/users/") { exchange ->
                val bytes = restrictionBody.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(restrictionStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.createContext("/api/v1/admin/users/") { exchange ->
                lastAuthorization = exchange.requestHeaders.getFirst("Authorization") ?: ""
                exchange.requestBody.readAllBytes()
                exchange.sendResponseHeaders(applyStatus, -1)
                exchange.responseBody.close()
            }
            server.start()
            baseUrl = "http://127.0.0.1:${server.address.port}"
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            server.stop(0)
        }
    }
}
