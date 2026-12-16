package catalog.web.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.Parameters
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import catalog.web.dto.error.ProblemResponse
import catalog.domain.model.*
import catalog.domain.service.ManagedProductReader
import catalog.web.dto.*
import catalog.web.mapper.*
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.*
import java.util.UUID

@Tag(name = "Managed products", description = "US-3.2-3.4: seller and admin inventory")
@SecurityRequirement(name = "bearerAuth")
@ApiResponses(
    ApiResponse(responseCode = "400", description = "Invalid request", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "401", description = "Access JWT required", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "403", description = "Access denied", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "503", description = "Dependency unavailable", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
)
@RestController
@RequestMapping("/api/v1", produces = ["application/json"])
class ManagedProductController(private val reader: ManagedProductReader, private val mapper: ManagedProductMapper) {
    @Parameters(
        Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0")),
        Parameter(name = "size", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
        Parameter(name = "f[status]", `in` = ParameterIn.QUERY, description = "ACTIVE,HIDDEN,ARCHIVED; OR within a field", schema = Schema(type = "string")),
        Parameter(name = "f[categoryId]", `in` = ParameterIn.QUERY, description = "Comma-separated values", schema = Schema(type = "string")),
        Parameter(name = "f[category]", `in` = ParameterIn.QUERY, description = "Comma-separated values", schema = Schema(type = "string")),
    )
    @Operation(summary = "List managed products", description = "createdAt DESC, id ASC; unknown and duplicate parameters return 400")
    @ApiResponse(responseCode = "200", description = "Own product page", content = [Content(mediaType = "application/json", schema = Schema(implementation = ManagedProductPageResponse::class))])
    @GetMapping("/seller/products")
    fun own(@AuthenticationPrincipal actor: CatalogActor, @Parameter(hidden = true) @RequestParam parameters: MultiValueMap<String, String>): ManagedProductPageResponse {
        val query = ManagedPageQuery.parse(parameters)
        return mapper.page(reader.ownPage(actor, SellerProductQuery.parse(query.filters), query.page, query.size), query)
    }

    @Parameters(
        Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0")),
        Parameter(name = "size", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
        Parameter(name = "f[status]", `in` = ParameterIn.QUERY, description = "ACTIVE,HIDDEN,ARCHIVED; OR within a field", schema = Schema(type = "string")),
        Parameter(name = "f[categoryId]", `in` = ParameterIn.QUERY, description = "Comma-separated values", schema = Schema(type = "string")),
        Parameter(name = "f[category]", `in` = ParameterIn.QUERY, description = "Comma-separated values", schema = Schema(type = "string")),
    )
    @Parameter(name = "f[sellerId]", `in` = ParameterIn.QUERY, description = "Comma-separated values", schema = Schema(type = "string"))
    @Operation(summary = "List managed products", description = "createdAt DESC, id ASC; unknown and duplicate parameters return 400")
    @ApiResponse(responseCode = "200", description = "Product page", content = [Content(mediaType = "application/json", schema = Schema(implementation = ManagedProductPageResponse::class))])
    @GetMapping("/admin/products")
    fun all(@AuthenticationPrincipal actor: CatalogActor, @Parameter(hidden = true) @RequestParam parameters: MultiValueMap<String, String>): ManagedProductPageResponse {
        val query = ManagedPageQuery.parse(parameters)
        return mapper.page(reader.allPage(actor, AdminProductQuery.parse(query.filters), query.page, query.size), query)
    }

    @ApiResponse(responseCode = "404", description = "Product not found", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "200", description = "Managed product", content = [Content(mediaType = "application/json", schema = Schema(implementation = ManagedProductResponse::class))])
    @GetMapping("/seller/products/{id}", "/admin/products/{id}")
    fun get(@AuthenticationPrincipal actor: CatalogActor, @PathVariable id: UUID): ManagedProductResponse =
        mapper.response(reader.get(actor, id))
}
