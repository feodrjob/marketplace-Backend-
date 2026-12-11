package media.web.exception

import jakarta.servlet.http.HttpServletRequest
import media.exception.MediaError
import media.exception.MediaException
import media.web.dto.ProblemResponse
import org.springframework.http.*
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.*
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

@RestControllerAdvice
class GlobalExceptionHandler {
    @ExceptionHandler(MediaException::class)
    fun handleMedia(exception: MediaException, request: HttpServletRequest): ResponseEntity<ProblemResponse> {
        val status = when (exception.error) {
            MediaError.INVALID_REQUEST -> HttpStatus.BAD_REQUEST
            MediaError.FORBIDDEN -> HttpStatus.FORBIDDEN
            MediaError.NOT_FOUND -> HttpStatus.NOT_FOUND
            MediaError.IN_USE -> HttpStatus.CONFLICT
            MediaError.TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE
            MediaError.UNSUPPORTED_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE
            MediaError.UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE
        }
        return problem(status, exception.message ?: status.reasonPhrase, request)
    }

    @ExceptionHandler(MethodArgumentNotValidException::class, MethodArgumentTypeMismatchException::class, HttpMessageNotReadableException::class)
    fun handleBadRequest(exception: Exception, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.BAD_REQUEST, "Invalid request body or mediaId", request)

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException::class)
    fun handleContentType(request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Use application/json to initiate an upload", request)

    @ExceptionHandler(org.springframework.dao.DataAccessException::class)
    fun handleDatabase(request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        problem(HttpStatus.SERVICE_UNAVAILABLE, "Media database is temporarily unavailable", request)

    private fun problem(status: HttpStatus, detail: String, request: HttpServletRequest) =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
            ProblemResponse(title = status.reasonPhrase, status = status.value(), detail = detail, instance = request.requestURI),
        )
}
