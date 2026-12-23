package media.domain.model

import java.time.Instant
import java.util.UUID

enum class MediaStatus { PENDING, PROCESSING, CONFIRMED, FAILED }

enum class MediaKind {
    IMAGE,
    VIDEO,
    ;

    companion object {
        fun fromContentType(contentType: String): MediaKind =
            if (contentType.startsWith("video/")) VIDEO else IMAGE
    }
}

enum class MediaPurpose { PRODUCT, REVIEW }

enum class MediaRole { BUYER, SELLER, ADMIN }

data class MediaActor(val id: UUID, val role: MediaRole) {
    val admin: Boolean get() = role == MediaRole.ADMIN
}

data class MediaVariants(
    val thumb: String? = null,
    val card: String? = null,
    val full: String? = null,
    val poster: String? = null,
    val original: String? = null,
)

data class UploadCommand(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val purpose: MediaPurpose = MediaPurpose.PRODUCT,
)

data class UploadTicket(
    val mediaId: UUID,
    val uploadUrl: String,
    val expiresAt: Instant,
    val kind: MediaKind = MediaKind.IMAGE,
)

data class MediaMetadata(
    val id: UUID,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val publicUrl: String?,
    val status: MediaStatus,
    val kind: MediaKind = MediaKind.fromContentType(contentType),
    val purpose: MediaPurpose = MediaPurpose.PRODUCT,
    val width: Int? = null,
    val height: Int? = null,
    val durationSeconds: Double? = null,
    val posterUrl: String? = null,
    val variants: MediaVariants? = null,
    val failureReason: String? = null,
)
