package media.domain.repository

import media.domain.model.MediaActor
import media.domain.model.MediaFile
import media.domain.model.MediaKind
import media.domain.model.MediaMetadata
import media.domain.model.MediaPurpose
import media.domain.model.MediaRole
import media.domain.model.MediaStatus
import media.domain.model.UploadCommand
import media.domain.model.UploadTicket
import media.domain.service.MediaService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

class MediaPortDefaultTest {
    @Test
    @DisplayName("Порты Media оставляют пакетное чтение и нереализованные download/upload")
    fun coversDefaultPortMethods() {
        val id = UUID.randomUUID()
        val file = MediaFile(
            MediaMetadata(id, "a.png", "image/png", 8, null, MediaStatus.PENDING, MediaKind.IMAGE, MediaPurpose.PRODUCT),
            UUID.randomUUID(),
            Instant.parse("2026-12-26T00:00:00Z"),
            Instant.parse("2026-12-26T00:15:00Z"),
        )
        val repository = object : MediaRepository {
            override fun insert(file: MediaFile) = Unit
            override fun find(id: UUID) = if (id == file.metadata.id) file else null
            override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T) = action(file)
            override fun save(file: MediaFile) = Unit
            override fun delete(id: UUID) = Unit
        }
        assertEquals(listOf(file), repository.findByIds(listOf(id, id, UUID.randomUUID())))

        val storage = object : ObjectStorage {
            override fun presignUpload(key: String) = key
            override fun inspect(key: String) = StoredObject(1, "image/png", "etag", ByteArray(0))
            override fun publish(uploadKey: String, publicKey: String, etag: String) = publicKey
            override fun delete(key: String) = Unit
        }
        assertThrows(UnsupportedOperationException::class.java) { storage.download("k", Path.of("x")) }
        assertThrows(UnsupportedOperationException::class.java) { storage.upload("k", Path.of("x"), "image/png") }

        val service = object : MediaService {
            override fun initiate(command: UploadCommand, actor: MediaActor) =
                UploadTicket(id, "url", file.expiresAt, MediaKind.IMAGE)
            override fun confirm(id: UUID, actor: MediaActor) = file.metadata
            override fun find(id: UUID) = file.metadata
            override fun delete(id: UUID, actor: MediaActor) = Unit
        }
        assertEquals(1, service.findBatch(listOf(id, id)).size)
        MediaActor(UUID.randomUUID(), MediaRole.ADMIN)
    }
}
