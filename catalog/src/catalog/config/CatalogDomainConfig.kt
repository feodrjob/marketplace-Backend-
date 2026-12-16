package catalog.config

import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ProductRepository
import catalog.domain.repository.ProductSearchRepository
import catalog.domain.repository.SellerShopLookup
import catalog.domain.service.InternalProductValidationService
import catalog.domain.service.PublicCatalogService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/*
* Собирает доменные сервисы каталога из инфраструктурных зависимостей
* */
@Configuration
class CatalogDomainConfig {
    @Bean
    fun internalProductValidationService(
        products: ProductRepository,
        categories: CategoryRepository,
        sellers: SellerShopLookup,
        store: catalog.domain.repository.ProductCatalogStore,
    ) = InternalProductValidationService(products, categories, sellers, storedProducts = store)
    @Bean
    fun productCatalogService(categories: CategoryRepository, products: ProductRepository,
        store: catalog.domain.repository.ProductCatalogStore, sellers: SellerShopLookup,
        media: catalog.domain.repository.MediaFileLookup, orders: catalog.domain.repository.OrderHistoryLookup) =
        catalog.domain.service.ProductCatalogService(categories, products, store, sellers, media, orders)

    @Bean
    fun managedProductReader(products: ProductRepository, categories: CategoryRepository) =
        catalog.domain.service.ManagedProductReader(products, categories)

    @Bean
    fun publicCatalogService(
        categoryRepository: CategoryRepository,
        productRepository: ProductRepository,
        sellerShopLookup: SellerShopLookup,
        productSearchRepository: ProductSearchRepository,
    ): PublicCatalogService = PublicCatalogService(
        categories = categoryRepository,
        products = productRepository,
        sellerShops = sellerShopLookup,
        search = productSearchRepository,
    )
}
