package catalog.exception

/**
 * Конфликт остатка или состояния публикации товара (HTTP 409).
 */
class ProductStockConflictException(message: String) : CatalogException(message)
