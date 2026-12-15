package commerce.DAO.repositoryImpl

import commerce.common.enums.CartProductStatus
import commerce.domain.model.CatalogProductSnapshot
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
            result[item.productId] = CatalogProductSnapshot(
                productId = item.productId,
                sellerId = item.sellerId,
                companyName = item.companyName,
                title = item.title,
                price = item.price,
                status = status,
                available = item.available,
                imageMediaId = item.imageMediaId,
            )
        }
        return result
    }
}
