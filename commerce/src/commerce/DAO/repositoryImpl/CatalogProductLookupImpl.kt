package commerce.DAO.repositoryImpl

import commerce.common.enums.CartProductStatus
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.model.StockChangeItem
import commerce.domain.repository.CatalogProductLookup
import commerce.exception.CommerceDependencyException
import commerce.infrastructure.catalog.CatalogInternalClient
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class CatalogProductLookupImpl(
    private val client: CatalogInternalClient,
) : CatalogProductLookup {
    override fun validateBatch(productIds: Collection<UUID>): Map<UUID, CatalogProductSnapshot> {
        val items = client.validateBatch(productIds)
        val result = LinkedHashMap<UUID, CatalogProductSnapshot>(items.size)
        for (item in items) {
            val status = try {
                CartProductStatus.valueOf(item.status)
            } catch (ex: IllegalArgumentException) {
                throw CommerceDependencyException("Unknown product status from Catalog: ${item.status}", ex)
            }
            if (item.price <= 0L) {
                throw CommerceDependencyException("Invalid product price from Catalog: ${item.price}")
            }
            if (item.stock < 0) {
                throw CommerceDependencyException("Invalid product stock from Catalog: ${item.stock}")
            }
            result[item.productId] = CatalogProductSnapshot(
                productId = item.productId,
                sellerId = item.sellerId,
                companyName = item.companyName,
                title = item.title,
                price = item.price,
                stock = item.stock,
                status = status,
                available = item.available,
                imageMediaId = item.imageMediaId,
            )
        }
        return result
    }

    override fun reserveStock(items: List<StockChangeItem>) {
        client.reserveStock(items.map { CatalogInternalClient.StockAdjustmentEntry(it.productId, it.quantity) })
    }

    override fun releaseStock(items: List<StockChangeItem>) {
        client.releaseStock(items.map { CatalogInternalClient.StockAdjustmentEntry(it.productId, it.quantity) })
    }
}
