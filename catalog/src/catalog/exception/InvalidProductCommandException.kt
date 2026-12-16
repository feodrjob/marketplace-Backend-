package catalog.exception

/**
 * Команду создания или правки товара нельзя выполнить.
 *
 * <p>
 * Ответ HTTP — 422. Пустое название, неположительная цена, неизвестные продавец,
 * категория или изображение не подменяются значением по умолчанию.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogException
 */
class InvalidProductCommandException(message: String) : CatalogException(message) {
    companion object {
        const val TITLE = "Title is required"
        const val PRICE = "Price must be greater than zero"
        const val STOCK = "Stock must not be negative"
        const val CATEGORY = "Category is not found"
        const val SELLER_REQUIRED = "Seller is required"
        const val SELLER = "Seller is not found"
        const val IMAGE = "Product image is not found"
        const val IMAGE_ACCESS = "Product image is not accessible"
        const val IMAGE_NOT_CONFIRMED = "Product image is not confirmed"
        const val IMAGE_DUPLICATE = "Product image is duplicated"
        const val STATUS = "Product status is invalid"
    }
}
