package catalog.exception

/**
 * В кабинете нет товара с запрошенным идентификатором.
 *
 * <p>
 * Ответ HTTP — 404.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogException
 */
class ManagedProductNotFoundException : CatalogException(MESSAGE) {
    companion object {
        const val MESSAGE = "Product is not found"
    }
}
