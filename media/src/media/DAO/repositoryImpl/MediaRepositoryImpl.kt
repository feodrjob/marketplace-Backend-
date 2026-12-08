package media.DAO.repositoryImpl

import media.domain.model.MediaFile
import media.domain.model.MediaMetadata
import media.domain.model.MediaStatus
import media.domain.repository.MediaRepository
import media.exception.MediaError
import media.exception.MediaException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Timestamp
import java.util.UUID

/** Адаптер PostgreSQL. Блокировки сериализуют confirm/delete одного изображения. */
@Repository
class MediaRepositoryImpl(private val jdbc: JdbcTemplate, private val transactions: TransactionTemplate) : MediaRepository {
    private val mapper = RowMapper { row, _ ->
        MediaFile(
            metadata = MediaMetadata(
                id = row.getObject("id", UUID::class.java),
                fileName = row.getString("file_name"),
                contentType = row.getString("content_type"),
                sizeBytes = row.getLong("size_bytes"),
                publicUrl = row.getString("public_url"),
                status = MediaStatus.valueOf(row.getString("status")),
            ),
            ownerId = row.getObject("owner_id", UUID::class.java),
            createdAt = row.getTimestamp("created_at").toInstant(),
            expiresAt = row.getTimestamp("expires_at").toInstant(),
        )
    }

    override fun insert(file: MediaFile) {
        val data = file.metadata
        jdbc.update(
            """INSERT INTO media.media_files(id, owner_id, file_name, content_type, size_bytes, status, public_url, created_at, expires_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            data.id, file.ownerId, data.fileName, data.contentType, data.sizeBytes,
            data.status.name, data.publicUrl, Timestamp.from(file.createdAt), Timestamp.from(file.expiresAt),
        )
    }

    override fun find(id: UUID): MediaFile? =
        jdbc.query("SELECT * FROM media.media_files WHERE id = ?", mapper, id).firstOrNull()

    override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T = checkNotNull(transactions.execute {
        val file = jdbc.query("SELECT * FROM media.media_files WHERE id = ? FOR UPDATE", mapper, id).firstOrNull()
            ?: throw MediaException(MediaError.NOT_FOUND, "Image not found")
        action(file)
    })

    override fun save(file: MediaFile) {
        jdbc.update(
            "UPDATE media.media_files SET status = ?, public_url = ? WHERE id = ?",
            file.metadata.status.name, file.metadata.publicUrl, file.metadata.id,
        )
    }

    override fun delete(id: UUID) {
        jdbc.update("DELETE FROM media.media_files WHERE id = ?", id)
    }
}
