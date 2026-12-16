package catalog.web.controller

import catalog.common.enums.ProductStatus
import catalog.domain.model.CatalogActor
import catalog.domain.service.ProductCatalogService
import catalog.exception.InvalidCatalogQueryException
import catalog.web.dto.ManagedProductResponse
import catalog.web.dto.error.ProblemResponse
import catalog.web.mapper.ManagedProductMapper
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.*
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = ["application/json"])
@Tag(name = "Managed products")
@SecurityRequirement(name = "bearerAuth")
@ApiResponses(
    ApiResponse(responseCode = "400", description = "Invalid JSON, UUID or requested status", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "401", description = "Access JWT required", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "403", description = "Access denied", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "404", description = "Product not found", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "409", description = "Archived product or product referenced by orders", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "503", description = "Dependency unavailable; deletion is blocked", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
)
class ProductLifecycleController(private val service: ProductCatalogService, private val mapper: ManagedProductMapper) {
    @ApiResponse(responseCode = "200", description = "Product status", content = [Content(mediaType = "application/json", schema = Schema(implementation = ManagedProductResponse::class))])
    @PatchMapping("/seller/products/{id}/status", "/admin/products/{id}/status", consumes = ["application/json"])
    @Transactional
    @Operation(summary = "Switch ACTIVE and HIDDEN; ARCHIVED is terminal; zero stock cannot be ACTIVE; same status is idempotent")
    fun status(@AuthenticationPrincipal actor: CatalogActor, @PathVariable id: UUID, @RequestBody body: StatusRequest): ManagedProductResponse {
        val status = when (body.status) {
            "ACTIVE" -> ProductStatus.ACTIVE
            "HIDDEN" -> ProductStatus.HIDDEN
            else -> throw InvalidCatalogQueryException("Status must be ACTIVE or HIDDEN")
        }
        return mapper.response(service.changeStatus(actor, id, status))
    }

    @ApiResponse(responseCode = "200", description = "Updated stock", content = [Content(mediaType = "application/json", schema = Schema(implementation = ManagedProductResponse::class))])
    @ApiResponse(responseCode = "422", description = "Negative stock", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @PatchMapping("/seller/products/{id}/stock", "/admin/products/{id}/stock", consumes = ["application/json"])
    @Transactional
    @Operation(
        summary = "Set exact stock or apply delta adjustment",
        description = "Pass either stock (>= 0) or non-zero delta. Setting stock to 0 switches ACTIVE to HIDDEN; replenishing from 0 switches HIDDEN back to ACTIVE.",
    )
    fun stock(@AuthenticationPrincipal actor: CatalogActor, @PathVariable id: UUID, @RequestBody body: UpdateStockRequest): ManagedProductResponse =
        mapper.response(service.changeStock(actor, id, body.stock, body.delta))

    @DeleteMapping("/seller/products/{id}", "/admin/products/{id}")
    @Transactional
    @Operation(summary = "Delete an unordered product; archive an ordered product and return 409",
        description = "409 has only Problem Details; reload the product to read ARCHIVED. Commerce outage or malformed response returns 503 without changes.")
    @ApiResponse(responseCode = "204", description = "Physically deleted", content = [Content()])
    fun delete(@AuthenticationPrincipal actor: CatalogActor, @PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<*> {
        val result = service.remove(actor, id)
        if (result.removed) return ResponseEntity.noContent().build<Void>()
        // Return normally so the transaction commits ARCHIVED before the 409 response.
        return ResponseEntity.status(409).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
            ProblemResponse("about:blank", "Conflict", 409, result.conflict ?: "Product archived", request.requestURI, Instant.now()))
    }

    data class StatusRequest(@field:Schema(allowableValues = ["ACTIVE", "HIDDEN"], requiredMode = Schema.RequiredMode.REQUIRED) val status: String? = null)

    data class UpdateStockRequest(
        @field:Schema(minimum = "0", description = "Exact stock quantity") val stock: Int? = null,
        @field:Schema(description = "Relative adjustment delta (non-zero)") val delta: Int? = null,
    )
}
