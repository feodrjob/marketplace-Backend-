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
    val publicKey: String get() = "images/${metadata.id}"
}
