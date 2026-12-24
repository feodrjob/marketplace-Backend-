package catalog.common.enums

/**
 * Жизненный цикл товара.
 *
 * <p>
 * На витрину попадает только [ACTIVE]. [HIDDEN] можно опубликовать снова,
 * [ARCHIVED] остаётся ради истории заказов и повторно не публикуется.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see catalog.domain.model.ProductModel
 */
enum class ProductStatus {
    PENDING_MODERATION,
    ACTIVE,
    HIDDEN,
    REJECTED,
    BLOCKED,
    ARCHIVED,
}
