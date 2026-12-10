package catalog.web.mapper

import catalog.domain.model.ProductModel
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.SellerShopLookup
import catalog.web.dto.*
import org.springframework.stereotype.Component

@Component
class ManagedProductMapper(private val categories: CategoryRepository, private val sellers: SellerShopLookup) {
    fun response(product: ProductModel): ManagedProductResponse {
        val category = checkNotNull(categories.findById(product.categoryId))
        val shop = sellers.findBySellerId(product.sellerId)
        return ManagedProductResponse(product.id, product.title, product.description, product.price,
            product.categoryId, category.name, category.slug,
            product.images.map { ProductImageResponse(it.mediaId, it.sortOrder) }, product.sellerId,
            shop?.companyName, shop?.description, product.status, product.createdAt, product.updatedAt)
    }

    fun page(products: List<ProductModel>, query: ManagedPageQuery): ManagedProductPageResponse {
        val offset = (query.page.toLong() * query.size).coerceAtMost(products.size.toLong()).toInt()
        return ManagedProductPageResponse(products.drop(offset).take(query.size).map(::response),
            query.page, query.size, products.size.toLong())
    }
}
