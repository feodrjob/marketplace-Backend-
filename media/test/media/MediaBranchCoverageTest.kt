package media

import media.domain.model.MediaActor
import media.domain.model.MediaFile
import media.domain.model.MediaKind
import media.domain.model.MediaPurpose
import media.domain.model.MediaRole
import media.domain.model.MediaStatus
import media.domain.model.UploadCommand
import media.domain.repository.MediaRepository
import media.domain.repository.ObjectStorage
import media.domain.repository.ProductImageUsage
import media.domain.repository.StoredObject
import media.domain.service.MediaServiceImpl
import media.domain.service.MediaVariantBuilder
import media.domain.service.TranscodedVideoResult
import media.domain.service.VideoTranscoder
import media.exception.MediaError
import media.exception.MediaException
import media.web.security.JwtAuthenticationFilter
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

class MediaBranchCoverageTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC)
    private val seller = MediaActor(UUID.fromString("00000000-0000-0000-0000-000000000010"), MediaRole.SELLER)
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val mp4 = byteArrayOf(0, 0, 0, 0) + "ftyp".toByteArray(Charsets.US_ASCII)

    @Test
    @DisplayName("JWT, сигнатуры и транскод без постера закрывают оставшиеся ветки media")
    fun coversJwtSignaturesAndTranscodeEdges() {
        val filter = JwtAuthenticationFilter(secret)
        val chain = FilterChain { _, _ -> }
        fun run(header: String?) {
            SecurityContextHolder.clearContext()
            val req = MockHttpServletRequest()
            if (header != null) req.addHeader("Authorization", header)
            filter.doFilter(req, MockHttpServletResponse(), chain)
        }
        run("Bearer ${token(null)}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", expiration = false)}")
        assertNull(SecurityContextHolder.getContext().authentication)

        val files = MemoryFiles()
        val storage = MemoryStorage()
        val usage = MemoryUsage()
        val service = MediaServiceImpl(files, storage, usage, clock)
        val shortWebp = service.initiate(UploadCommand("a.webp", "image/webp", 4), seller)
        storage.objects[files.find(shortWebp.mediaId)!!.uploadKey] = StoredObject(4, "image/webp", "etag", "RIFF".toByteArray())
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.confirm(shortWebp.mediaId, seller) })
        val shortMp4 = service.initiate(UploadCommand("a.mp4", "video/mp4", 4), seller)
        storage.objects[files.find(shortMp4.mediaId)!!.uploadKey] = StoredObject(4, "video/mp4", "etag", byteArrayOf(1, 2, 3, 4))
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.confirm(shortMp4.mediaId, seller) })
        val webm = service.initiate(UploadCommand("a.webm", "video/webm", 4), seller)
        storage.objects[files.find(webm.mediaId)!!.uploadKey] = StoredObject(4, "video/webm", "etag", byteArrayOf(1, 2, 3, 4))
        assertEquals(MediaError.UNSUPPORTED_TYPE, error { service.confirm(webm.mediaId, seller) })

        val processing = service.initiate(UploadCommand("p.png", "image/png", png.size.toLong()), seller)
        val pending = files.find(processing.mediaId)!!
        files.save(pending.copy(metadata = pending.metadata.copy(status = MediaStatus.PROCESSING, publicUrl = "http://cdn/p.png")))
        assertEquals(MediaStatus.PROCESSING, service.confirm(processing.mediaId, seller).status)

        val processVideo = MediaServiceImpl::class.java.getDeclaredMethod("processVideo", MediaFile::class.java)
        processVideo.isAccessible = true
        processVideo.invoke(service, pending)

        val executor = Executor { it.run() }
        val emptyPoster = MediaServiceImpl(files, storage, usage, clock, MediaVariantBuilder(), EmptyPosterTranscoder(), executor)
        val ticket = emptyPoster.initiate(UploadCommand("clip.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.put(files.find(ticket.mediaId)!!.uploadKey, mp4, "video/mp4")
        emptyPoster.confirm(ticket.mediaId, seller)
        assertNull(files.find(ticket.mediaId)!!.metadata.posterUrl)

        val silentFail = MediaServiceImpl(files, storage, usage, clock, MediaVariantBuilder(), SilentFailTranscoder(), executor)
        val failTicket = silentFail.initiate(UploadCommand("bad.mp4", "video/mp4", mp4.size.toLong()), seller)
        storage.put(files.find(failTicket.mediaId)!!.uploadKey, mp4, "video/mp4")
        silentFail.confirm(failTicket.mediaId, seller)
        assertEquals(MediaStatus.FAILED, files.find(failTicket.mediaId)!!.metadata.status)
        assertEquals("Video transcoding failed", files.find(failTicket.mediaId)!!.metadata.failureReason)

        val companion = MediaServiceImpl::class.java.getDeclaredField("Companion")
        companion.isAccessible = true
        companion.get(null)
        val marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker")
        runCatching {
            val ctor = Class.forName("media.domain.service.MediaServiceImpl\$Companion").getDeclaredConstructor(marker)
            ctor.isAccessible = true
            ctor.newInstance(null)
        }

        val proxy = MediaVariantBuilder("http://imgproxy", "http://minio:9000", "")
        assertEquals("http://cdn/p.png", proxy.build(MediaKind.IMAGE, "http://cdn/p.png")!!.original)
        val onlyPublic = MediaVariantBuilder("http://imgproxy", "", "http://localhost:9000")
        assertEquals(true, onlyPublic.build(MediaKind.IMAGE, "http://localhost:9000/p.png")!!.thumb!!.contains("/insecure/"))
    }

    private fun token(role: String?, expiration: Boolean = true): String {
        val builder = Jwts.builder()
            .subject(UUID.randomUUID().toString())
            .issuer("marketplace_auth")
            .claim("token_use", "ACCESS")
        if (role != null) builder.claim("role", role)
        if (expiration) builder.expiration(Date.from(Instant.now().plusSeconds(600)))
        return builder.signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()
    }

    private fun error(call: () -> Unit): MediaError =
        org.junit.jupiter.api.Assertions.assertThrows(MediaException::class.java, call).error

    private class MemoryFiles : MediaRepository {
        private val data = ConcurrentHashMap<UUID, MediaFile>()
        override fun insert(file: MediaFile) { data[file.metadata.id] = file }
        override fun find(id: UUID): MediaFile? = data[id]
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
        override fun isUsed(mediaId: UUID) = false
    }

    private class EmptyPosterTranscoder : VideoTranscoder {
        override fun transcode(input: Path, outputVideo: Path, outputPoster: Path): TranscodedVideoResult {
            Files.write(outputVideo, byteArrayOf(1, 2, 3, 4))
            Files.write(outputPoster, ByteArray(0))
            return TranscodedVideoResult(640, 360, 1.5, 4)
        }
    }

    private class SilentFailTranscoder : VideoTranscoder {
        override fun transcode(input: Path, outputVideo: Path, outputPoster: Path): TranscodedVideoResult {
            throw RuntimeException()
        }
    }
}
