package catalog.exception

/**
 * Публичный продавец не найден в Auth (HTTP 404).
 */
class SellerNotFoundException : CatalogException("Продавец не найден")
