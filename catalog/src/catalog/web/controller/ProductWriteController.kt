package catalog.web.controller

import catalog.domain.model.CatalogActor
import catalog.domain.service.ProductCatalogService
import catalog.exception.InvalidProductCommandException
import catalog.web.dto.error.ProblemResponse
import catalog.web.dto.*
import catalog.web.mapper.ManagedProductMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import java.net.URI
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = ["application/json"])
@Tag(name = "Managed products")
@SecurityRequirement(name = "bearerAuth")
@ApiResponses(
    ApiResponse(responseCode = "400", description = "Malformed JSON or UUID", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "401", description = "Access JWT required", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "403", description = "Access denied", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "422", description = "Invalid product fields", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "503", description = "Dependency unavailable", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
)
class ProductWriteController(private val service: ProductCatalogService, private val mapper: ManagedProductMapper) {
    @PostMapping("/seller/products", "/admin/products", consumes = ["application/json"])
    @Transactional
    @Operation(summary = "Create an ACTIVE product; price is an integer number of bonuses")
    @ApiResponse(responseCode = "201", description = "Created; Location points to the managed product", content = [Content(schema = Schema(implementation = ManagedProductResponse::class))])
    fun create(@AuthenticationPrincipal actor: CatalogActor, @RequestBody body: SaveProductRequest, request: HttpServletRequest): ResponseEntity<ManagedProductResponse> {
        if (!actor.isAdmin() && body.sellerId != null) throw InvalidProductCommandException("sellerId must not be supplied by seller")
        val product = service.create(actor, body.draft(), body.sellerId)
        return ResponseEntity.created(URI.create(request.requestURI + "/" + product.id)).body(mapper.response(product))
    }

    @ApiResponse(responseCode = "200", description = "Updated product", content = [Content(mediaType = "application/json", schema = Schema(implementation = ManagedProductResponse::class))])
    @PutMapping("/seller/products/{id}", "/admin/products/{id}", consumes = ["application/json"])
    @Transactional
    @Operation(summary = "Fully replace product fields; owner and status remain unchanged")
    @ApiResponse(responseCode = "404", description = "Product not found", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun update(@AuthenticationPrincipal actor: CatalogActor, @PathVariable id: UUID, @RequestBody body: SaveProductRequest): ManagedProductResponse {
        if (body.sellerId != null) throw InvalidProductCommandException("sellerId cannot be changed")
        return mapper.response(service.update(actor, id, body.draft()))
    }
}
