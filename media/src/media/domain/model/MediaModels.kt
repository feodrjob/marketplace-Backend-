package media.domain.model

import java.time.Instant
import java.util.UUID

enum class MediaStatus { PENDING, CONFIRMED }

enum class MediaRole { BUYER, SELLER, ADMIN }

data class MediaActor(val id: UUID, val role: MediaRole) {
    val admin: Boolean get() = role == MediaRole.ADMIN
}
data class UploadCommand(val fileName: String, val contentType: String, val sizeBytes: Long)
data class UploadTicket(val mediaId: UUID, val uploadUrl: String, val expiresAt: Instant)
data class MediaMetadata(
    val id: UUID,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val publicUrl: String?,
    val status: MediaStatus,
)
