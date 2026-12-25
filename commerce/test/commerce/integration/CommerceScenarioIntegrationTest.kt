package commerce.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID

/**
 * Интеграционные сценарии Commerce через HTTP и PostgreSQL.
 *
 * Catalog заменён локальной заглушкой. Проверяются отказы корзины и чекаута,
 * повтор запросов с тем же Idempotency-Key и изоляция заказов.
 */
class CommerceScenarioIntegrationTest : CommerceHttpIntegrationSupport() {

    @Test
    @DisplayName("US-4.1: повторное добавление увеличивает количество, ноль удаляет позицию, скрытый товар не входит в сумму")
    fun cartIncrementZeroAndHiddenItem() {
        val buyerJwt = token(buyer)
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        val incremented = call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":2}""", buyerJwt)
        assertEquals(201, incremented.statusCode(), incremented.body())
        val incrementedJson = json.readTree(incremented.body())
        assertEquals(1, incrementedJson["items"].size())
        assertEquals(3, incrementedJson["items"][0]["quantity"].asInt())
        assertEquals(1500L, incrementedJson["totalAmount"].asLong())

        catalogItems = catalogJson(
            product(productA, sellerA, "Shop A", "Item A", 500, 10, "HIDDEN", false, mediaA),
            product(productB, sellerB, "Shop B", "Item B", 200, 10, "ACTIVE", true, null),
        )
        val hiddenCart = json.readTree(call("GET", "/api/v1/cart", jwt = buyerJwt).body())
        assertEquals(0L, hiddenCart["totalAmount"].asLong())
        assertTrue(hiddenCart["hasUnavailableItems"].asBoolean())
        assertFalse(hiddenCart["items"][0]["available"].asBoolean())

