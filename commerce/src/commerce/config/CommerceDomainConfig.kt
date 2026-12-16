package commerce.config

import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.CartRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.domain.repository.IdempotencyRepository
import commerce.domain.repository.OrderRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import commerce.domain.service.CartService
import commerce.domain.service.CheckoutService
import commerce.domain.service.OrderService
import commerce.domain.service.WalletService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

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
    fun checkoutService(
        cart: CartRepository,
        wallets: WalletRepository,
        transactions: BonusTransactionRepository,
        orders: OrderRepository,
        idempotency: IdempotencyRepository,
        catalog: CatalogProductLookup,
        txRunner: TransactionRunner,
    ): CheckoutService = CheckoutService(
        cart = cart,
        wallets = wallets,
        transactions = transactions,
        orders = orders,
        idempotency = idempotency,
        catalog = catalog,
        txRunner = txRunner,
    )

    @Bean
    fun orderService(
        orders: OrderRepository,
        wallets: WalletRepository,
        transactions: BonusTransactionRepository,
        catalog: CatalogProductLookup,
        txRunner: TransactionRunner,
    ): OrderService = OrderService(
        orders = orders,
        wallets = wallets,
        transactions = transactions,
        catalog = catalog,
        txRunner = txRunner,
    )
}
