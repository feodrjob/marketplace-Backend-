package auth.web.controller

import auth.domain.repository.SellerDirectory
import auth.domain.repository.SellerOptionPage
import auth.web.dto.error.ProblemResponse
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.*
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.*
import java.time.Instant

@RestController
@RequestMapping("/api/v1/admin/sellers")
class AdminSellerController(private val directory: SellerDirectory) {
    @GetMapping
    fun search(@RequestParam parameters: MultiValueMap<String, String>): SellerOptionPage {
        if (parameters.any { it.key !in setOf("q", "page", "size") || it.value.size != 1 }) throw InvalidSellerQuery()
        fun number(key: String, default: Int): Int = if (!parameters.containsKey(key)) default
            else parameters.getFirst(key)?.toIntOrNull() ?: throw InvalidSellerQuery()
        val page = number("page", 0); val size = number("size", 20)
        if (page < 0 || size !in 1..100) throw InvalidSellerQuery()
        return directory.search(parameters.getFirst("q")?.trim() ?: "", page, size)
    }
}

class InvalidSellerQuery : RuntimeException()

@RestControllerAdvice(assignableTypes = [AdminSellerController::class])
class AdminSellerExceptionHandler {
    @ExceptionHandler(InvalidSellerQuery::class)
    fun invalid(request: HttpServletRequest) = problem(400, "Bad Request", "Invalid seller query", request)
    @ExceptionHandler(org.springframework.dao.DataAccessException::class)
    fun unavailable(request: HttpServletRequest) = problem(503, "Service Unavailable", "Seller directory unavailable", request)
    private fun problem(status: Int, title: String, detail: String, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ProblemResponse.builder()
            .type("about:blank").title(title).status(status).detail(detail).instance(request.requestURI).timestamp(Instant.now()).build())
}
