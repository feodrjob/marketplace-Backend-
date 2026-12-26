package media.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class MediaFileKeysTest {
    @Test
    @DisplayName("Ключи загрузки, публикации и постера зависят от типа файла")
    fun keysDependOnKind() {
        val id = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val image = MediaFile(
            MediaMetadata(id, "a.png", "image/png", 8, null, MediaStatus.PENDING),
            id,
            Instant.parse("2026-12-01T00:00:00Z"),
            Instant.parse("2026-12-01T00:15:00Z"),
        )
        assertEquals("pending/$id", image.uploadKey)
        assertEquals("images/$id", image.publicKey)
        val video = image.copy(metadata = image.metadata.copy(kind = MediaKind.VIDEO, contentType = "video/mp4"))
        assertEquals("videos/$id", video.publicKey)
        assertEquals("videos/${id}_poster.jpg", video.posterKey)
        assertTrue(MediaActor(id, MediaRole.ADMIN).admin)
        assertFalse(MediaActor(id, MediaRole.BUYER).admin)
    }
}
