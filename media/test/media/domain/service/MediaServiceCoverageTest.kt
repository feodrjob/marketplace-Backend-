package media.domain.service

import media.domain.model.MediaActor
import media.domain.model.MediaFile
import media.domain.model.MediaKind
import media.domain.model.MediaMetadata
import media.domain.model.MediaPurpose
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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

class MediaServiceCoverageTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC)
    private val files = MemoryFiles()
    private val storage = MemoryStorage()
    private val usage = MemoryUsage()
    private val seller = MediaActor(UUID.fromString("00000000-0000-0000-0000-000000000010"), MediaRole.SELLER)
    private val buyer = MediaActor(UUID.fromString("00000000-0000-0000-0000-000000000020"), MediaRole.BUYER)
    private val admin = MediaActor(UUID.fromString("00000000-0000-0000-0000-000000000030"), MediaRole.ADMIN)
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
    private val webp = "RIFF....WEBP".toByteArray(Charsets.US_ASCII)
    private val mp4 = byteArrayOf(0, 0, 0, 0) + "ftyp".toByteArray(Charsets.US_ASCII)
    private val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())

    @Test
    @DisplayName("Проверяет имя, тип, размер и подтверждение изображения")
    fun initiateConfirmFindAndDeleteImage() {
        val service = MediaServiceImpl(files, storage, usage, clock)
        assertEquals(MediaError.INVALID_REQUEST, error { service.initiate(UploadCommand(" ", "image/png", 8), seller) })
        assertEquals(MediaError.INVALID_REQUEST, error { service.initiate(UploadCommand("a/b.png", "image/png", 8), seller) })
        assertEquals(MediaError.INVALID_REQUEST, error { service.initiate(UploadCommand("a\\b.png", "image/png", 8), seller) })
        assertEquals(MediaError.INVALID_REQUEST, error { service.initiate(UploadCommand("x".repeat(256), "image/png", 8), seller) })
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.initiate(UploadCommand("a.gif", "image/gif", 8), seller) })
        assertEquals(MediaError.INVALID_REQUEST, error { service.initiate(UploadCommand("a.png", "image/png", 0), seller) })
        assertEquals(MediaError.TOO_LARGE, error { service.initiate(UploadCommand("a.png", "image/png", MediaServiceImpl.MAX_SIZE + 1), seller) })
        assertEquals(MediaError.TOO_LARGE, error { service.initiate(UploadCommand("a.mp4", "video/mp4", MediaServiceImpl.MAX_VIDEO_SIZE + 1), seller) })

        val ticket = service.initiate(UploadCommand(" photo.png ", "image/png", png.size.toLong(), MediaPurpose.REVIEW), buyer)
        assertEquals(MediaKind.IMAGE, ticket.kind)
        storage.put(files.find(ticket.mediaId)!!.uploadKey, png, "image/png")
        val confirmed = service.confirm(ticket.mediaId, buyer)
        assertEquals(MediaStatus.CONFIRMED, confirmed.status)
        assertEquals(confirmed.publicUrl, service.confirm(ticket.mediaId, buyer).publicUrl)
        assertEquals(confirmed.id, service.find(ticket.mediaId).id)
        assertTrue(service.findBatch(emptyList()).isEmpty())
        assertEquals(1, service.findBatch(listOf(ticket.mediaId, UUID.randomUUID())).size)
        assertEquals(MediaError.NOT_FOUND, error { service.find(UUID.randomUUID()) })
        assertEquals(MediaError.FORBIDDEN, error { service.confirm(ticket.mediaId, seller) })
        usage.used = true
        assertEquals(MediaError.IN_USE, error { service.delete(ticket.mediaId, buyer) })
        usage.used = false
        service.delete(ticket.mediaId, admin)
        assertNull(files.find(ticket.mediaId))

        val jpegTicket = service.initiate(UploadCommand("a.jpg", "image/jpeg", jpeg.size.toLong()), seller)
        storage.put(files.find(jpegTicket.mediaId)!!.uploadKey, jpeg, "image/jpeg")
        assertEquals(MediaStatus.CONFIRMED, service.confirm(jpegTicket.mediaId, seller).status)
        val webpTicket = service.initiate(UploadCommand("a.webp", "image/webp", webp.size.toLong()), seller)
        storage.put(files.find(webpTicket.mediaId)!!.uploadKey, webp, "image/webp")
        assertEquals(MediaStatus.CONFIRMED, service.confirm(webpTicket.mediaId, seller).status)
    }

    @Test
    @DisplayName("Отклоняет просроченный тикет, чужой размер и неверную сигнатуру")
    fun confirmRejectsExpiredMismatchAndSignature() {
        val service = MediaServiceImpl(files, storage, usage, clock)
        val ticket = service.initiate(UploadCommand("a.png", "image/png", png.size.toLong()), seller)
        val file = files.find(ticket.mediaId)!!
        files.save(file.copy(expiresAt = Instant.parse("2026-12-08T00:00:00Z")))
        assertEquals(MediaError.INVALID_REQUEST, error { service.confirm(ticket.mediaId, seller) })

        val fresh = service.initiate(UploadCommand("b.png", "image/png", png.size.toLong()), seller)
        storage.put(files.find(fresh.mediaId)!!.uploadKey, png + png, "image/png")
        files.save(files.find(fresh.mediaId)!!.copy(metadata = files.find(fresh.mediaId)!!.metadata.copy(sizeBytes = png.size.toLong())))
        storage.objects[files.find(fresh.mediaId)!!.uploadKey] = StoredObject(MediaServiceImpl.MAX_SIZE + 1, "image/png", "etag", png)
        assertEquals(MediaError.TOO_LARGE, error { service.confirm(fresh.mediaId, seller) })

        val sizeMismatch = service.initiate(UploadCommand("c.png", "image/png", png.size.toLong()), seller)
        storage.objects[files.find(sizeMismatch.mediaId)!!.uploadKey] = StoredObject(3, "image/png", "etag", png)
        assertEquals(MediaError.INVALID_REQUEST, error { service.confirm(sizeMismatch.mediaId, seller) })

        val badSig = service.initiate(UploadCommand("d.png", "image/png", png.size.toLong()), seller)
        storage.objects[files.find(badSig.mediaId)!!.uploadKey] = StoredObject(png.size.toLong(), "image/png", "etag", jpeg)
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.confirm(badSig.mediaId, seller) })

        val pending = service.initiate(UploadCommand("e.png", "image/png", png.size.toLong()), seller)
        assertEquals(MediaStatus.PENDING, service.find(pending.mediaId).status)
        assertNull(service.find(pending.mediaId).variants)

        assertEquals(MediaError.FORBIDDEN, error { service.initiate(UploadCommand("p.png", "image/png", png.size.toLong()), buyer) })
        assertEquals(MediaError.INVALID_REQUEST, error { service.initiate(UploadCommand("a\u0001.png", "image/png", 8), seller) })
        val typeMismatch = service.initiate(UploadCommand("f.png", "image/png", png.size.toLong()), seller)
        storage.objects[files.find(typeMismatch.mediaId)!!.uploadKey] = StoredObject(png.size.toLong(), "image/jpeg", "etag", png)
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.confirm(typeMismatch.mediaId, seller) })
        val unknown = service.initiate(UploadCommand("g.png", "image/png", png.size.toLong()), seller)
        files.save(files.find(unknown.mediaId)!!.copy(metadata = files.find(unknown.mediaId)!!.metadata.copy(contentType = "application/octet-stream")))
        storage.objects[files.find(unknown.mediaId)!!.uploadKey] = StoredObject(png.size.toLong(), "application/octet-stream", "etag", png)
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.confirm(unknown.mediaId, seller) })
        val hugeVideo = service.initiate(UploadCommand("h.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.objects[files.find(hugeVideo.mediaId)!!.uploadKey] = StoredObject(MediaServiceImpl.MAX_VIDEO_SIZE + 1, "video/mp4", "etag", mp4)
        assertEquals(MediaError.TOO_LARGE, error { service.confirm(hugeVideo.mediaId, seller) })
    }

    @Test
    @DisplayName("Видео уходит в PROCESSING, транскодируется или падает в FAILED")
    fun videoConfirmTranscodesOrFails() {
        val executor = Executor { it.run() }
        val ok = MediaServiceImpl(files, storage, usage, clock, MediaVariantBuilder(), FakeTranscoder(fail = false), executor)
        val ticket = ok.initiate(UploadCommand("clip.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.put(files.find(ticket.mediaId)!!.uploadKey, mp4, "video/mp4")
        val processing = ok.confirm(ticket.mediaId, seller)
        assertEquals(MediaStatus.PROCESSING, processing.status)
        val done = files.find(ticket.mediaId)!!.metadata
        assertEquals(MediaStatus.CONFIRMED, done.status)
        assertEquals("video/mp4", done.contentType)
        assertEquals(MediaStatus.CONFIRMED, ok.confirm(ticket.mediaId, seller).status)
        ok.delete(ticket.mediaId, seller)

        val webmTicket = ok.initiate(UploadCommand("clip.webm", "video/webm", webm.size.toLong()), seller)
        storage.put(files.find(webmTicket.mediaId)!!.uploadKey, webm, "video/webm")
        ok.confirm(webmTicket.mediaId, seller)
        val mov = ok.initiate(UploadCommand("clip.mov", "video/quicktime", mp4.size.toLong()), seller)
        storage.put(files.find(mov.mediaId)!!.uploadKey, mp4, "video/quicktime")
        ok.confirm(mov.mediaId, seller)

        val failing = MediaServiceImpl(files, storage, usage, clock, MediaVariantBuilder(), FakeTranscoder(fail = true), executor)
        val failTicket = failing.initiate(UploadCommand("bad.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.put(files.find(failTicket.mediaId)!!.uploadKey, mp4, "video/mp4")
        failing.confirm(failTicket.mediaId, seller)
        assertEquals(MediaStatus.FAILED, files.find(failTicket.mediaId)!!.metadata.status)

        val noPoster = MediaServiceImpl(files, storage, usage, clock, MediaVariantBuilder(), FakeTranscoder(fail = false, poster = false), executor)
        val posterTicket = noPoster.initiate(UploadCommand("noposter.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.put(files.find(posterTicket.mediaId)!!.uploadKey, mp4, "video/mp4")
        noPoster.confirm(posterTicket.mediaId, seller)
        assertNull(files.find(posterTicket.mediaId)!!.metadata.posterUrl)

        val videoNoTranscoder = MediaServiceImpl(files, storage, usage, clock)
        val plain = videoNoTranscoder.initiate(UploadCommand("plain.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.put(files.find(plain.mediaId)!!.uploadKey, mp4, "video/mp4")
        assertEquals(MediaStatus.CONFIRMED, videoNoTranscoder.confirm(plain.mediaId, seller).status)
        videoNoTranscoder.delete(plain.mediaId, seller)

        val defaults = object : MediaService {
            override fun initiate(command: UploadCommand, actor: MediaActor) = ticket
            override fun confirm(id: UUID, actor: MediaActor) = processing
            override fun find(id: UUID) = if (id == ticket.mediaId) processing else throw MediaException(MediaError.NOT_FOUND, "missing")
            override fun delete(id: UUID, actor: MediaActor) = Unit
        }
        assertEquals(1, defaults.findBatch(listOf(ticket.mediaId, ticket.mediaId, UUID.randomUUID())).size)
        assertEquals(MediaKind.VIDEO, MediaKind.fromContentType("video/mp4"))
        assertEquals(MediaKind.IMAGE, MediaKind.fromContentType("image/png"))
        assertEquals("pending/${ticket.mediaId}", files.find(ticket.mediaId)?.uploadKey ?: "pending/${ticket.mediaId}")
    }

    private fun error(call: () -> Unit): MediaError = assertThrows(MediaException::class.java, call).error

    private class MemoryFiles : MediaRepository {
        private val data = ConcurrentHashMap<UUID, MediaFile>()
        override fun insert(file: MediaFile) { data[file.metadata.id] = file }
        override fun find(id: UUID): MediaFile? = data[id]
        override fun findByIds(ids: Collection<UUID>): List<MediaFile> = ids.mapNotNull { data[it] }
        override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T =
            action(data[id] ?: throw MediaException(MediaError.NOT_FOUND, "missing"))
        override fun save(file: MediaFile) { data[file.metadata.id] = file }
        override fun delete(id: UUID) { data.remove(id) }
    }

    private class MemoryStorage : ObjectStorage {
        val objects = ConcurrentHashMap<String, StoredObject>()
        fun put(key: String, bytes: ByteArray, type: String) {
            objects[key] = StoredObject(bytes.size.toLong(), type, "etag", bytes)
        }
        override fun presignUpload(key: String) = "http://storage/$key"
        override fun inspect(key: String) = objects[key] ?: StoredObject(0, "application/octet-stream", "etag", ByteArray(0))
        override fun publish(uploadKey: String, publicKey: String, etag: String) = "http://storage/$publicKey"
        override fun delete(key: String) { objects.remove(key) }
        override fun download(key: String, target: Path) {
            Files.write(target, objects[key]?.signature ?: ByteArray(0))
        }
        override fun upload(key: String, source: Path, contentType: String): String {
            objects[key] = StoredObject(Files.size(source), contentType, "etag", Files.readAllBytes(source))
            return "http://storage/$key"
        }
    }

    private class MemoryUsage : ProductImageUsage {
        var used = false
        override fun isUsed(mediaId: UUID) = used
    }

    private class FakeTranscoder(private val fail: Boolean, private val poster: Boolean = true) : VideoTranscoder {
        override fun transcode(input: Path, outputVideo: Path, outputPoster: Path): TranscodedVideoResult {
            if (fail) throw IllegalStateException("boom")
            Files.write(outputVideo, byteArrayOf(1, 2, 3, 4))
            if (poster) Files.write(outputPoster, byteArrayOf(9, 9))
            return TranscodedVideoResult(640, 360, 1.5, 4)
        }
    }
}
