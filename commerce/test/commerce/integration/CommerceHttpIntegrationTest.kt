package commerce.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Сквозной поток покупки и гонки статусов через HTTP и PostgreSQL. */
class CommerceHttpIntegrationTest : CommerceHttpIntegrationSupport() {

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

        val buyerId = UUID.fromString("00000000-0000-0000-0000-000000000077")
        val unauthorizedWallet = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/wallets/$buyerId")).PUT(HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, unauthorizedWallet.statusCode())
        val openedWallet = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/wallets/$buyerId"))
                .header("X-Internal-Token", "test-internal-token")
                .PUT(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(204, openedWallet.statusCode())
        assertEquals(0L, jdbc.queryForObject("SELECT balance FROM commerce.wallets WHERE buyer_id = ?", Long::class.java, buyerId))
        val openedAgain = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/wallets/$buyerId"))
                .header("X-Internal-Token", "test-internal-token")
                .PUT(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(204, openedAgain.statusCode())
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM commerce.wallets WHERE buyer_id = ?", Long::class.java, buyerId))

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

        assertEquals(
            201,
            call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":2}""", buyerJwt).statusCode(),
        )
        val cartRes = call("POST", "/api/v1/cart/items", """{"productId":"$productB","quantity":1}""", buyerJwt)
        assertEquals(201, cartRes.statusCode(), cartRes.body())
        assertEquals(1200L, json.readTree(cartRes.body())["totalAmount"].asLong())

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

        val hasProduct = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/orders/has-product/$productA"))
                .header("X-Internal-Token", "test-internal-token")
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, hasProduct.statusCode())
        assertTrue(json.readTree(hasProduct.body())["hasOrders"].asBoolean())

        val cancelled = call("POST", "/api/v1/orders/$orderAId/cancel", jwt = buyerJwt)
        assertEquals(200, cancelled.statusCode(), cancelled.body())
        assertEquals("CANCELLED", json.readTree(cancelled.body())["status"].stringValue())
        assertEquals(1300L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())

        assertEquals(403, call("GET", "/api/v1/seller/orders/$orderBId", jwt = sellerAJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/seller/orders/$orderBId", jwt = sellerBJwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/seller/orders/$orderBId/status", """{"status":"IN_PROGRESS"}""", sellerBJwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/seller/orders/$orderBId/status", """{"status":"COMPLETED"}""", sellerBJwt).statusCode())

        val stats = json.readTree(call("GET", "/api/v1/seller/orders/stats", jwt = sellerBJwt).body())
        assertEquals(1L, stats["completedOrders"].asLong())
        assertEquals(200L, stats["earnedAmount"].asLong())
        assertEquals(0L, stats["activeOrders"].asLong())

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

        val walletBalance = jdbc.queryForObject("SELECT balance FROM commerce.wallets WHERE buyer_id=?", Long::class.java, buyer)
        val journalSum = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM commerce.bonus_transactions WHERE buyer_id=?", Long::class.java, buyer)
        assertEquals(walletBalance, journalSum)
    }

    @Test
    fun concurrentCheckoutsAndCancellationsRespectRowLocks() {
        val buyerJwt = token(buyer, role = "ROLE_BUYER")
        val sellerAJwt = token(sellerA, role = "ROLE_SELLER")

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
}
