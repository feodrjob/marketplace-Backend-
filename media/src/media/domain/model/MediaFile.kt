package media.domain.model

import java.time.Instant
import java.util.UUID

data class MediaFile(
    val metadata: MediaMetadata,
    val ownerId: UUID,
    val createdAt: Instant,
    val expiresAt: Instant,
) {
    val uploadKey: String get() = "pending/${metadata.id}"
    val publicKey: String
        get() = if (metadata.kind == MediaKind.VIDEO) "videos/${metadata.id}" else "images/${metadata.id}"
    val posterKey: String get() = "videos/${metadata.id}_poster.jpg"
}
