package media.domain.model

import java.time.Instant
import java.util.UUID

enum class MediaStatus { PENDING, CONFIRMED }

data class MediaActor(val id: UUID, val admin: Boolean)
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
