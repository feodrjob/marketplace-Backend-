package catalog.exception

/**
 * Действие над товаром недоступно этой роли или этому продавцу.
 *
 * <p>Ответ HTTP — 403. Чужой товар и чужой кабинет не различаются по коду.</p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogException
 */
class ProductAccessDeniedException(message: String = FOREIGN_PRODUCT) : CatalogException(message) {
    companion object {
        const val FOREIGN_PRODUCT = "Product belongs to another seller"
        const val ROLE = "Catalog role is not allowed"
    }
}
