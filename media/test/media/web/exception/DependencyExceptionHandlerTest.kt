package media.web.exception

import media.web.dto.MediaBatchRequest
import media.web.dto.MediaBatchResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.dao.DataRetrievalFailureException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.transaction.TransactionSystemException
import java.util.UUID

class DependencyExceptionHandlerTest {
    @Test
    @DisplayName("Сбой базы и транзакции Media отдаёт 503")
    fun mapsDatabaseAndTransactionFailures() {
        val handler = DependencyExceptionHandler()
        val request = MockHttpServletRequest("GET", "/api/v1/media")
        assertEquals(503, handler.unavailable(DataRetrievalFailureException("db"), request).statusCode.value())
        assertEquals(503, handler.unavailable(TransactionSystemException("tx"), request).statusCode.value())
        MediaBatchRequest(listOf(UUID.randomUUID()))
        MediaBatchResponse(emptyList())
    }
}
