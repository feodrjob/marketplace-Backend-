package commerce.DAO.repositoryImpl

import commerce.domain.model.StockChangeItem
import commerce.exception.CommerceDependencyException
import commerce.infrastructure.catalog.CatalogInternalClient
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.UUID

class CatalogProductLookupImplTest {
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000101")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")

    @Test
    @DisplayName("Снимок Catalog проверяет статус, цену и остаток")
    fun mapsSnapshotAndRejectsInvalidCatalogPayload() {
        val lookup = CatalogProductLookupImpl(CatalogInternalClient(RestClient.builder().baseUrl(baseUrl).build(), "token"))
        body = item("ACTIVE", 10, 2)
        assertEquals(productId, lookup.validateBatch(listOf(productId)).keys.single())
        body = item("NOPE", 10, 2)
        assertThrows(CommerceDependencyException::class.java) { lookup.validateBatch(listOf(productId)) }
        body = item("ACTIVE", 0, 2)
        assertThrows(CommerceDependencyException::class.java) { lookup.validateBatch(listOf(productId)) }
        body = item("ACTIVE", 10, -1)
        assertThrows(CommerceDependencyException::class.java) { lookup.validateBatch(listOf(productId)) }
        lookup.reserveStock(listOf(StockChangeItem(productId, 1)))
        lookup.releaseStock(listOf(StockChangeItem(productId, 1)))
    }

    private fun item(status: String, price: Long, stock: Int) =
        """{"items":[{"productId":"$productId","sellerId":"$sellerId","companyName":"Shop","title":"Item","price":$price,"stock":$stock,"status":"$status","available":true,"imageMediaId":null}]}"""

    companion object {
        @Volatile private var body = """{"items":[]}"""
        private lateinit var server: HttpServer
        private lateinit var baseUrl: String

        @JvmStatic
        @BeforeAll
        fun start() {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/internal/products/") { exchange ->
                exchange.requestBody.readAllBytes()
                if (exchange.requestURI.path.endsWith("release-stock") || exchange.requestURI.path.endsWith("reserve-stock")) {
                    exchange.sendResponseHeaders(204, -1)
                    exchange.close()
                } else {
                    val bytes = body.toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
            }
            server.start()
            baseUrl = "http://127.0.0.1:${server.address.port}"
        }

        @JvmStatic
        @AfterAll
        fun stop() { server.stop(0) }
    }
}
