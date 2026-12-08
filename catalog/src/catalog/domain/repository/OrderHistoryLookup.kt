package catalog.domain.repository

import java.util.UUID

/**
 * Порт истории заказов.
 *
 * <p>
 * Перед физическим удалением каталог спрашивает, есть ли товар в позициях заказов.
 * Корзина таким заказом не считается.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see catalog.domain.service.ProductCatalogService
 */
interface OrderHistoryLookup {
    fun hasOrders(productId: UUID): Boolean
}
