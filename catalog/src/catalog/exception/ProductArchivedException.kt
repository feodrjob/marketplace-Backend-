package catalog.exception

/**
 * Архивный товар нельзя снова опубликовать или скрыть.
 *
 * <p>Ответ HTTP — 409. Статус [catalog.common.enums.ProductStatus.ARCHIVED] остаётся прежним.</p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogException
 */
class ProductArchivedException : CatalogException(MESSAGE) {
    companion object {
        const val MESSAGE = "Archived product cannot change status"
    }
}
