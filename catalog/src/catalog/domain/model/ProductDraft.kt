package catalog.domain.model

import java.util.UUID

/**
 * Поля товара, которые продавец или админ передают при создании и полной замене.
 *
 * <p>
 * Название и цена обязательны. Описание и изображения можно не передавать.
 * Статус и продавец здесь не задаются: статус при создании всегда ACTIVE,
 * а продавец определяется ролью вызывающего.
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductModel
 */
class ProductDraft(
    val title: String?,
    val description: String?,
    val price: Long,
    val categoryId: UUID,
    imageIds: List<UUID>?,
    val stock: Int = 0,
) {
    val imageIds: List<UUID> = imageIds?.toList() ?: emptyList()
}
