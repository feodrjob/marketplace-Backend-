package catalog.web.mapper

import catalog.domain.model.ProductModel
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ManagedProductSlice
import catalog.domain.repository.SellerShopLookup
import catalog.web.dto.*
import org.springframework.stereotype.Component

@Component
class ManagedProductMapper(private val categories: CategoryRepository, private val sellers: SellerShopLookup) {
    fun response(product: ProductModel): ManagedProductResponse {
        val category = checkNotNull(categories.findById(product.categoryId))
        val shop = sellers.findBySellerId(product.sellerId)
        return ManagedProductResponse(
            id = product.id,
            title = product.title,
            description = product.description,
            price = product.price,
            stock = product.stock,
            categoryId = product.categoryId,
            categoryName = category.name,
            categorySlug = category.slug,
            images = product.images.map { ProductImageResponse(it.mediaId, it.sortOrder) },
            sellerId = product.sellerId,
            companyName = shop?.companyName,
            sellerDescription = shop?.description,
            status = product.status,
            createdAt = product.createdAt,
            updatedAt = product.updatedAt,
            media = product.images.map { ProductMediaItem(it.mediaId, it.sortOrder) },
            ratingAvg = product.ratingAvg,
            reviewsCount = product.reviewsCount,
            favoritesCount = product.favoritesCount,
            moderationCaseId = product.moderationCaseId,
            moderationComment = product.moderationComment,
            blockedReason = product.blockedReason,
        )
    }

    fun page(slice: ManagedProductSlice, query: ManagedPageQuery): ManagedProductPageResponse {
        if (slice.items.isEmpty()) {
            return ManagedProductPageResponse(emptyList(), query.page, query.size, slice.total)
        }
        val categoriesById = categories.findAll().associateBy { it.id }
        val shopsBySeller = slice.items.map { it.sellerId }.distinct().associateWith { sellers.findBySellerId(it) }
        val responses = slice.items.map { product ->
            val category = checkNotNull(categoriesById[product.categoryId])
            val shop = shopsBySeller[product.sellerId]
            ManagedProductResponse(
                id = product.id,
                title = product.title,
                description = product.description,
                price = product.price,
                stock = product.stock,
                categoryId = product.categoryId,
                categoryName = category.name,
                categorySlug = category.slug,
                images = product.images.map { ProductImageResponse(it.mediaId, it.sortOrder) },
                sellerId = product.sellerId,
                companyName = shop?.companyName,
                sellerDescription = shop?.description,
                status = product.status,
                createdAt = product.createdAt,
                updatedAt = product.updatedAt,
                media = product.images.map { ProductMediaItem(it.mediaId, it.sortOrder) },
                ratingAvg = product.ratingAvg,
                reviewsCount = product.reviewsCount,
                favoritesCount = product.favoritesCount,
                moderationCaseId = product.moderationCaseId,
                moderationComment = product.moderationComment,
                blockedReason = product.blockedReason,
            )
        }
        return ManagedProductPageResponse(responses, query.page, query.size, slice.total)
    }

    fun page(products: List<ProductModel>, query: ManagedPageQuery): ManagedProductPageResponse {
        val offset = (query.page.toLong() * query.size).coerceAtMost(products.size.toLong()).toInt()
        return ManagedProductPageResponse(products.drop(offset).take(query.size).map(::response),
            query.page, query.size, products.size.toLong())
    }
}
