package commerce.config

import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.CartRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.domain.repository.IdempotencyRepository
import commerce.domain.repository.OrderAnalytics
import commerce.domain.repository.OrderRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import commerce.domain.service.CartService
import commerce.domain.service.CheckoutService
import commerce.domain.service.OrderService
import commerce.domain.service.WalletService
import commerce.infrastructure.analytics.PostHogOrderAnalytics
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.databind.ObjectMapper

/** Собирает доменные сервисы commerce из портов хранилищ и клиентов. */
@Configuration
class CommerceDomainConfig {
    @Bean
    fun cartService(cart: CartRepository, catalog: CatalogProductLookup): CartService =
        CartService(cart = cart, catalog = catalog)

    @Bean
    fun walletService(
        wallets: WalletRepository,
        transactions: BonusTransactionRepository,
        idempotency: IdempotencyRepository,
        txRunner: TransactionRunner,
    ): WalletService = WalletService(
        wallets = wallets,
        transactions = transactions,
        idempotency = idempotency,
        txRunner = txRunner,
    )

    @Bean
    fun orderAnalytics(
        @Value("\${commerce.posthog.project-key:}") projectKey: String,
        @Value("\${commerce.posthog.host:https://eu.i.posthog.com}") host: String,
        objectMapper: ObjectMapper,
    ): PostHogOrderAnalytics = PostHogOrderAnalytics(
        projectKey = projectKey,
        host = host,
        objectMapper = objectMapper,
    )

    @Bean
    fun checkoutService(
        cart: CartRepository,
        wallets: WalletRepository,
        transactions: BonusTransactionRepository,
        orders: OrderRepository,
        idempotency: IdempotencyRepository,
        catalog: CatalogProductLookup,
        txRunner: TransactionRunner,
        analytics: OrderAnalytics,
    ): CheckoutService = CheckoutService(
        cart = cart,
        wallets = wallets,
        transactions = transactions,
        orders = orders,
        idempotency = idempotency,
        catalog = catalog,
        txRunner = txRunner,
        analytics = analytics,
    )

    @Bean
    fun orderService(
        orders: OrderRepository,
        wallets: WalletRepository,
        transactions: BonusTransactionRepository,
        catalog: CatalogProductLookup,
        txRunner: TransactionRunner,
        analytics: OrderAnalytics,
    ): OrderService = OrderService(
        orders = orders,
        wallets = wallets,
        transactions = transactions,
        catalog = catalog,
        txRunner = txRunner,
        analytics = analytics,
    )
}
