package gateway

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutingIntegrationTest {

    @LocalServerPort
    private var port: Int = 0

    private val client: HttpClient = HttpClient.newHttpClient()

    private fun get(path: String, headers: Map<String, String> = emptyMap()): HttpResponse<String> {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("http://127.0.0.1:$port$path"))
            .GET()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun `routes auth, catalog, media, and commerce prefixes to expected upstreams`() {
        val authRes = get("/api/v1/auth/me", mapOf("Authorization" to "Bearer test-token", "X-Request-Id" to "req-123"))
        assertEquals(200, authRes.statusCode())
        assertTrue(authRes.body().contains("upstream=auth"))
        assertTrue(authRes.body().contains("path=/api/v1/auth/me"))
        assertTrue(authRes.body().contains("auth=Bearer test-token"))
        assertTrue(authRes.body().contains("reqId=req-123"))
        assertEquals("req-123", authRes.headers().firstValue("X-Request-Id").orElse(null))

        val adminSellersRes = get("/api/v1/admin/sellers")
        assertEquals(200, adminSellersRes.statusCode())
        assertTrue(adminSellersRes.body().contains("upstream=auth"))

        val catalogRes = get("/api/v1/favorites")
        assertEquals(200, catalogRes.statusCode())
        assertTrue(catalogRes.body().contains("upstream=catalog"))

        val mediaRes = get("/api/v1/media/42")
        assertEquals(200, mediaRes.statusCode())
        assertTrue(mediaRes.body().contains("upstream=media"))

        val commerceRes = get("/api/v1/cart")
        assertEquals(200, commerceRes.statusCode())
        assertTrue(commerceRes.body().contains("upstream=commerce"))
    }

    @Test
    fun `generates request id when missing`() {
        val res = get("/api/v1/catalog/products")
        assertEquals(200, res.statusCode())
        val reqId = res.headers().firstValue("X-Request-Id").orElse(null)
        assertNotNull(reqId)
        assertFalse(reqId.isNullOrBlank())
    }

    @Test
    fun `returns 404 problem json for unknown and internal paths`() {
        val unknownRes = get("/api/v1/unknown/endpoint")
        assertEquals(404, unknownRes.statusCode())
        assertTrue(unknownRes.headers().firstValue("Content-Type").orElse("").contains("application/problem+json"))
        assertTrue(unknownRes.body().contains("\"status\":404"))

        val internalRes = get("/internal/wallets/123")
        assertEquals(404, internalRes.statusCode())
        assertTrue(internalRes.headers().firstValue("Content-Type").orElse("").contains("application/problem+json"))
    }

    @Test
    fun `adds cors headers for allowed origin on preflight`() {
        val req = HttpRequest.newBuilder()
            .uri(URI.create("http://127.0.0.1:$port/api/v1/cart"))
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .header("Origin", "http://localhost:5173")
            .header("Access-Control-Request-Method", "GET")
            .build()
        val res = client.send(req, HttpResponse.BodyHandlers.ofString())
        assertEquals(200, res.statusCode())
        assertEquals("http://localhost:5173", res.headers().firstValue("Access-Control-Allow-Origin").orElse(null))
        assertEquals("true", res.headers().firstValue("Access-Control-Allow-Credentials").orElse(null))
    }

    @Test
    fun `strips origin header before forwarding to downstream while returning cors header`() {
        val res = get("/api/v1/favorites", mapOf("Origin" to "http://localhost:5173"))
        assertEquals(200, res.statusCode())
        assertEquals("http://localhost:5173", res.headers().firstValue("Access-Control-Allow-Origin").orElse(null))
        assertTrue(res.body().endsWith("origin="), "Expected Origin to be stripped upstream, got: ${res.body()}")
    }

    @Test
    fun `exposes actuator health endpoint`() {
        val res = get("/actuator/health")
        assertEquals(200, res.statusCode())
        assertTrue(res.body().contains("UP"))
    }

    companion object {
        private val authServer = startStub("auth")
        private val catalogServer = startStub("catalog")
        private val mediaServer = startStub("media")
        private val commerceServer = startStub("commerce")

        private fun startStub(name: String): HttpServer {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/") { exchange ->
                val auth = exchange.requestHeaders.getFirst("Authorization") ?: ""
                val reqId = exchange.requestHeaders.getFirst("X-Request-Id") ?: ""
                val origin = exchange.requestHeaders.getFirst("Origin") ?: ""
                val payload = "upstream=$name;path=${exchange.requestURI.path};auth=$auth;reqId=$reqId;origin=$origin"
                    .toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
            server.start()
            return server
        }

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("gateway.cors.allowed-origins") { "http://localhost:5173" }
            registry.add("GATEWAY_AUTH_BASE_URL") { "http://127.0.0.1:${authServer.address.port}" }
            registry.add("GATEWAY_CATALOG_BASE_URL") { "http://127.0.0.1:${catalogServer.address.port}" }
            registry.add("GATEWAY_MEDIA_BASE_URL") { "http://127.0.0.1:${mediaServer.address.port}" }
            registry.add("GATEWAY_COMMERCE_BASE_URL") { "http://127.0.0.1:${commerceServer.address.port}" }
        }

        @JvmStatic
        @AfterAll
        fun stopServers() {
            authServer.stop(0)
            catalogServer.stop(0)
            mediaServer.stop(0)
            commerceServer.stop(0)
        }
    }
}
