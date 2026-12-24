package media.DAO.repositoryImpl

import media.domain.model.*
import media.domain.repository.MediaRepository
import media.exception.MediaError
import media.exception.MediaException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Timestamp
import java.util.UUID

/** Адаптер PostgreSQL. Блокировки сериализуют confirm/delete одного файла. */
@Repository
class MediaRepositoryImpl(private val jdbc: JdbcTemplate, private val transactions: TransactionTemplate) : MediaRepository {
    private val mapper = RowMapper { row, _ ->
        val contentType = row.getString("content_type")
        MediaFile(
            metadata = MediaMetadata(
                id = row.getObject("id", UUID::class.java),
                fileName = row.getString("file_name"),
                contentType = contentType,
                sizeBytes = row.getLong("size_bytes"),
                publicUrl = row.getString("public_url"),
                status = MediaStatus.valueOf(row.getString("status")),
                kind = row.getString("kind")?.let { MediaKind.valueOf(it) } ?: MediaKind.fromContentType(contentType),
                purpose = row.getString("purpose")?.let { MediaPurpose.valueOf(it) } ?: MediaPurpose.PRODUCT,
                width = row.getObject("width") as? Int,
                height = row.getObject("height") as? Int,
                durationSeconds = row.getObject("duration_seconds") as? Double,
                posterUrl = row.getString("poster_url"),
                failureReason = row.getString("failure_reason"),
            ),
            ownerId = row.getObject("owner_id", UUID::class.java),
            createdAt = row.getTimestamp("created_at").toInstant(),
            expiresAt = row.getTimestamp("expires_at").toInstant(),
        )
    }

    override fun insert(file: MediaFile) {
        val data = file.metadata
        jdbc.update(
            """INSERT INTO media.media_files(id, owner_id, file_name, content_type, size_bytes, status, public_url,
               kind, purpose, width, height, duration_seconds, poster_url, failure_reason, created_at, expires_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            data.id, file.ownerId, data.fileName, data.contentType, data.sizeBytes,
            data.status.name, data.publicUrl, data.kind.name, data.purpose.name,
            data.width, data.height, data.durationSeconds, data.posterUrl, data.failureReason,
            Timestamp.from(file.createdAt), Timestamp.from(file.expiresAt),
        )
    }

    override fun find(id: UUID): MediaFile? =
        jdbc.query("SELECT * FROM media.media_files WHERE id = ?", mapper, id).firstOrNull()

    override fun findByIds(ids: Collection<UUID>): List<MediaFile> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return emptyList()
        val placeholders = unique.joinToString(",") { "?" }
        return jdbc.query("SELECT * FROM media.media_files WHERE id IN ($placeholders)", mapper, *unique.toTypedArray())
    }

    override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T = checkNotNull(transactions.execute {
        val file = jdbc.query("SELECT * FROM media.media_files WHERE id = ? FOR UPDATE", mapper, id).firstOrNull()
            ?: throw MediaException(MediaError.NOT_FOUND, "Media file not found")
        action(file)
    })

    override fun save(file: MediaFile) {
        val data = file.metadata
        jdbc.update(
            """UPDATE media.media_files
               SET status = ?, public_url = ?, width = ?, height = ?, duration_seconds = ?, poster_url = ?, failure_reason = ?
               WHERE id = ?""",
            data.status.name, data.publicUrl, data.width, data.height, data.durationSeconds,
            data.posterUrl, data.failureReason, data.id,
        )
    }

    override fun delete(id: UUID) {
        jdbc.update("DELETE FROM media.media_files WHERE id = ?", id)
    }
}
