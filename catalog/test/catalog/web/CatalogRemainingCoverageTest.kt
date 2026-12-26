package catalog.web

import catalog.DAO.repositoryImpl.OrderHistoryLookupImpl
import catalog.DAO.repositoryImpl.SellerShopLookupImpl
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.SellerProductQuery
import catalog.exception.CatalogDependencyException
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.SellerShopUnavailableException
import catalog.web.controller.AdminSellerController
import catalog.web.controller.ReviewsController
import catalog.web.controller.parseSellerDirectoryParams
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.UUID

class CatalogRemainingCoverageTest {
    @Test
    @DisplayName("Разбор seller query, фильтр categoryId и пустые ответы зависимостей")
    fun coversRemainingCatalogEdges() {
        val params = LinkedMultiValueMap<String, String>()
        params.add("q", " shop ")
        params.add("page", "1")
        params.add("size", "5")
        val parsed = parseSellerDirectoryParams(params)
        assertEquals("shop", parsed.query)
        assertEquals(1, parsed.page)
        assertEquals(5, parsed.size)
        assertThrows(InvalidCatalogQueryException::class.java) {
            parseSellerDirectoryParams(LinkedMultiValueMap<String, String>().apply { add("unknown", "1") })
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            parseSellerDirectoryParams(LinkedMultiValueMap<String, String>().apply { add("page", "x") })
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            parseSellerDirectoryParams(LinkedMultiValueMap<String, String>().apply { add("page", "-1") })
        }

        val categoryId = UUID.fromString("00000000-0000-0000-0000-000000000051")
        assertEquals(setOf(categoryId), SellerProductQuery.parse(listOf(ProductFilterClause("categoryId", categoryId.toString(), false))).categoryIds)
        assertEquals(setOf(categoryId), AdminProductQuery.parse(listOf(ProductFilterClause("categoryId", categoryId.toString(), false))).categoryIds)

        val review = ReviewsController.ReviewMediaRef(categoryId, 0)
        assertEquals(0, review.sortOrder)
        assertEquals(review, review.copy())

        body = ""
        status = 200
        val history = OrderHistoryLookupImpl(RestClient.builder().baseUrl(baseUrl).build(), "token")
        assertThrows(CatalogDependencyException::class.java) { history.hasOrders(categoryId) }
        assertThrows(CatalogDependencyException::class.java) {
            OrderHistoryLookupImpl(RestClient.builder().baseUrl(baseUrl).build(), " ").hasOrders(categoryId)
        }
        body = """{"hasOrders":true}"""
        assertEquals(true, history.hasOrders(categoryId))

        val emptyAuth = AdminSellerController(RestClient.builder().baseUrl(baseUrl).build())
        body = ""
        assertThrows(CatalogDependencyException::class.java) {
            emptyAuth.search(LinkedMultiValueMap(), "Bearer token")
        }

        val broken = RestClient.builder()
            .baseUrl(baseUrl)
            .requestInterceptor { _, _, _ -> throw IllegalArgumentException("bad uri") }
            .build()
        val shops = SellerShopLookupImpl(broken)
        assertThrows(SellerShopUnavailableException::class.java) { shops.findBySellerId(categoryId) }
        assertThrows(SellerShopUnavailableException::class.java) { shops.searchPublic("shop", 0, 10) }
    }

    companion object {
        @Volatile private var status = 200
        @Volatile private var body = ""
        private lateinit var server: HttpServer
        private lateinit var baseUrl: String

        @JvmStatic
        @BeforeAll
        fun start() {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/") { exchange ->
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                if (bytes.isEmpty()) {
                    exchange.sendResponseHeaders(status, -1)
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
        fun stop() { server.stop(0) }
    }
}
