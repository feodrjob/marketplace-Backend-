package catalog.infrastructure.auth

import catalog.exception.SellerShopUnavailableException
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.UUID

class SellerShopLookupImplTest {
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")

    @Test
    @DisplayName("Auth shop: 404, чужой id, пустой ответ и список продавцов")
    fun mapsShopLookupOutcomes() {
        val lookup = catalog.DAO.repositoryImpl.SellerShopLookupImpl(RestClient.builder().baseUrl(baseUrl).build())
        status = 200
        body = """{"sellerId":"$sellerId","companyName":"Shop","description":"d"}"""
        assertEquals("Shop", lookup.findBySellerId(sellerId)!!.companyName)
        status = 404
        body = ""
        assertNull(lookup.findBySellerId(sellerId))
        status = 200
        body = """{"sellerId":"${UUID.randomUUID()}","companyName":"Other","description":null}"""
        assertThrows(SellerShopUnavailableException::class.java) { lookup.findBySellerId(sellerId) }
        status = 200
        body = ""
        assertThrows(SellerShopUnavailableException::class.java) { lookup.findBySellerId(sellerId) }
        status = 500
        body = "nope"
        assertThrows(SellerShopUnavailableException::class.java) { lookup.findBySellerId(sellerId) }

        status = 200
        body = """{"items":[{"sellerId":"$sellerId","companyName":"Shop","description":null}],"page":0,"size":10,"total":1}"""
        assertEquals(1, lookup.searchPublic("Shop", 0, 10).total)
        status = 200
        body = ""
        assertThrows(SellerShopUnavailableException::class.java) { lookup.searchPublic("Shop", 0, 10) }
        status = 500
        assertThrows(SellerShopUnavailableException::class.java) { lookup.searchPublic("Shop", 0, 10) }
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
            server.createContext("/api/v1/sellers") { exchange ->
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
