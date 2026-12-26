package media.web

import media.domain.model.MediaFile
import media.domain.model.MediaKind
import media.domain.model.MediaMetadata
import media.domain.model.MediaPurpose
import media.domain.model.MediaStatus
import media.domain.repository.MediaRepository
import media.domain.service.MediaService
import media.web.controller.InternalMediaController
import media.web.controller.MediaController
import media.web.dto.MediaBatchRequest
import media.web.mapper.MediaDtoMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.UUID

class InternalMediaControllerTest {
    @Test
    @DisplayName("Lookup требует внутренний токен и отдаёт варианты")
    fun lookupRequiresTokenAndBuildsVariants() {
        val id = UUID.randomUUID()
        val files = object : MediaRepository {
            override fun insert(file: MediaFile) = Unit
            override fun find(id: UUID) = null
            override fun findByIds(ids: Collection<UUID>) = listOf(
                MediaFile(
                    MediaMetadata(id, "a.png", "image/png", 8, "http://cdn/a.png", MediaStatus.CONFIRMED, MediaKind.IMAGE, MediaPurpose.PRODUCT),
                    UUID.randomUUID(),
                    Instant.parse("2026-12-26T00:00:00Z"),
                    Instant.parse("2026-12-26T00:15:00Z"),
                ),
            )
            override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T) = action(findByIds(listOf(id)).first())
            override fun save(file: MediaFile) = Unit
            override fun delete(id: UUID) = Unit
        }
        val controller = InternalMediaController(files, "secret", "http://imgproxy", "http://minio:9000", "http://localhost:9000")
        assertEquals(403, controller.lookup(null, InternalMediaController.LookupRequest(listOf(id))).statusCode.value())
        assertEquals(403, controller.lookup("wrong", InternalMediaController.LookupRequest(listOf(id))).statusCode.value())
        assertEquals(200, controller.lookup("secret", InternalMediaController.LookupRequest(listOf(id))).statusCode.value())
        val blank = InternalMediaController(files, " ")
        assertEquals(403, blank.lookup("secret", InternalMediaController.LookupRequest(listOf(id))).statusCode.value())
    }

    @Test
    @DisplayName("Пакетный запрос Media собирает ответы сервиса")
    fun batchMapsServiceResults() {
        val id = UUID.randomUUID()
        val service = mock(MediaService::class.java)
        val metadata = MediaMetadata(id, "a.png", "image/png", 8, "http://cdn/a.png", MediaStatus.CONFIRMED)
        `when`(service.findBatch(listOf(id))).thenReturn(listOf(metadata))
        val response = MediaController(service, MediaDtoMapper()).batch(MediaBatchRequest(listOf(id)))
        assertEquals(id, response.items.single().id)
    }
}
