package commerce.infrastructure.analytics

import com.sun.net.httpserver.HttpServer
import commerce.common.enums.OrderStatus
import commerce.domain.model.OrderItemModel
import commerce.domain.model.OrderModel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class PostHogOrderAnalyticsTest {

    private var server: HttpServer? = null

    @AfterEach
    fun tearDown() {
        server?.stop(0)
        server = null
    }

    private fun sampleOrder(status: OrderStatus = OrderStatus.PAID): OrderModel {
        val now = Instant.parse("2026-12-30T12:00:00Z")
        return OrderModel(
            id = UUID.fromString("11111111-1111-4111-8111-111111111111"),
            orderNumber = "ORD-2026-0001",
            buyerId = UUID.fromString("22222222-2222-4222-8222-222222222222"),
            sellerId = UUID.fromString("33333333-3333-4333-8333-333333333333"),
            sellerNameSnapshot = "Test Shop",
            totalAmount = 4500L,
            status = status,
            items = listOf(
                OrderItemModel(UUID.randomUUID(), UUID.randomUUID(), "Item A", 1000L, null, 2, 2000L),
                OrderItemModel(UUID.randomUUID(), UUID.randomUUID(), "Item B", 2500L, null, 1, 2500L),
            ),
            createdAt = now,
            updatedAt = now,
        )
    }

    @Test
    fun `sends order_created and order_status_changed payloads to ingestion endpoint`() {
        val captured = CopyOnWriteArrayList<Pair<String, String>>()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { ex ->
            val body = ex.requestBody.readAllBytes().toString(StandardCharsets.UTF_8)
            captured.add(ex.requestURI.path to body)
            val ok = "{\"status\":\"Ok\"}".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, ok.size.toLong())
            ex.responseBody.use { it.write(ok) }
        }
        http.start()
        server = http

        val analytics = PostHogOrderAnalytics(
            projectKey = "phc_test_key",
            host = "http://127.0.0.1:${http.address.port}",
            async = false,
        )

        val order = sampleOrder(OrderStatus.PAID)
        analytics.trackOrderCreated(order)
        analytics.trackOrderStatusChanged(order.copy(status = OrderStatus.CANCELLED), OrderStatus.PAID)

        assertEquals(2, captured.size)
        assertEquals("/i/v0/e/", captured[0].first)
        assertTrue(captured[0].second.contains("\"event\":\"order_created\""))
        assertTrue(captured[0].second.contains("\"total_amount\":4500"))
        assertTrue(captured[0].second.contains("\"items_count\":3"))
        assertTrue(captured[0].second.contains("\"seller_id\":\"33333333-3333-4333-8333-333333333333\""))
        assertTrue(captured[0].second.contains("\"\$insert_id\":\"order_created:11111111-1111-4111-8111-111111111111\""))

        assertEquals("/i/v0/e/", captured[1].first)
        assertTrue(captured[1].second.contains("\"event\":\"order_status_changed\""))
        assertTrue(captured[1].second.contains("\"status\":\"CANCELLED\""))
        assertTrue(captured[1].second.contains("\"previous_status\":\"PAID\""))
        assertTrue(captured[1].second.contains("\"\$insert_id\":\"order_status_changed:11111111-1111-4111-8111-111111111111:CANCELLED\""))
    }

    @Test
    fun `does not send anything when project key is blank`() {
        val captured = CopyOnWriteArrayList<String>()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { ex ->
            captured.add(ex.requestURI.path)
            ex.sendResponseHeaders(200, -1)
        }
        http.start()
        server = http

        val analytics = PostHogOrderAnalytics(
            projectKey = "   ",
            host = "http://127.0.0.1:${http.address.port}",
            async = false,
        )
        analytics.trackOrderCreated(sampleOrder())
        assertTrue(captured.isEmpty())
    }

    @Test
    fun `swallows HTTP errors without throwing`() {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { ex ->
            ex.sendResponseHeaders(500, -1)
        }
        http.start()
        server = http

        val analytics = PostHogOrderAnalytics(
            projectKey = "phc_test_key",
            host = "http://127.0.0.1:${http.address.port}",
            async = false,
        )
        assertDoesNotThrow {
            analytics.trackOrderCreated(sampleOrder())
        }
    }
}
