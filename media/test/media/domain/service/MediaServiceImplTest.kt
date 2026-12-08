package media.domain.service

import media.domain.model.MediaActor
import media.domain.model.MediaFile
import media.domain.model.MediaRole
import media.domain.model.MediaStatus
import media.domain.model.UploadCommand
import media.domain.repository.MediaRepository
import media.domain.repository.ObjectStorage
import media.domain.repository.ProductImageUsage
import media.domain.repository.StoredObject
import media.exception.MediaError
import media.exception.MediaException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Роль загрузки US-3.1 без базы и HTTP.
 */
class MediaServiceImplTest {
    private val files = MemoryFiles()
    private val storage = MemoryStorage()
    private val usage = MemoryUsage()
    private val service = MediaServiceImpl(files, storage, usage, Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC))
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val seller = MediaActor(sellerId, MediaRole.SELLER)
    private val buyer = MediaActor(UUID.fromString("00000000-0000-0000-0000-000000000020"), MediaRole.BUYER)

    @Test
    fun buyerCannotUploadConfirmOrDelete() {
        val ticket = service.initiate(UploadCommand("photo.png", "image/png", 8), seller)
        assertEquals(MediaStatus.PENDING, files.find(ticket.mediaId)!!.metadata.status)

        assertEquals(MediaError.FORBIDDEN, denied { service.initiate(UploadCommand("photo.png", "image/png", 8), buyer) })
        assertEquals(MediaError.FORBIDDEN, denied { service.confirm(ticket.mediaId, buyer) })
        assertEquals(MediaError.FORBIDDEN, denied { service.delete(ticket.mediaId, buyer) })
    }

    private fun denied(call: () -> Unit): MediaError {
        return assertThrows(MediaException::class.java, call).error
    }

    private class MemoryFiles : MediaRepository {
        private val files = ConcurrentHashMap<UUID, MediaFile>()
        override fun insert(file: MediaFile) { files[file.metadata.id] = file }
        override fun find(id: UUID): MediaFile? = files[id]
        override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T {
            return action(files[id] ?: throw MediaException(MediaError.NOT_FOUND, "Image not found"))
        }
        override fun save(file: MediaFile) { files[file.metadata.id] = file }
        override fun delete(id: UUID) { files.remove(id) }
    }

    private class MemoryStorage : ObjectStorage {
        override fun presignUpload(key: String): String = "http://storage/$key"
        override fun inspect(key: String): StoredObject = StoredObject(0, "image/png", "etag", ByteArray(0))
        override fun publish(uploadKey: String, publicKey: String, etag: String): String = "http://storage/$publicKey"
        override fun delete(key: String) = Unit
    }

    private class MemoryUsage : ProductImageUsage {
        override fun isUsed(mediaId: UUID): Boolean = false
    }
}
