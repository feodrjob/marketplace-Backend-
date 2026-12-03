package media.domain.repository

import media.domain.model.MediaFile
import java.util.UUID

interface MediaRepository {
    fun insert(file: MediaFile)
    fun find(id: UUID): MediaFile?
    /** Удерживает блокировку строки и транзакцию до завершения действия. */
    fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T
    fun save(file: MediaFile)
    fun delete(id: UUID)
}
