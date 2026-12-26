package catalog.DAO.repositoryImpl

import catalog.exception.CatalogDependencyException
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

class MediaFileLookupImplTest {
    private val id = UUID.fromString("00000000-0000-0000-0000-000000000201")
    private val owner = UUID.fromString("00000000-0000-0000-0000-000000000010")

    @Test
    @DisplayName("Media lookup: пустой пакет, пустой ответ и чужой файл")
    fun coversEmptyInvalidAndBlankToken() {
        val blank = MediaFileLookupImpl(RestClient.builder().baseUrl(baseUrl).build(), " ")
        assertTrue(blank.findByIds(emptyList()).isEmpty())
        assertThrows(CatalogDependencyException::class.java) { blank.findByIds(listOf(id)) }

        val lookup = MediaFileLookupImpl(RestClient.builder().baseUrl(baseUrl).build(), "token")
        body = ""
        assertThrows(CatalogDependencyException::class.java) { lookup.findByIds(listOf(id)) }
        body = """{"items":[{"id":"${UUID.randomUUID()}","ownerId":"$owner","status":"CONFIRMED"}]}"""
        assertThrows(CatalogDependencyException::class.java) { lookup.findByIds(listOf(id)) }
        body = """{"items":[{"id":"$id","ownerId":"$owner","status":"CONFIRMED"},{"id":"$id","ownerId":"$owner","status":"PENDING"}]}"""
        assertThrows(CatalogDependencyException::class.java) { lookup.findByIds(listOf(id)) }
        body = """{"items":[{"id":"$id","ownerId":"$owner","status":"CONFIRMED"}]}"""
        assertEquals(true, lookup.findByIds(listOf(id)).single().confirmed)
    }

    companion object {
        @Volatile private var body = ""
        private lateinit var server: HttpServer
        private lateinit var baseUrl: String

        @JvmStatic
        @BeforeAll
        fun start() {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/internal/media/lookup") { exchange ->
                exchange.requestBody.readAllBytes()
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                if (bytes.isEmpty()) {
                    exchange.sendResponseHeaders(200, -1)
                } else {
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
