package commerce.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.UUID

class CommerceCoverageHttpIntegrationTest : CommerceHttpIntegrationSupport() {
    @Test
    @DisplayName("Корзина отвергает пустые поля, чистится целиком и удаляет позицию")
    fun cartValidationClearAndRemove() {
        val jwt = token(buyer)
        assertEquals(422, call("POST", "/api/v1/cart/items", "{}", jwt).statusCode())
        assertEquals(422, call("POST", "/api/v1/cart/items", """{"productId":"$productA"}""", jwt).statusCode())
        assertEquals(422, call("PATCH", "/api/v1/cart/items/$productA", "{}", jwt).statusCode())
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", jwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/cart", jwt = jwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/cart/items/$productA", """{"quantity":2}""", jwt).statusCode())
        assertEquals(204, call("DELETE", "/api/v1/cart/items/$productA", jwt = jwt).statusCode())
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productB","quantity":1}""", jwt).statusCode())
        assertEquals(204, call("DELETE", "/api/v1/cart", jwt = jwt).statusCode())
        assertEquals(0, json.readTree(call("GET", "/api/v1/cart", jwt = jwt).body())["items"].size())
    }

    @Test
    @DisplayName("Кошелёк, история, заказы продавца и админа читаются по фильтрам")
    fun walletOrdersAndRoleQueries() {
        val buyerJwt = token(buyer)
        val sellerJwt = token(sellerA, "ROLE_SELLER")
        val adminJwt = token(admin, "ROLE_ADMIN")
        topUp(buyerJwt, 1000)
        assertEquals(200, call("GET", "/api/v1/wallet", jwt = buyerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/wallet/transactions?f%5BoperationType%5D=SELF_TOPUP&page=0&size=10", jwt = buyerJwt).statusCode())
        assertEquals(400, call("GET", "/api/v1/wallet/transactions?foo=1", jwt = buyerJwt).statusCode())

        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        val checkout = call(
            "POST",
            "/api/v1/orders/checkout",
            "{}",
            buyerJwt,
            mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        assertEquals(201, checkout.statusCode(), checkout.body())
        val orderId = json.readTree(checkout.body())["orders"][0]["id"].asText()

        assertEquals(200, call("GET", "/api/v1/orders?q=Item&f%5Bstatus%5D=PAID&sort=createdAt,asc", jwt = buyerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/orders/$orderId", jwt = buyerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/seller/orders?f%5Bstatus%5D=PAID&sort=createdAt,desc", jwt = sellerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/seller/orders/stats", jwt = sellerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/seller/orders/$orderId", jwt = sellerJwt).statusCode())
        assertEquals(400, call("PATCH", "/api/v1/seller/orders/$orderId/status", "{}", sellerJwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/seller/orders/$orderId/status", """{"status":"IN_PROGRESS"}""", sellerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/admin/orders?f%5BsellerId%5D=$sellerA&sort=totalAmount,desc", jwt = adminJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/admin/orders?f%5BbuyerId%5D=$buyer&f%5BcreatedAt%5D=2020-01-01T00:00:00Z,2099-01-01T00:00:00Z&sort=totalAmount,asc", jwt = adminJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/admin/orders?f%5BbuyerId%5D=${UUID.randomUUID()}&page=0&size=10", jwt = adminJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/admin/orders?page=9&size=10", jwt = adminJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/orders?q=%25_%5C", jwt = buyerJwt).statusCode())
        assertEquals(200, call("GET", "/api/v1/admin/orders/$orderId", jwt = adminJwt).statusCode())
        assertEquals(400, call("PATCH", "/api/v1/admin/orders/$orderId/status", "{}", adminJwt).statusCode())
        assertEquals(200, call("POST", "/api/v1/orders/$orderId/cancel", jwt = buyerJwt).statusCode())
        assertEquals(201, call("POST", "/api/v1/cart/items", """{"productId":"$productA","quantity":1}""", buyerJwt).statusCode())
        val second = call(
            "POST",
            "/api/v1/orders/checkout",
            "{}",
            buyerJwt,
            mapOf("Idempotency-Key" to UUID.randomUUID().toString()),
        )
        val secondId = json.readTree(second.body())["orders"][0]["id"].asText()
        assertEquals(200, call("PATCH", "/api/v1/admin/orders/$secondId/status", """{"status":"IN_PROGRESS"}""", adminJwt).statusCode())
        assertEquals(200, call("PATCH", "/api/v1/admin/orders/$secondId/status", """{"status":"COMPLETED"}""", adminJwt).statusCode())
        assertEquals(409, call("POST", "/api/v1/orders/$secondId/cancel", jwt = buyerJwt).statusCode())
    }

    @Test
    @DisplayName("Внутренние маршруты и JWT с чужой ролью или refresh отклоняются")
    fun rejectsBadJwtAndInternalToken() {
        assertEquals(401, call("GET", "/api/v1/cart").statusCode())
        assertEquals(401, call("GET", "/api/v1/cart", jwt = token(buyer, use = "REFRESH")).statusCode())
        assertEquals(403, call("GET", "/api/v1/cart", jwt = token(sellerA, "ROLE_SELLER")).statusCode())
        assertEquals(403, call("GET", "/internal/orders/has-product/$productA").statusCode())
        assertEquals(204, call("PUT", "/internal/wallets/$buyer", headers = mapOf("X-Internal-Token" to "test-internal-token")).statusCode())
        assertEquals(403, call("PUT", "/internal/wallets/$buyer").statusCode())
    }
}