        catalogItems = defaultCatalogItems()
        val removed = call("PATCH", "/api/v1/cart/items/$productA", """{"quantity":0}""", buyerJwt)
        assertEquals(200, removed.statusCode(), removed.body())
        assertEquals(0, json.readTree(removed.body())["items"].size())
    }

    @Test
    @DisplayName("US-4.1: количество больше остатка отклоняется, корзина не меняется")
    fun cartRejectsQuantityAboveStock() {
        val buyerJwt = token(buyer)
        catalogItems = catalogJson(product(productA, sellerA, "Shop A", "Item A", 500, 2, "ACTIVE", true, mediaA))
        val rejected = call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":3}""", buyerJwt)
        assertEquals(422, rejected.statusCode(), rejected.body())
        assertEquals(0, json.readTree(call("GET", "/api/v1/cart", jwt = buyerJwt).body())["items"].size())
    }

    @Test
    @DisplayName("US-5.3: пустая корзина и нехватка бонусов дают 422, корзина и баланс не меняются")
    fun checkoutRejectsEmptyCartAndInsufficientBalance() {
        val buyerJwt = token(buyer)
        val empty = call(
            "POST",
            "/api/v1/orders/checkout",
            body = "{}",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(422, empty.statusCode(), empty.body())

        topUp(buyerJwt, 100)
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        val poor = call(
            "POST",
            "/api/v1/orders/checkout",
            body = "{}",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(422, poor.statusCode(), poor.body())
        assertEquals(1, json.readTree(call("GET", "/api/v1/cart", jwt = buyerJwt).body())["items"].size())
        assertEquals(100L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM commerce.orders", Long::class.java))
    }

    @Test
    @DisplayName("US-5.3: если expectedTotalAmount не совпал с каталогом, чекаут отвечает 409 и ничего не списывает")
    fun checkoutRejectsChangedTotal() {
        val buyerJwt = token(buyer)
        topUp(buyerJwt, 1000)
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        catalogItems = catalogJson(product(productA, sellerA, "Shop A", "Item A", 700, 10, "ACTIVE", true, mediaA))

        val conflict = call(
            "POST",
            "/api/v1/orders/checkout",
            body = """{"expectedTotalAmount":500}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(409, conflict.statusCode(), conflict.body())
        assertEquals(1000L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())
        assertEquals(1, json.readTree(call("GET", "/api/v1/cart", jwt = buyerJwt).body())["items"].size())
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM commerce.orders", Long::class.java))
    }

    @Test
    @DisplayName("US-5.3: скрытый товар нельзя оплатить, повтор с тем же ключом не создаёт второй заказ")
    fun checkoutRejectsHiddenProductAndReplaysIdempotentKey() {
        val buyerJwt = token(buyer)
        topUp(buyerJwt, 1000)
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())

        catalogItems = catalogJson(product(productA, sellerA, "Shop A", "Item A", 500, 10, "HIDDEN", false, mediaA))
        val hidden = call(
            "POST",
            "/api/v1/orders/checkout",
            body = "{}",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(409, hidden.statusCode(), hidden.body())

        catalogItems = defaultCatalogItems()
        val key = UUID.randomUUID().toString()
        val first = call(
            "POST",
            "/api/v1/orders/checkout",
            body = """{"expectedTotalAmount":500}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to key),
        )
        assertEquals(201, first.statusCode(), first.body())
        val orderId = json.readTree(first.body())["orders"][0]["id"].stringValue()

        val replay = call(
            "POST",
            "/api/v1/orders/checkout",
            body = """{"expectedTotalAmount":500}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to key),
        )
        assertEquals(201, replay.statusCode(), replay.body())
        assertEquals(orderId, json.readTree(replay.body())["orders"][0]["id"].stringValue())
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM commerce.orders", Long::class.java))
        assertEquals(500L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())

        val reused = call(
            "POST",
            "/api/v1/orders/checkout",
            body = """{"expectedTotalAmount":700}""",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to key),
        )
        assertEquals(409, reused.statusCode(), reused.body())
    }

    @Test
    @DisplayName("US-5.3: чекаут без Idempotency-Key отвечает 400")
    fun checkoutRequiresIdempotencyKey() {
        val buyerJwt = token(buyer)
        val response = call("POST", "/api/v1/orders/checkout", body = "{}", jwt = buyerJwt)
        assertEquals(400, response.statusCode(), response.body())
    }

    @Test
    @DisplayName("US-5.1: админ не начисляет бонусы себе, повтор с тем же ключом не удваивает баланс")
    fun adminTopUpRejectsSelfAndReplaysKey() {
        val adminJwt = token(admin, role = "ROLE_ADMIN")
        val self = call(
            "POST",
            "/api/v1/admin/wallets/$admin/top-up",
            body = """{"amount":100,"reason":"Self"}""",
            jwt = adminJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(403, self.statusCode(), self.body())

        val blankReason = call(
            "POST",
            "/api/v1/admin/wallets/$buyer/top-up",
            body = """{"amount":100,"reason":"   "}""",
            jwt = adminJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(422, blankReason.statusCode(), blankReason.body())

        val key = UUID.randomUUID().toString()
        val first = call(
            "POST",
            "/api/v1/admin/wallets/$buyer/top-up",
            body = """{"amount":250,"reason":"Bonus"}""",
            jwt = adminJwt,
            headers = mapOf("Idempotency-Key" to key),
        )
        assertEquals(200, first.statusCode(), first.body())
        val replay = call(
            "POST",
            "/api/v1/admin/wallets/$buyer/top-up",
            body = """{"amount":250,"reason":"Bonus"}""",
            jwt = adminJwt,
            headers = mapOf("Idempotency-Key" to key),
        )
        assertEquals(200, replay.statusCode(), replay.body())
        assertEquals(
            json.readTree(first.body())["transaction"]["id"].stringValue(),
            json.readTree(replay.body())["transaction"]["id"].stringValue(),
        )
        assertEquals(250L, json.readTree(call("GET", "/api/v1/wallet", jwt = token(buyer)).body())["balance"].asLong())
    }

    @Test
    @DisplayName("US-6.1 и US-6.2: чужой заказ закрыт, повторная отмена не возвращает бонусы второй раз")
    fun foreignOrderIsForbiddenAndSecondCancelDoesNotRefundAgain() {
        val buyerJwt = token(buyer)
        val otherJwt = token(otherBuyer)
        topUp(buyerJwt, 500)
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        val checkout = call(
            "POST",
            "/api/v1/orders/checkout",
            body = "{}",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(201, checkout.statusCode(), checkout.body())
        val orderId = json.readTree(checkout.body())["orders"][0]["id"].stringValue()

        assertEquals(403, call("GET", "/api/v1/orders/$orderId", jwt = otherJwt).statusCode())
        assertEquals(404, call("GET", "/api/v1/orders/${UUID.randomUUID()}", jwt = buyerJwt).statusCode())

        val cancelled = call("POST", "/api/v1/orders/$orderId/cancel", jwt = buyerJwt)
        assertEquals(200, cancelled.statusCode(), cancelled.body())
        assertEquals(500L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())

        val again = call("POST", "/api/v1/orders/$orderId/cancel", jwt = buyerJwt)
        assertEquals(409, again.statusCode(), again.body())
        assertEquals(500L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())
        assertEquals(
            1L,
            jdbc.queryForObject(
                "SELECT count(*) FROM commerce.bonus_transactions WHERE order_id = ? AND operation_type = 'ORDER_REFUND'",
                Long::class.java,
                UUID.fromString(orderId),
            ),
        )

        val missing = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/orders/has-product/$productB"))
                .header("X-Internal-Token", "test-internal-token")
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, missing.statusCode())
        assertFalse(json.readTree(missing.body())["hasOrders"].asBoolean())
    }

    @Test
    @DisplayName("US-5.3: отказ Catalog при резерве остатка отвечает 409 и не создаёт заказ")
    fun checkoutRollsBackWhenStockReserveConflicts() {
        val buyerJwt = token(buyer)
        topUp(buyerJwt, 500)
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        reserveConflict = true

        val conflict = call(
            "POST",
            "/api/v1/orders/checkout",
            body = "{}",
            jwt = buyerJwt,
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(409, conflict.statusCode(), conflict.body())
        assertEquals(500L, json.readTree(call("GET", "/api/v1/wallet", jwt = buyerJwt).body())["balance"].asLong())
        assertEquals(1, json.readTree(call("GET", "/api/v1/cart", jwt = buyerJwt).body())["items"].size())
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM commerce.orders", Long::class.java))
    }
}
