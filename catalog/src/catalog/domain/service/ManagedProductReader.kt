package catalog.domain.service

import catalog.domain.model.*
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ManagedProductFilter
import catalog.domain.repository.ManagedProductSlice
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

    fun ownPage(actor: CatalogActor, query: SellerProductQuery, page: Int, size: Int): ManagedProductSlice {
        if (actor.role != CatalogRole.SELLER) throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        val effectiveCategories = resolveCategoryIds(query.categoryIds, query.categorySlugs)
            ?: return ManagedProductSlice(emptyList(), 0L)
        return products.findManaged(
            ManagedProductFilter(
                sellerIds = setOf(actor.accountId),
                categoryIds = effectiveCategories,
                statuses = query.statuses,
            ),
            page,
            size,
        )
    }

    fun all(actor: CatalogActor, query: AdminProductQuery): List<ProductModel> {
        if (!actor.isAdmin()) throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        return select(query.categoryIds, query.categorySlugs).filter {
            (query.sellerIds.isEmpty() || it.sellerId in query.sellerIds) &&
                (query.statuses.isEmpty() || it.status in query.statuses)
        }
    }

    fun allPage(actor: CatalogActor, query: AdminProductQuery, page: Int, size: Int): ManagedProductSlice {
        if (!actor.isAdmin()) throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        val effectiveCategories = resolveCategoryIds(query.categoryIds, query.categorySlugs)
            ?: return ManagedProductSlice(emptyList(), 0L)
        return products.findManaged(
            ManagedProductFilter(
                sellerIds = query.sellerIds,
                categoryIds = effectiveCategories,
                statuses = query.statuses,
            ),
            page,
            size,
        )
    }

    private fun resolveCategoryIds(ids: Set<UUID>, slugs: Set<String>): Set<UUID>? {
        if (slugs.isEmpty()) return ids
        val slugIds = categories.findAll().filter { it.slug in slugs }.map { it.id }.toSet()
        if (slugIds.isEmpty()) return null
        if (ids.isEmpty()) return slugIds
        val intersected = ids.intersect(slugIds)
        return intersected.ifEmpty { null }
    }

    private fun select(ids: Set<UUID>, slugs: Set<String>): List<ProductModel> {
        val categorySlugs = categories.findAll().associate { it.id to it.slug }
        return products.findAll().filter {
            (ids.isEmpty() || it.categoryId in ids) && (slugs.isEmpty() || categorySlugs[it.categoryId] in slugs)
        }.sortedWith(compareByDescending<ProductModel> { it.createdAt }.thenBy { it.id })
    }
}
