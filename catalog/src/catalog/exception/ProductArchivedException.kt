package catalog.exception

/**
 * Архивный товар нельзя снова опубликовать, скрыть или изменить.
 *
 * <p>Ответ HTTP — 409. Статус [catalog.common.enums.ProductStatus.ARCHIVED] остаётся прежним.</p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogException
 */
class ProductArchivedException(message: String = MESSAGE) : CatalogException(message) {
    companion object {
        const val MESSAGE = "Archived product cannot change status"
        const val EDIT = "Archived product cannot be edited"
    }
}
