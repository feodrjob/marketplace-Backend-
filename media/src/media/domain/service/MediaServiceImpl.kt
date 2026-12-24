package media.domain.service

import media.domain.model.*
import media.domain.repository.*
import media.exception.*
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executor

/** Сценарии MAR-98 (max) и MAR-100 (max): изображения, короткие видео, ffmpeg-сжатие и imgproxy-варианты. */
class MediaServiceImpl(
    private val files: MediaRepository,
    private val storage: ObjectStorage,
    private val usage: ProductImageUsage,
    private val clock: Clock,
    private val variantBuilder: MediaVariantBuilder = MediaVariantBuilder(),
    private val videoTranscoder: VideoTranscoder? = null,
    private val transcodeExecutor: Executor? = null,
) : MediaService {
    private val logger = LoggerFactory.getLogger(javaClass)

    override fun initiate(command: UploadCommand, actor: MediaActor): UploadTicket {
        requireUploader(actor, command.purpose)
        val name = command.fileName.trim()
        if (name.isBlank() || name.length > 255 || name.any { it == '/' || it == '\\' || it.isISOControl() }) {
            fail(MediaError.INVALID_REQUEST, "Invalid fileName")
        }
        val kind = resolveKind(command.contentType)
        val maxSize = maxSizeFor(kind)
        if (command.sizeBytes <= 0) fail(MediaError.INVALID_REQUEST, "sizeBytes must be positive")
        if (command.sizeBytes > maxSize) {
            val label = if (kind == MediaKind.VIDEO) "50 MiB" else "10 MiB"
            fail(MediaError.TOO_LARGE, "File exceeds $label")
        }
        val now = clock.instant()
        val id = UUID.randomUUID()
        val file = MediaFile(
            metadata = MediaMetadata(
                id = id,
                fileName = name,
                contentType = command.contentType,
                sizeBytes = command.sizeBytes,
                publicUrl = null,
                status = MediaStatus.PENDING,
                kind = kind,
                purpose = command.purpose,
            ),
            ownerId = actor.id,
            createdAt = now,
            expiresAt = now.plus(UPLOAD_TTL),
        )
        val url = storage.presignUpload(file.uploadKey)
        files.insert(file)
        return UploadTicket(id, url, file.expiresAt, kind)
    }

    override fun find(id: UUID): MediaMetadata =
        enrichVariants((files.find(id) ?: fail(MediaError.NOT_FOUND, "Media file not found")).metadata)

    override fun findBatch(ids: Collection<UUID>): List<MediaMetadata> {
        if (ids.isEmpty()) return emptyList()
        return files.findByIds(ids).map { enrichVariants(it.metadata) }
    }

    override fun confirm(id: UUID, actor: MediaActor): MediaMetadata {
        var shouldTranscode: MediaFile? = null
        val result = files.withLocked(id) { file ->
            requireUploader(actor, file.metadata.purpose)
            requireOwner(file, actor)
            if (file.metadata.status == MediaStatus.CONFIRMED || file.metadata.status == MediaStatus.PROCESSING) {
                return@withLocked enrichVariants(file.metadata)
            }
            if (!clock.instant().isBefore(file.expiresAt)) fail(MediaError.INVALID_REQUEST, "Upload ticket has expired")
            val maxSize = maxSizeFor(file.metadata.kind)
            val stored = storage.inspect(file.uploadKey)
            if (stored.sizeBytes > maxSize) {
                val label = if (file.metadata.kind == MediaKind.VIDEO) "50 MiB" else "10 MiB"
                fail(MediaError.TOO_LARGE, "File exceeds $label")
            }
            if (stored.sizeBytes != file.metadata.sizeBytes) fail(MediaError.INVALID_REQUEST, "Uploaded size differs from sizeBytes")
            if (stored.contentType != file.metadata.contentType || !matchesSignature(stored.signature, file.metadata.contentType)) {
                fail(MediaError.UNSUPPORTED_TYPE, "Uploaded object does not match the declared media type")
            }

            if (file.metadata.kind == MediaKind.VIDEO && videoTranscoder != null && transcodeExecutor != null) {
                val processing = file.metadata.copy(status = MediaStatus.PROCESSING, failureReason = null)
                val updatedFile = file.copy(metadata = processing)
                files.save(updatedFile)
                shouldTranscode = updatedFile
                processing
            } else {
                val url = storage.publish(file.uploadKey, file.publicKey, stored.etag)
                val confirmed = enrichVariants(file.metadata.copy(status = MediaStatus.CONFIRMED, publicUrl = url))
                files.save(file.copy(metadata = confirmed))
                confirmed
            }
        }
        shouldTranscode?.let { file ->
            transcodeExecutor?.execute { processVideo(file) }
        }
        return result
    }

    private fun processVideo(file: MediaFile) {
        val transcoder = videoTranscoder ?: return
        val tempDir = Files.createTempDirectory("media-transcode-${file.metadata.id}")
        val inputFile = tempDir.resolve("input")
        val outputVideo = tempDir.resolve("output.mp4")
        val outputPoster = tempDir.resolve("poster.jpg")
        try {
            storage.download(file.uploadKey, inputFile)
            val transcoded = transcoder.transcode(inputFile, outputVideo, outputPoster)
            val videoUrl = storage.upload(file.publicKey, outputVideo, "video/mp4")
            val posterUrl = if (Files.exists(outputPoster) && Files.size(outputPoster) > 0) {
                storage.upload(file.posterKey, outputPoster, "image/jpeg")
            } else {
                null
            }
            runCatching { storage.delete(file.uploadKey) }
            files.withLocked(file.metadata.id) { current ->
                val done = current.metadata.copy(
                    status = MediaStatus.CONFIRMED,
                    contentType = "video/mp4",
                    sizeBytes = transcoded.sizeBytes,
                    width = transcoded.width,
                    height = transcoded.height,
                    durationSeconds = transcoded.durationSeconds,
                    publicUrl = videoUrl,
                    posterUrl = posterUrl,
                    failureReason = null,
                )
                files.save(current.copy(metadata = done))
                true
            }
        } catch (ex: Exception) {
            logger.error("Failed to transcode video {}", file.metadata.id, ex)
            runCatching {
                files.withLocked(file.metadata.id) { current ->
                    files.save(
                        current.copy(
                            metadata = current.metadata.copy(
                                status = MediaStatus.FAILED,
                                failureReason = (ex.message ?: "Video transcoding failed").take(500),
                            ),
                        ),
                    )
                    true
                }
            }
        } finally {
            runCatching {
                Files.deleteIfExists(inputFile)
                Files.deleteIfExists(outputVideo)
                Files.deleteIfExists(outputPoster)
                Files.deleteIfExists(tempDir)
            }
        }
    }

    override fun delete(id: UUID, actor: MediaActor) {
        files.withLocked(id) { file ->
            requireUploader(actor, file.metadata.purpose)
            requireOwner(file, actor)
            if (usage.isUsed(id)) fail(MediaError.IN_USE, "Media file is attached to a product or review")
            storage.delete(file.publicKey)
            if (file.metadata.kind == MediaKind.VIDEO) {
                runCatching { storage.delete(file.posterKey) }
            }
            storage.delete(file.uploadKey)
            files.delete(id)
            true
        }
    }

    private fun enrichVariants(metadata: MediaMetadata): MediaMetadata {
        if (metadata.status != MediaStatus.CONFIRMED || metadata.publicUrl == null) return metadata
        return metadata.copy(variants = variantBuilder.build(metadata.kind, metadata.publicUrl, metadata.posterUrl))
    }

    private fun resolveKind(contentType: String): MediaKind = when (contentType) {
        in IMAGE_TYPES -> MediaKind.IMAGE
        in VIDEO_TYPES -> MediaKind.VIDEO
        else -> fail(MediaError.UNSUPPORTED_TYPE, "Only JPEG, PNG, WEBP images and MP4, WEBM, MOV videos are supported")
    }

    private fun maxSizeFor(kind: MediaKind): Long =
        if (kind == MediaKind.VIDEO) MAX_VIDEO_SIZE else MAX_SIZE

    private fun requireUploader(actor: MediaActor, purpose: MediaPurpose) {
        if (purpose == MediaPurpose.PRODUCT && actor.role == MediaRole.BUYER) {
            fail(MediaError.FORBIDDEN, "Seller or admin role required")
        }
    }

    private fun requireOwner(file: MediaFile, actor: MediaActor) {
        if (!actor.admin && actor.id != file.ownerId) fail(MediaError.FORBIDDEN, "Only the file owner or admin may change it")
    }

    private fun matchesSignature(bytes: ByteArray, type: String): Boolean {
        val values = bytes.map { it.toInt() and 255 }
        return when (type) {
            "image/png" -> values.take(8) == listOf(137, 80, 78, 71, 13, 10, 26, 10)
            "image/jpeg" -> values.take(3) == listOf(255, 216, 255)
            "image/webp" -> bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
            "video/mp4", "video/quicktime" -> bytes.size >= 8 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp"
            "video/webm" -> values.take(4) == listOf(0x1A, 0x45, 0xDF, 0xA3)
            else -> false
        }
    }

    private fun fail(error: MediaError, message: String): Nothing = throw MediaException(error, message)

    companion object {
        const val MAX_SIZE = 10L * 1024 * 1024
        const val MAX_VIDEO_SIZE = 50L * 1024 * 1024
        val IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp")
        val VIDEO_TYPES = setOf("video/mp4", "video/webm", "video/quicktime")
        val UPLOAD_TTL: Duration = Duration.ofMinutes(15)
    }
}
