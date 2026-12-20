package auth.web.controller

import auth.domain.repository.SellerDirectory
import auth.domain.repository.SellerOptionPage
import auth.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.*
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.*
import java.time.Instant

data class SellerDirectoryQuery(val query: String, val page: Int, val size: Int)

fun parseSellerDirectoryQuery(parameters: MultiValueMap<String, String>): SellerDirectoryQuery {
    if (parameters.any { it.key !in setOf("q", "page", "size") || it.value.size != 1 }) throw InvalidSellerQuery()
    fun number(key: String, default: Int): Int = if (!parameters.containsKey(key)) default
        else parameters.getFirst(key)?.toIntOrNull() ?: throw InvalidSellerQuery()
    val page = number("page", 0)
    val size = number("size", 20)
    if (page < 0 || size !in 1..100) throw InvalidSellerQuery()
    return SellerDirectoryQuery(parameters.getFirst("q")?.trim() ?: "", page, size)
}

@RestController
@RequestMapping("/api/v1/admin/sellers")
class AdminSellerController(private val directory: SellerDirectory) {
    @GetMapping
    @Operation(operationId = "searchAdminSellers", summary = "Поиск продавцов по названию магазина или email",
        security = [SecurityRequirement(name = "bearerAuth")], parameters = [
            Parameter(name = "q", `in` = ParameterIn.QUERY, schema = Schema(type = "string")),
            Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0")),
            Parameter(name = "size", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
        ])
    @ApiResponse(responseCode = "200", description = "Страница продавцов",
        content = [Content(mediaType = "application/json", schema = Schema(implementation = SellerOptionPage::class))])
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "401", description = "Требуется access JWT",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "403", description = "Требуется роль ADMIN", content = [Content()])
    @ApiResponse(responseCode = "503", description = "Справочник недоступен",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun search(@Parameter(hidden = true) @RequestParam parameters: MultiValueMap<String, String>): SellerOptionPage {
        val parsed = parseSellerDirectoryQuery(parameters)
        return directory.search(parsed.query, parsed.page, parsed.size)
    }
}

class InvalidSellerQuery : RuntimeException()

@RestControllerAdvice(assignableTypes = [AdminSellerController::class, SellerShopController::class])
class AdminSellerExceptionHandler {
    @ExceptionHandler(InvalidSellerQuery::class)
    fun invalid(request: HttpServletRequest) = problem(400, "Bad Request", "Invalid seller query", request)
    @ExceptionHandler(org.springframework.dao.DataAccessException::class)
    fun unavailable(request: HttpServletRequest) = problem(503, "Service Unavailable", "Seller directory unavailable", request)
    private fun problem(status: Int, title: String, detail: String, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ProblemResponse.builder()
            .type("about:blank").title(title).status(status).detail(detail).instance(request.requestURI).timestamp(Instant.now()).build())
}
