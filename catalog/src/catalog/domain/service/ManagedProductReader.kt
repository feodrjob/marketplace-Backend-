package catalog.domain.service

import catalog.domain.model.*
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ProductRepository
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductAccessDeniedException
import java.util.UUID

class ManagedProductReader(private val products: ProductRepository, private val categories: CategoryRepository) {
    fun get(actor: CatalogActor, id: UUID): ProductModel {
        val product = products.findById(id) ?: throw ManagedProductNotFoundException()
        if (!actor.isAdmin() && product.sellerId != actor.accountId) throw ProductAccessDeniedException()
        return product
    }

    fun own(actor: CatalogActor, query: SellerProductQuery): List<ProductModel> {
        if (actor.role != CatalogRole.SELLER) throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        return select(query.categoryIds, query.categorySlugs).filter {
            it.sellerId == actor.accountId && (query.statuses.isEmpty() || it.status in query.statuses)
        }
    }

    fun all(actor: CatalogActor, query: AdminProductQuery): List<ProductModel> {
        if (!actor.isAdmin()) throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        return select(query.categoryIds, query.categorySlugs).filter {
            (query.sellerIds.isEmpty() || it.sellerId in query.sellerIds) &&
                (query.statuses.isEmpty() || it.status in query.statuses)
        }
    }

    private fun select(ids: Set<UUID>, slugs: Set<String>): List<ProductModel> {
        val categorySlugs = categories.findAll().associate { it.id to it.slug }
        return products.findAll().filter {
            (ids.isEmpty() || it.categoryId in ids) && (slugs.isEmpty() || categorySlugs[it.categoryId] in slugs)
        }.sortedWith(compareByDescending<ProductModel> { it.createdAt }.thenBy { it.id })
    }
}
