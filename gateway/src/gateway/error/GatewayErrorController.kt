package gateway.error

import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.webmvc.error.ErrorController
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
class GatewayErrorController : ErrorController {

    @RequestMapping("/error")
    fun handleError(request: HttpServletRequest): ResponseEntity<Map<String, Any>> {
        val statusCode = (request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as? Int)
            ?: HttpStatus.INTERNAL_SERVER_ERROR.value()
        val exception = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) as? Throwable
        val path = (request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) as? String)
            ?: request.requestURI

        val resolvedStatus = resolveStatus(statusCode, exception)
        val detail = when (resolvedStatus) {
            HttpStatus.NOT_FOUND -> "No gateway route matched the requested path"
            HttpStatus.BAD_GATEWAY -> "Upstream service is unavailable"
            HttpStatus.GATEWAY_TIMEOUT -> "Upstream service timed out"
            else -> resolvedStatus.reasonPhrase
        }

        val body = linkedMapOf<String, Any>(
            "type" to "about:blank",
            "title" to resolvedStatus.reasonPhrase,
            "status" to resolvedStatus.value(),
            "detail" to detail,
            "instance" to path,
            "timestamp" to Instant.now().toString(),
        )

        return ResponseEntity
            .status(resolvedStatus)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(body)
    }

    private fun resolveStatus(statusCode: Int, exception: Throwable?): HttpStatus {
        val root = rootCause(exception)
        return when {
            root is java.net.SocketTimeoutException || root is java.net.http.HttpTimeoutException ->
                HttpStatus.GATEWAY_TIMEOUT
            root is java.net.ConnectException || root is java.io.IOException ->
                HttpStatus.BAD_GATEWAY
            else -> HttpStatus.resolve(statusCode) ?: HttpStatus.INTERNAL_SERVER_ERROR
        }
    }

    private fun rootCause(throwable: Throwable?): Throwable? {
        var current = throwable
        while (current?.cause != null && current.cause !== current) {
            current = current.cause
        }
        return current
    }
}
