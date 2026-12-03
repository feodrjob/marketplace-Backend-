package catalog.domain.model

import java.util.UUID

/**
 * Роль, от имени которой выполняется команда кабинета.
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogActor
 */
enum class CatalogRole {
    SELLER,
    ADMIN,
}

/**
 * Участник, который создаёт или модерирует товар.
 *
 * <p>
 * [accountId] продавца совпадает с `seller_id` его товаров.
 * Админ передаёт чужой `seller_id` отдельным полем команды.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see CatalogRole
 */
class CatalogActor(
    val accountId: UUID,
    val role: CatalogRole,
) {
    fun isAdmin(): Boolean = role == CatalogRole.ADMIN
}
