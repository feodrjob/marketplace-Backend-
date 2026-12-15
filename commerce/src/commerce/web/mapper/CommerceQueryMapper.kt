package commerce.web.mapper

import commerce.common.enums.BonusOperationType
import commerce.common.enums.OrderStatus
import commerce.domain.model.AdminOrderQuery
import commerce.domain.model.BonusTransactionQuery
import commerce.domain.model.BuyerOrderQuery
import commerce.domain.model.OrderSort
import commerce.domain.model.SellerOrderQuery
import commerce.exception.InvalidCommerceQueryException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

@Component
class CommerceQueryMapper {
    fun requireIdempotencyKey(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            throw InvalidCommerceQueryException("Header Idempotency-Key is required")
        }
        return try {
            UUID.fromString(trimmed).toString()
        } catch (ex: IllegalArgumentException) {
            throw InvalidCommerceQueryException("Invalid Idempotency-Key UUID")
        }
    }

    fun bonusTransactionQuery(request: HttpServletRequest): BonusTransactionQuery {
        val params = singleParams(request, setOf("page", "size", "f[operationType]"))
        val (page, size) = parsePageSize(params)
        val types = parseEnumSet(params["f[operationType]"], BonusOperationType::valueOf, "f[operationType]")
        return BonusTransactionQuery(operationTypes = types, page = page, size = size)
    }

    fun buyerOrderQuery(request: HttpServletRequest): BuyerOrderQuery {
        val params = singleParams(request, setOf("q", "f[status]", "sort", "page", "size"))
        val (page, size) = parsePageSize(params)
        val statuses = parseEnumSet(params["f[status]"], OrderStatus::valueOf, "f[status]")
        val sort = parseOrderSort(params["sort"], allowAmount = true)
        return BuyerOrderQuery(q = params["q"], statuses = statuses, sort = sort, page = page, size = size)
    }

    fun sellerOrderQuery(request: HttpServletRequest): SellerOrderQuery {
        val params = singleParams(request, setOf("f[status]", "sort", "page", "size"))
        val (page, size) = parsePageSize(params)
        val statuses = parseEnumSet(params["f[status]"], OrderStatus::valueOf, "f[status]")
        val sort = parseOrderSort(params["sort"], allowAmount = false)
        return SellerOrderQuery(statuses = statuses, sort = sort, page = page, size = size)
    }

    fun adminOrderQuery(request: HttpServletRequest): AdminOrderQuery {
        val params = singleParams(request, setOf("f[sellerId]", "f[buyerId]", "f[status]", "f[createdAt]", "sort", "page", "size"))
        val (page, size) = parsePageSize(params)
        val sellerIds = parseUuidSet(params["f[sellerId]"], "f[sellerId]")
        val buyerIds = parseUuidSet(params["f[buyerId]"], "f[buyerId]")
        val statuses = parseEnumSet(params["f[status]"], OrderStatus::valueOf, "f[status]")
        val (from, to) = parseDateRange(params["f[createdAt]"])
        val sort = parseOrderSort(params["sort"], allowAmount = true)
        return AdminOrderQuery(
            sellerIds = sellerIds,
            buyerIds = buyerIds,
            statuses = statuses,
            createdFrom = from,
            createdTo = to,
            sort = sort,
            page = page,
            size = size,
        )
    }

    private fun singleParams(request: HttpServletRequest, allowed: Set<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((name, values) in request.parameterMap) {
            if (name !in allowed) {
                throw InvalidCommerceQueryException("Unknown query parameter: $name")
            }
            if (values.size != 1) {
                throw InvalidCommerceQueryException("Duplicate query parameter: $name")
            }
            result[name] = values[0]
        }
        return result
    }

    private fun parsePageSize(params: Map<String, String>): Pair<Int, Int> {
        val page = params["page"]?.let { raw ->
            raw.toIntOrNull()?.takeIf { it >= 0 } ?: throw InvalidCommerceQueryException("Invalid page parameter")
        } ?: 0
        val size = params["size"]?.let { raw ->
            raw.toIntOrNull()?.takeIf { it in 1..100 } ?: throw InvalidCommerceQueryException("Invalid size parameter")
        } ?: 20
        return page to size
    }

    private fun parseOrderSort(raw: String?, allowAmount: Boolean): OrderSort {
        if (raw == null) return OrderSort.CREATED_AT_DESC
        return when (raw) {
            "createdAt,desc" -> OrderSort.CREATED_AT_DESC
            "createdAt,asc" -> OrderSort.CREATED_AT_ASC
            "totalAmount,desc" -> if (allowAmount) OrderSort.TOTAL_AMOUNT_DESC else throw InvalidCommerceQueryException("Unsupported sort: $raw")
            "totalAmount,asc" -> if (allowAmount) OrderSort.TOTAL_AMOUNT_ASC else throw InvalidCommerceQueryException("Unsupported sort: $raw")
            else -> throw InvalidCommerceQueryException("Invalid sort parameter: $raw")
        }
    }

    private fun <E : Enum<E>> parseEnumSet(raw: String?, parser: (String) -> E, field: String): Set<E> {
        if (raw == null) return emptySet()
        val parts = raw.split(',').map { it.trim() }
        if (parts.isEmpty() || parts.any { it.isEmpty() }) {
            throw InvalidCommerceQueryException("Invalid $field parameter")
        }
        return parts.mapTo(LinkedHashSet()) { token ->
            try {
                parser(token)
            } catch (_: IllegalArgumentException) {
                throw InvalidCommerceQueryException("Invalid value '$token' for $field")
            }
        }
    }

    private fun parseUuidSet(raw: String?, field: String): Set<UUID> {
        if (raw == null) return emptySet()
        val parts = raw.split(',').map { it.trim() }
        if (parts.isEmpty() || parts.any { it.isEmpty() }) {
            throw InvalidCommerceQueryException("Invalid $field parameter")
        }
        return parts.mapTo(LinkedHashSet()) { token ->
            try {
                UUID.fromString(token)
            } catch (_: IllegalArgumentException) {
                throw InvalidCommerceQueryException("Invalid UUID '$token' for $field")
            }
        }
    }

    private fun parseDateRange(raw: String?): Pair<Instant?, Instant?> {
        if (raw == null) return null to null
        val parts = raw.split(',')
        if (parts.size != 2) {
            throw InvalidCommerceQueryException("f[createdAt] must be <from>,<to>")
        }
        val from = parseOptionalInstant(parts[0].trim())
        val to = parseOptionalInstant(parts[1].trim())
        if (from == null && to == null) {
            throw InvalidCommerceQueryException("f[createdAt] must contain at least one bound")
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw InvalidCommerceQueryException("f[createdAt] start must not be after end")
        }
        return from to to
    }

    private fun parseOptionalInstant(raw: String): Instant? {
        if (raw.isEmpty()) return null
        return try {
            Instant.parse(raw)
        } catch (_: DateTimeParseException) {
            throw InvalidCommerceQueryException("Invalid ISO-8601 timestamp: $raw")
        }
    }
}
