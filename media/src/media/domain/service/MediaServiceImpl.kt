package media.domain.service

import media.domain.model.*
import media.domain.repository.*
import media.exception.*
import java.time.Clock
import java.time.Duration
import java.util.UUID

/** Сценарии US-3.1; зависимости хранилищ передаются через доменные порты. */
class MediaServiceImpl(
    private val files: MediaRepository,
    private val storage: ObjectStorage,
    private val usage: ProductImageUsage,
    private val clock: Clock,
) : MediaService {
    override fun initiate(command: UploadCommand, actor: MediaActor): UploadTicket {
        requireUploader(actor)
        val name = command.fileName.trim()
        if (name.isBlank() || name.length > 255 || name.any { it == '/' || it == '\\' || it.isISOControl() }) {
            fail(MediaError.INVALID_REQUEST, "Invalid fileName")
        }
        if (command.contentType !in setOf("image/jpeg", "image/png", "image/webp")) {
            fail(MediaError.UNSUPPORTED_TYPE, "Only JPEG, PNG and WEBP are supported")
        }
        if (command.sizeBytes <= 0) fail(MediaError.INVALID_REQUEST, "sizeBytes must be positive")
        if (command.sizeBytes > MAX_SIZE) fail(MediaError.TOO_LARGE, "Image exceeds 10 MiB")
        val now = clock.instant()
        val id = UUID.randomUUID()
        val file = MediaFile(MediaMetadata(id, name, command.contentType, command.sizeBytes, null, MediaStatus.PENDING), actor.id, now, now.plus(UPLOAD_TTL))
        val url = storage.presignUpload(file.uploadKey)
        files.insert(file)
        return UploadTicket(id, url, file.expiresAt)
    }

    override fun find(id: UUID): MediaMetadata = (files.find(id) ?: fail(MediaError.NOT_FOUND, "Image not found")).metadata

    override fun confirm(id: UUID, actor: MediaActor): MediaMetadata = files.withLocked(id) { file ->
        requireUploader(actor)
        requireOwner(file, actor)
        if (file.metadata.status == MediaStatus.CONFIRMED) return@withLocked file.metadata
        if (!clock.instant().isBefore(file.expiresAt)) fail(MediaError.INVALID_REQUEST, "Upload ticket has expired")
        val stored = storage.inspect(file.uploadKey)
        if (stored.sizeBytes > MAX_SIZE) fail(MediaError.TOO_LARGE, "Image exceeds 10 MiB")
        if (stored.sizeBytes != file.metadata.sizeBytes) fail(MediaError.INVALID_REQUEST, "Uploaded size differs from sizeBytes")
        if (stored.contentType != file.metadata.contentType || !matchesSignature(stored.signature, file.metadata.contentType)) {
            fail(MediaError.UNSUPPORTED_TYPE, "Uploaded object does not match the declared image type")
        }
        val url = storage.publish(file.uploadKey, file.publicKey, stored.etag)
        val result = file.metadata.copy(status = MediaStatus.CONFIRMED, publicUrl = url)
        files.save(file.copy(metadata = result))
        result
    }

    override fun delete(id: UUID, actor: MediaActor) {
        requireUploader(actor)
        files.withLocked(id) { file ->
            requireOwner(file, actor)
            if (usage.isUsed(id)) fail(MediaError.IN_USE, "Image is attached to a product")
            storage.delete(file.publicKey)
            storage.delete(file.uploadKey)
            files.delete(id)
            true
        }
    }

    private fun requireUploader(actor: MediaActor) {
        if (actor.role == MediaRole.BUYER) {
            fail(MediaError.FORBIDDEN, "Seller or admin role required")
        }
    }

    private fun requireOwner(file: MediaFile, actor: MediaActor) {
        if (!actor.admin && actor.id != file.ownerId) fail(MediaError.FORBIDDEN, "Only the image owner or admin may change it")
    }

    private fun matchesSignature(bytes: ByteArray, type: String): Boolean {
        val values = bytes.map { it.toInt() and 255 }
        return when (type) {
            "image/png" -> values.take(8) == listOf(137, 80, 78, 71, 13, 10, 26, 10)
            "image/jpeg" -> values.take(3) == listOf(255, 216, 255)
            "image/webp" -> bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
            else -> false
        }
    }

    private fun fail(error: MediaError, message: String): Nothing = throw MediaException(error, message)

    companion object {
        const val MAX_SIZE = 10L * 1024 * 1024
        val UPLOAD_TTL: Duration = Duration.ofMinutes(15)
    }
}
