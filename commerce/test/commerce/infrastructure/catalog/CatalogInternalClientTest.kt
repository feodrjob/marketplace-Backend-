package commerce.infrastructure.catalog

import commerce.exception.BusinessConflictException
import commerce.exception.CommerceDependencyException
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.UUID

class CatalogInternalClientTest {
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000101")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")

    @Test
    @DisplayName("Пустой пакет, конфликт резерва и сбой Catalog")
    fun coversEmptyBatchReserveConflictAndFailures() {
        val blank = CatalogInternalClient(RestClient.builder().baseUrl(baseUrl).build(), " ")
        assertTrue(blank.validateBatch(emptyList()).isEmpty())
        assertThrows(CommerceDependencyException::class.java) { blank.validateBatch(listOf(productId)) }

        status = 200
        body = """{"items":[{"productId":"$productId","sellerId":"$sellerId","companyName":"Shop","title":"Item","price":10,"stock":2,"status":"ACTIVE","available":true,"imageMediaId":null}]}"""
        val client = CatalogInternalClient(RestClient.builder().baseUrl(baseUrl).build(), "token")
        assertEquals(productId, client.validateBatch(listOf(productId, productId)).single().productId)
        client.reserveStock(emptyList())
        client.releaseStock(emptyList())
        client.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        client.releaseStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))

        status = 409
        body = """{"detail":"нет остатка"}"""
        assertThrows(BusinessConflictException::class.java) {
            client.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        status = 409
        body = ""
        assertThrows(BusinessConflictException::class.java) {
            client.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        status = 500
        body = "nope"
        assertThrows(CommerceDependencyException::class.java) {
            client.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        assertThrows(CommerceDependencyException::class.java) {
            client.releaseStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        status = 200
        body = ""
        assertThrows(CommerceDependencyException::class.java) { client.validateBatch(listOf(productId)) }
        status = 409
        body = "{not-json"
        assertThrows(BusinessConflictException::class.java) {
            client.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        status = 409
        body = """{"detail":"  "}"""
        assertThrows(BusinessConflictException::class.java) {
            client.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        val down = CatalogInternalClient(RestClient.builder().baseUrl("http://127.0.0.1:1").build(), "token")
        assertThrows(CommerceDependencyException::class.java) { down.validateBatch(listOf(productId)) }
        assertThrows(CommerceDependencyException::class.java) {
            down.reserveStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        assertThrows(CommerceDependencyException::class.java) {
            down.releaseStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
        val nullToken = CatalogInternalClient(RestClient.builder().baseUrl(baseUrl).build(), "")
        assertThrows(CommerceDependencyException::class.java) {
            nullToken.releaseStock(listOf(CatalogInternalClient.StockAdjustmentEntry(productId, 1)))
        }
    }

    companion object {
        @Volatile private var status = 200
        @Volatile private var body = """{"items":[]}"""
        private lateinit var server: HttpServer
        private lateinit var baseUrl: String

        @JvmStatic
        @BeforeAll
        fun start() {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/internal/products/") { exchange ->
                exchange.requestBody.readAllBytes()
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                if (status == 204) {
                    exchange.sendResponseHeaders(204, -1)
                    exchange.close()
                } else {
                    exchange.sendResponseHeaders(status, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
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
