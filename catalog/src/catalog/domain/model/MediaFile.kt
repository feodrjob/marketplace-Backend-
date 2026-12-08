package catalog.domain.model

import java.util.UUID

/**
 * Файл Media, который можно прикрепить к товару.
 *
 * <p>
 * Каталог хранит только [id]. К карточке прикрепляется файл со статусом CONFIRMED.
 * Право доступа сверяется с [ownerId]: файл доступен владельцу и администратору.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductImageRef
 */
class MediaFile(
    val id: UUID,
    val ownerId: UUID,
    val confirmed: Boolean,
)
