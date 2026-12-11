package catalog.domain.model

import catalog.common.enums.ProductStatus
import catalog.exception.InvalidCatalogQueryException
import java.util.UUID

/**
 * Отбор товаров своего магазина.
 *
 * <p>
 * Продавец без фильтров видит ACTIVE, HIDDEN и ARCHIVED.
 * Разные поля объединяются через AND, значения одного поля через OR.
 * </p>
 * 
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductModel
 */
class SellerProductQuery(
    categoryIds: Set<UUID>,
    categorySlugs: Set<String>,
    statuses: Set<ProductStatus> = emptySet(),
) {
    val statuses: Set<ProductStatus> = statuses.toSet()
    val categoryIds: Set<UUID> = categoryIds.toSet()
    val categorySlugs: Set<String> = categorySlugs.toSet()

    companion object {
        private val FIELDS = setOf("category", "categoryId", "status")

        // Собирает фильтры кабинета продавца.
        fun parse(filters: List<ProductFilterClause>): SellerProductQuery {
            val collected = CabinetFilters.collect(filters, FIELDS)
            return SellerProductQuery(collected.categoryIds, collected.categorySlugs, collected.statuses)
        }

        fun all(): SellerProductQuery = SellerProductQuery(emptySet(), emptySet())
    }
}

/**
 * Отбор товаров всех продавцов для администратора.
 * 
 * @since 0.0.1
 * @author lllnightlll
 * @see SellerProductQuery
 */
class AdminProductQuery(
    statuses: Set<ProductStatus>,
    sellerIds: Set<UUID>,
    categoryIds: Set<UUID>,
    categorySlugs: Set<String>,
) {
    val statuses: Set<ProductStatus> = statuses.toSet()
    val sellerIds: Set<UUID> = sellerIds.toSet()
    val categoryIds: Set<UUID> = categoryIds.toSet()
    val categorySlugs: Set<String> = categorySlugs.toSet()

    companion object {
        private val FIELDS = setOf("status", "sellerId", "category", "categoryId")

        // Собирает фильтры админского списка.
        fun parse(filters: List<ProductFilterClause>): AdminProductQuery {
            val collected = CabinetFilters.collect(filters, FIELDS)
            return AdminProductQuery(
                collected.statuses,
                collected.sellerIds,
                collected.categoryIds,
                collected.categorySlugs,
            )
        }

        fun all(): AdminProductQuery = AdminProductQuery(emptySet(), emptySet(), emptySet(), emptySet())
    }
}

private class CabinetFilterValues(
    val statuses: Set<ProductStatus>,
    val sellerIds: Set<UUID>,
    val categoryIds: Set<UUID>,
    val categorySlugs: Set<String>,
)

private object CabinetFilters {
    fun collect(filters: List<ProductFilterClause>, allowed: Set<String>): CabinetFilterValues {
        val seen = mutableSetOf<String>()
        val statuses = linkedSetOf<ProductStatus>()
        val sellerIds = linkedSetOf<UUID>()
        val categoryIds = linkedSetOf<UUID>()
        val categorySlugs = linkedSetOf<String>()
        for (filter in filters) {
            val field = filter.field.trim()
            if (field !in allowed) {
                throw InvalidCatalogQueryException("Unknown filter field")
            }
            if (filter.negated) {
                throw InvalidCatalogQueryException("Filter negation is not supported")
            }
            if (!seen.add(field)) {
                throw InvalidCatalogQueryException("Filter field is duplicated")
            }
            val raw = TextValues.trimToNull(filter.value)
                ?: throw InvalidCatalogQueryException("Filter value is invalid")
            when (field) {
                "status" -> statuses.addAll(parseStatuses(raw))
                "sellerId" -> sellerIds.addAll(parseUuids(raw))
                "categoryId" -> categoryIds.addAll(parseUuids(raw))
                "category" -> categorySlugs.addAll(parseTokens(raw))
            }
        }
        return CabinetFilterValues(statuses, sellerIds, categoryIds, categorySlugs)
    }

    private fun parseStatuses(raw: String): Set<ProductStatus> {
        val statuses = linkedSetOf<ProductStatus>()
        for (token in parseTokens(raw)) {
            val status = ProductStatus.entries.firstOrNull { entry -> entry.name == token }
                ?: throw InvalidCatalogQueryException("Filter value is invalid")
            statuses.add(status)
        }
        return statuses
    }

    private fun parseUuids(raw: String): Set<UUID> {
        val ids = linkedSetOf<UUID>()
        for (token in parseTokens(raw)) {
            try {
                ids.add(UUID.fromString(token))
            } catch (exception: IllegalArgumentException) {
                throw InvalidCatalogQueryException("Filter value is invalid")
            }
        }
        return ids
    }

    private fun parseTokens(raw: String): Set<String> {
        val tokens = raw.split(',').map { token -> token.trim() }
        if (tokens.isEmpty() || tokens.any { token -> token.isEmpty() }) {
            throw InvalidCatalogQueryException("Filter value is invalid")
        }
        return tokens.toCollection(linkedSetOf())
    }
}
