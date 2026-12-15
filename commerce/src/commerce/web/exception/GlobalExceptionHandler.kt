package commerce.web.exception

import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.CommerceDependencyException
import commerce.exception.FieldValidationException
import commerce.exception.InvalidCommerceQueryException
import commerce.exception.ResourceNotFoundException
import commerce.exception.ValidationBusinessException
import commerce.web.dto.error.ProblemResponse
import commerce.web.dto.error.ValidationProblemResponse
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.client.RestClientException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import java.time.Instant

@RestControllerAdvice
class GlobalExceptionHandler {
    private val logger = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(
        InvalidCommerceQueryException::class,
        MethodArgumentTypeMismatchException::class,
        HttpMessageNotReadableException::class,
        MissingRequestHeaderException::class,
        MissingServletRequestParameterException::class,
    )
    fun handleBadRequest(exception: Exception, request: HttpServletRequest): ResponseEntity<ProblemResponse> {
        val detail = when (exception) {
            is InvalidCommerceQueryException -> exception.message ?: "Invalid request parameter"
            is MissingRequestHeaderException -> "Required header '${exception.headerName}' is missing"
            else -> "Invalid path, query, header, or JSON body"
        }
        return problem(HttpStatus.BAD_REQUEST, detail, request)
    }

    @ExceptionHandler(CommerceAccessDeniedException::class)
    fun handleForbidden(exception: CommerceAccessDeniedException, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.FORBIDDEN, exception.message ?: "Access denied", request)

    @ExceptionHandler(ResourceNotFoundException::class)
    fun handleNotFound(exception: ResourceNotFoundException, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.NOT_FOUND, exception.message ?: "Resource not found", request)

    @ExceptionHandler(BusinessConflictException::class)
    fun handleConflict(exception: BusinessConflictException, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.CONFLICT, exception.message ?: "Business conflict", request)

    @ExceptionHandler(FieldValidationException::class)
    fun handleFieldValidation(exception: FieldValidationException, request: HttpServletRequest): ResponseEntity<ValidationProblemResponse> {
        val body = ValidationProblemResponse(
            detail = exception.message ?: "Validation failed",
            details = exception.details,
            instance = request.requestURI,
            timestamp = Instant.now(),
        )
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(body)
    }

    @ExceptionHandler(ValidationBusinessException::class)
    fun handleValidationBusiness(exception: ValidationBusinessException, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.UNPROCESSABLE_CONTENT, exception.message ?: "Unprocessable entity", request)

    @ExceptionHandler(DataAccessException::class, RestClientException::class, CommerceDependencyException::class)
    fun handleUnavailable(exception: Exception, request: HttpServletRequest): ResponseEntity<ProblemResponse> {
        logger.error("Commerce dependency is unavailable", exception)
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Commerce dependency is temporarily unavailable", request)
    }

    private fun problem(status: HttpStatus, detail: String, request: HttpServletRequest): ResponseEntity<ProblemResponse> {
        val body = ProblemResponse(
            type = "about:blank",
            title = status.reasonPhrase,
            status = status.value(),
            detail = detail,
            instance = request.requestURI,
            timestamp = Instant.now(),
        )
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body)
    }
}
