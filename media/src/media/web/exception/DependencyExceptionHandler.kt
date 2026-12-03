package media.web.exception

import jakarta.servlet.http.HttpServletRequest
import media.web.dto.ProblemResponse
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.http.*
import org.springframework.transaction.TransactionException
import org.springframework.web.bind.annotation.*

@RestControllerAdvice
class DependencyExceptionHandler {
    private val logger = LoggerFactory.getLogger(javaClass)
    @ExceptionHandler(DataAccessException::class, TransactionException::class)
    fun unavailable(exception: Exception, request: HttpServletRequest): ResponseEntity<ProblemResponse> {
        logger.error("Media database is unavailable", exception)
        return ResponseEntity.status(503).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
            ProblemResponse(title = "Service Unavailable", status = 503, detail = "Media database is temporarily unavailable", instance = request.requestURI),
        )
    }
}
