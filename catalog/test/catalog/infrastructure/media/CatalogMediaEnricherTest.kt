package catalog.infrastructure.media

import catalog.web.dto.MediaVariantsResponse
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.UUID

class CatalogMediaEnricherTest {
    private val mediaId = UUID.fromString("00000000-0000-0000-0000-000000000071")

    @Test
    @DisplayName("Пустой список и пустой токен не ходят в Media")
    fun skipsLookupWithoutIdsOrToken() {
        val enricher = CatalogMediaEnricher(RestClient.builder().baseUrl(baseUrl).build(), "")
        assertTrue(enricher.lookup(listOf(mediaId)).isEmpty())
        val withToken = CatalogMediaEnricher(RestClient.builder().baseUrl(baseUrl).build(), "token")
        assertTrue(withToken.lookup(emptyList()).isEmpty())
    }

    @Test
    @DisplayName("Lookup, варианты, постер видео и запасные thumbnail URL")
    fun mapsLookupVariantsAndThumbnails() {
        lookupStatus = 200
        lookupBody = """
            {"items":[
              {"id":"$mediaId","status":"CONFIRMED","contentType":"image/png","publicUrl":"http://cdn/p.png","kind":"IMAGE",
               "variants":{"thumb":"t","card":"c","full":"f","poster":null,"original":"o"}},
              {"id":"$videoId","status":"CONFIRMED","contentType":"video/mp4","publicUrl":"http://cdn/v.mp4","kind":null,"posterUrl":"http://cdn/p.jpg"}
            ]}
        """.trimIndent()
        val enricher = CatalogMediaEnricher(RestClient.builder().baseUrl(baseUrl).build(), "token")
        val found = enricher.lookup(listOf(mediaId, videoId, mediaId))
        assertEquals("t", found[mediaId]!!.variants!!.thumb)
        val image = enricher.toMediaItem(mediaId, 0, found[mediaId])
        assertEquals("IMAGE", image.kind)
        assertEquals("t", image.variants!!.thumb)

        val videoInfo = found[videoId]!!
        val video = enricher.toMediaItem(videoId, 1, videoInfo)
        assertEquals("VIDEO", video.kind)
        assertEquals("http://cdn/p.jpg", video.variants!!.thumb)
        assertEquals("http://cdn/p.jpg", enricher.thumbnailUrl(videoInfo))

        val noPoster = videoInfo.copy(posterUrl = null, variants = MediaVariantsResponse(poster = "poster-only"))
        assertEquals("poster-only", enricher.thumbnailUrl(noPoster))
        val imageNoVariants = CatalogMediaEnricher.MediaFileInfo(mediaId, "CONFIRMED", "image/png", "http://cdn/p.png")
        assertEquals("http://cdn/p.png", enricher.toMediaItem(mediaId, 0, imageNoVariants).variants!!.full)
        assertEquals("card", enricher.thumbnailUrl(imageNoVariants.copy(variants = MediaVariantsResponse(card = "card"))))
        assertEquals("http://cdn/p.png", enricher.thumbnailUrl(imageNoVariants))
        assertEquals("thumb", enricher.thumbnailUrl(imageNoVariants.copy(variants = MediaVariantsResponse(thumb = "thumb", card = "card"))))
        assertNull(enricher.thumbnailUrl(null))
        assertEquals(mediaId, enricher.toMediaItem(mediaId, 2, null).mediaId)

        lookupStatus = 500
        assertTrue(enricher.lookup(listOf(mediaId)).isEmpty())
    }

    companion object {
        private val videoId = UUID.fromString("00000000-0000-0000-0000-000000000072")
        @Volatile private var lookupStatus = 200
        @Volatile private var lookupBody = """{"items":[]}"""
        private lateinit var server: HttpServer
        private lateinit var baseUrl: String

        @JvmStatic
        @BeforeAll
        fun start() {
            server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/internal/media/lookup") { exchange ->
                exchange.requestBody.readAllBytes()
                val bytes = lookupBody.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(lookupStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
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
