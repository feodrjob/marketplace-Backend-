package media.domain.service

import media.domain.model.MediaKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class MediaVariantBuilderTest {
    @Test
    @DisplayName("Видео, картинка без imgproxy и подмена публичного endpoint")
    fun buildsVideoImageAndProxyUrls() {
        val plain = MediaVariantBuilder()
        assertNull(plain.build(MediaKind.IMAGE, null))
        val video = plain.build(MediaKind.VIDEO, "http://cdn/v.mp4", "http://cdn/p.jpg")!!
        assertEquals("http://cdn/p.jpg", video.thumb)
        assertEquals("http://cdn/v.mp4", video.original)
        val image = plain.build(MediaKind.IMAGE, "http://cdn/p.png")!!
        assertEquals("http://cdn/p.png", image.card)
        assertNull(image.poster)

        val proxy = MediaVariantBuilder("http://imgproxy/", "http://minio:9000/", "http://localhost:9000/")
        val rewritten = proxy.build(MediaKind.IMAGE, "http://localhost:9000/bucket/p.png")!!
        assertEquals("http://cdn/p.png", proxy.build(MediaKind.IMAGE, "http://cdn/p.png")!!.original)
        assertEquals(true, rewritten.thumb!!.startsWith("http://imgproxy/insecure/"))
        val untouched = MediaVariantBuilder("http://imgproxy", "", "").build(MediaKind.IMAGE, "http://cdn/p.png")!!
        assertEquals(true, untouched.full!!.contains("/insecure/rs:fit:1600:1600/"))
    }
}
