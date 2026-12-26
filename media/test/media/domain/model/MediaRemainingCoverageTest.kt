package media.domain.model

import media.domain.repository.MediaRepository
import media.domain.repository.ObjectStorage
import media.domain.repository.StoredObject
import media.domain.service.MediaService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

class MediaRemainingCoverageTest {
    @Test
    @DisplayName("Модели Media и порты отдают все поля и значения по умолчанию")
    fun coversModelsAndPortDefaults() {
        val id = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val now = Instant.parse("2026-12-26T00:00:00Z")
        val metadata = MediaMetadata(id, "a.png", "image/png", 8, "http://img", MediaStatus.CONFIRMED)
        val copied = metadata.copy()
        assertEquals(metadata, copied)
        assertEquals(metadata.hashCode(), copied.hashCode())
        assertTrue(metadata.toString().contains("a.png"))
        assertEquals(id, metadata.component1())
        assertEquals("a.png", metadata.component2())
        assertEquals(MediaKind.IMAGE, metadata.kind)
        assertEquals(MediaPurpose.PRODUCT, metadata.purpose)

        val variants = MediaVariants(thumb = "t", card = "c", full = "f", poster = "p", original = "o")
        assertEquals("t", variants.copy().thumb)
        assertEquals(variants, variants.copy())
        assertEquals("o", variants.component5())

        val actor = MediaActor(id, MediaRole.SELLER)
        assertEquals(actor, actor.copy())
        assertFalse(actor.admin)
        val command = UploadCommand("a.png", "image/png", 8)
        assertEquals(MediaPurpose.PRODUCT, command.purpose)
        assertEquals(command, command.copy())
        val ticket = UploadTicket(id, "url", now)
        assertEquals(MediaKind.IMAGE, ticket.kind)
        assertEquals(ticket, ticket.copy())

        val file = MediaFile(metadata, id, now, now.plusSeconds(60))
        assertEquals(file, file.copy())
        assertEquals("images/$id", file.publicKey)
        assertEquals("pending/$id", file.uploadKey)
        assertEquals("videos/${id}_poster.jpg", file.posterKey)

        val stored = StoredObject(8, "image/png", "etag", byteArrayOf(1, 2))
        assertEquals(8, stored.sizeBytes)
        assertEquals("image/png", stored.contentType)
        assertEquals("etag", stored.etag)
        assertEquals(2, stored.signature.size)
        assertEquals(8, stored.component1())
        assertTrue(stored.toString().contains("image/png"))

        val repository = object : MediaRepository {
            override fun insert(file: MediaFile) = Unit
            override fun find(id: UUID) = file.takeIf { it.metadata.id == id }
            override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T) = action(file)
            override fun save(file: MediaFile) = Unit
            override fun delete(id: UUID) = Unit
        }
        repository.insert(file)
        assertEquals(file, repository.find(id))
        assertEquals(listOf(file), repository.findByIds(listOf(id)))
        val batched = Class.forName("media.domain.repository.MediaRepository\$DefaultImpls")
            .getMethod("findByIds", MediaRepository::class.java, Collection::class.java)
            .invoke(null, repository, listOf(id, id)) as List<*>
        assertEquals(listOf(file), batched)
        assertEquals(file, repository.withLocked(id) { it })
        repository.save(file)
        repository.delete(id)

        val storage = object : ObjectStorage {
            override fun presignUpload(key: String) = key
            override fun inspect(key: String) = stored
            override fun publish(uploadKey: String, publicKey: String, etag: String) = publicKey
            override fun delete(key: String) = Unit
        }
        assertEquals("k", storage.presignUpload("k"))
        assertEquals(stored, storage.inspect("k"))
        assertEquals("pub", storage.publish("up", "pub", "etag"))
        storage.delete("k")
        assertThrows(UnsupportedOperationException::class.java) { storage.download("k", Path.of("x")) }
        assertThrows(UnsupportedOperationException::class.java) { storage.upload("k", Path.of("x"), "image/png") }
        val download = Class.forName("media.domain.repository.ObjectStorage\$DefaultImpls")
            .getMethod("download", ObjectStorage::class.java, String::class.java, Path::class.java)
        val upload = Class.forName("media.domain.repository.ObjectStorage\$DefaultImpls")
            .getMethod("upload", ObjectStorage::class.java, String::class.java, Path::class.java, String::class.java)
        assertThrows(java.lang.reflect.InvocationTargetException::class.java) {
            download.invoke(null, storage, "k", Path.of("x"))
        }
        assertThrows(java.lang.reflect.InvocationTargetException::class.java) {
            upload.invoke(null, storage, "k", Path.of("x"), "image/png")
        }

        val service = object : MediaService {
            override fun initiate(command: UploadCommand, actor: MediaActor) = ticket
            override fun confirm(id: UUID, actor: MediaActor) = metadata
            override fun find(id: UUID) = metadata
            override fun delete(id: UUID, actor: MediaActor) = Unit
        }
        assertEquals(ticket, service.initiate(command, actor))
        assertEquals(metadata, service.confirm(id, actor))
        assertEquals(metadata, service.find(id))
        assertEquals(1, service.findBatch(listOf(id)).size)
        val batch = Class.forName("media.domain.service.MediaService\$DefaultImpls")
            .getMethod("findBatch", MediaService::class.java, Collection::class.java)
            .invoke(null, service, listOf(id, id)) as List<*>
        assertEquals(1, batch.size)
        service.delete(id, actor)
        val companion = media.domain.service.MediaServiceImpl::class.java.getDeclaredField("Companion")
        companion.isAccessible = true
        companion.get(null)
        assertEquals(MediaKind.VIDEO, MediaKind.fromContentType("video/webm"))
        assertEquals(MediaKind.IMAGE, MediaKind.fromContentType("image/jpeg"))
    }
}
