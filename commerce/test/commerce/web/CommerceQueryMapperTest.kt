package commerce.web

import commerce.common.enums.BonusOperationType
import commerce.common.enums.OrderStatus
import commerce.domain.model.OrderSort
import commerce.exception.InvalidCommerceQueryException
import commerce.web.mapper.CommerceQueryMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import java.time.Instant
import java.util.UUID

class CommerceQueryMapperTest {
    private val mapper = CommerceQueryMapper()

    @Test
    fun parsesValidQueriesAndRejectsUnknownOrDuplicateParams() {
        val sellerId = UUID.randomUUID()
        val req = MockHttpServletRequest().apply {
            addParameter("f[sellerId]", sellerId.toString())
            addParameter("f[status]", "PAID,COMPLETED")
            addParameter("f[createdAt]", "2026-11-01T00:00:00Z,2026-11-30T23:59:59Z")
            addParameter("sort", "totalAmount,asc")
            addParameter("page", "1")
            addParameter("size", "15")
        }
        val adminQuery = mapper.adminOrderQuery(req)
        assertEquals(setOf(sellerId), adminQuery.sellerIds)
        assertEquals(setOf(OrderStatus.PAID, OrderStatus.COMPLETED), adminQuery.statuses)
        assertEquals(Instant.parse("2026-11-01T00:00:00Z"), adminQuery.createdFrom)
        assertEquals(Instant.parse("2026-11-30T23:59:59Z"), adminQuery.createdTo)
        assertEquals(OrderSort.TOTAL_AMOUNT_ASC, adminQuery.sort)
        assertEquals(1, adminQuery.page)
        assertEquals(15, adminQuery.size)

        val txReq = MockHttpServletRequest().apply {
            addParameter("f[operationType]", "SELF_TOPUP,ORDER_PAYMENT")
        }
        assertEquals(setOf(BonusOperationType.SELF_TOPUP, BonusOperationType.ORDER_PAYMENT), mapper.bonusTransactionQuery(txReq).operationTypes)

        val invertedRange = MockHttpServletRequest().apply {
            addParameter("f[createdAt]", "2026-12-01T00:00:00Z,2026-11-01T00:00:00Z")
        }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(invertedRange) }

        val duplicate = MockHttpServletRequest().apply {
            addParameter("page", "0")
            addParameter("page", "1")
        }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.buyerOrderQuery(duplicate) }

        val unknown = MockHttpServletRequest().apply { addParameter("foo", "bar") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.sellerOrderQuery(unknown) }
    }

    @Test
    fun validatesIdempotencyKeyHeader() {
        val key = UUID.randomUUID().toString()
        assertEquals(key, mapper.requireIdempotencyKey(" $key "))
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.requireIdempotencyKey(null) }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.requireIdempotencyKey("not-a-uuid") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.requireIdempotencyKey("  ") }
    }

    @Test
    fun coversRemainingSortPageAndFilterBranches() {
        val defaults = mapper.buyerOrderQuery(MockHttpServletRequest())
        assertEquals(OrderSort.CREATED_AT_DESC, defaults.sort)
        assertEquals(0, defaults.page)
        assertEquals(20, defaults.size)

        val createdAsc = MockHttpServletRequest().apply { addParameter("sort", "createdAt,asc") }
        assertEquals(OrderSort.CREATED_AT_ASC, mapper.buyerOrderQuery(createdAsc).sort)
        val amountDesc = MockHttpServletRequest().apply { addParameter("sort", "totalAmount,desc") }
        assertEquals(OrderSort.TOTAL_AMOUNT_DESC, mapper.adminOrderQuery(amountDesc).sort)
        val sellerAmount = MockHttpServletRequest().apply { addParameter("sort", "totalAmount,desc") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.sellerOrderQuery(sellerAmount) }
        val badSort = MockHttpServletRequest().apply { addParameter("sort", "price,asc") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.buyerOrderQuery(badSort) }

        val badPage = MockHttpServletRequest().apply { addParameter("page", "-1") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.buyerOrderQuery(badPage) }
        val badSize = MockHttpServletRequest().apply { addParameter("size", "101") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.sellerOrderQuery(badSize) }
        val badStatus = MockHttpServletRequest().apply { addParameter("f[status]", "PAID,") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.buyerOrderQuery(badStatus) }
        val unknownStatus = MockHttpServletRequest().apply { addParameter("f[status]", "SHIPPED") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(unknownStatus) }
        val badUuid = MockHttpServletRequest().apply { addParameter("f[sellerId]", "nope") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(badUuid) }
        val emptyUuid = MockHttpServletRequest().apply { addParameter("f[buyerId]", ",") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(emptyUuid) }
        val badRange = MockHttpServletRequest().apply { addParameter("f[createdAt]", "2026-01-01T00:00:00Z") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(badRange) }
        val emptyRange = MockHttpServletRequest().apply { addParameter("f[createdAt]", ",") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(emptyRange) }
        val badInstant = MockHttpServletRequest().apply { addParameter("f[createdAt]", "yesterday,") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.adminOrderQuery(badInstant) }
        val openStart = MockHttpServletRequest().apply { addParameter("f[createdAt]", ",2026-12-01T00:00:00Z") }
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), mapper.adminOrderQuery(openStart).createdTo)
        val openEnd = MockHttpServletRequest().apply { addParameter("f[createdAt]", "2026-12-01T00:00:00Z,") }
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), mapper.adminOrderQuery(openEnd).createdFrom)
        val emptyOp = MockHttpServletRequest().apply { addParameter("f[operationType]", "") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.bonusTransactionQuery(emptyOp) }
        val badOp = MockHttpServletRequest().apply { addParameter("f[operationType]", "CASH") }
        assertThrows(InvalidCommerceQueryException::class.java) { mapper.bonusTransactionQuery(badOp) }
    }
}
