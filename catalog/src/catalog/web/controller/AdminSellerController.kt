package catalog.web.controller

import catalog.exception.InvalidCatalogQueryException
import catalog.exception.CatalogDependencyException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.Parameters
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.media.*
import io.swagger.v3.oas.annotations.responses.*
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import catalog.web.dto.error.ProblemResponse
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.*
import org.springframework.web.client.RestClient
import java.util.UUID

internal data class SellerDirectoryParams(val query: String, val page: Int, val size: Int)

internal fun parseSellerDirectoryParams(parameters: MultiValueMap<String, String>): SellerDirectoryParams {
    if (parameters.any { it.key !in setOf("q", "page", "size") || it.value.size != 1 }) {
        throw InvalidCatalogQueryException("Invalid seller query")
    }
    fun number(key: String, default: Int): Int = if (!parameters.containsKey(key)) default
    else parameters.getFirst(key)?.toIntOrNull() ?: throw InvalidCatalogQueryException("Invalid $key")
    val page = number("page", 0)
    val size = number("size", 20)
    if (page < 0 || size !in 1..100) throw InvalidCatalogQueryException("Invalid page or size")
    return SellerDirectoryParams(parameters.getFirst("q")?.trim() ?: "", page, size)
}

@RestController
@RequestMapping("/api/v1/admin/sellers", produces = ["application/json"])
@SecurityRequirement(name = "bearerAuth")
class AdminSellerController(@param:Qualifier("authRestClient") private val auth: RestClient) {
    @GetMapping
    @Operation(summary = "Find a seller for admin product creation", description = "Literal substring of company/email; order by company name then sellerId. sellerId is auth.users.id.")
    @Parameters(
        Parameter(name = "q", `in` = ParameterIn.QUERY, schema = Schema(type = "string")),
        Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0")),
        Parameter(name = "size", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Seller options", content = [Content(mediaType = "application/json", schema = Schema(implementation = SellerOptionPageResponse::class))]),
        ApiResponse(responseCode = "400", description = "Invalid query", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "401", description = "Access JWT required", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "403", description = "Admin required", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "503", description = "Auth unavailable", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun search(
        @Parameter(hidden = true) @RequestParam parameters: MultiValueMap<String, String>,
        @Parameter(hidden = true) @RequestHeader("Authorization") bearer: String,
    ): SellerOptionPageResponse {
        val parsed = parseSellerDirectoryParams(parameters)
        return auth.get().uri { builder ->
            builder.path("/api/v1/admin/sellers")
                .queryParam("q", "{q}").queryParam("page", parsed.page).queryParam("size", parsed.size)
                .build(parsed.query)
        }
            .header("Authorization", bearer).retrieve().body(SellerOptionPageResponse::class.java)
            ?: throw CatalogDependencyException("Empty Auth directory response")
    }
}

data class SellerOptionResponse(val sellerId: UUID, val companyName: String, val email: String?)
data class SellerOptionPageResponse(val items: List<SellerOptionResponse>, val page: Int, val size: Int, val total: Long)
