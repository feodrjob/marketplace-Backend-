package catalog.domain.repository

import catalog.domain.model.MediaFile
import java.util.UUID

/**
 * Порт файлов Media, чтобы не прикрепить к товару отсутствующий или чужой файл.
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see MediaFile
 */
interface MediaFileLookup {
    fun findByIds(ids: Collection<UUID>): List<MediaFile>
}
