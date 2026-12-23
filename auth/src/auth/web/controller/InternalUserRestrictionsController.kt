package auth.web.controller

import auth.domain.service.UserRestrictionService
import auth.exception.UserNotFoundException
import auth.web.dto.error.ProblemResponse
import auth.web.dto.user.InternalUserRestrictionsResponse
import auth.web.dto.user.UserRestrictionResponse
import io.swagger.v3.oas.annotations.Hidden
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Служебная проверка активных ограничений пользователя для Catalog Service. */
@Hidden
@RestController
@RequestMapping("/internal/users", produces = [MediaType.APPLICATION_JSON_VALUE])
class InternalUserRestrictionsController(
    private val restrictionService: UserRestrictionService,
    @param:Value("\${auth.catalog.internal-token:}") private val token: String,
) {
    @GetMapping("/{userId}/restrictions")
    fun getRestrictions(
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
        @PathVariable userId: UUID,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return problem(HttpStatus.FORBIDDEN, "Forbidden", "Internal service token required", request)
        }
        val state = try {
            restrictionService.getState(userId)
        } catch (ex: UserNotFoundException) {
            return problem(HttpStatus.NOT_FOUND, "Not Found", ex.message ?: "Аккаунт не найден", request)
        }
        return ResponseEntity.ok(
            InternalUserRestrictionsResponse(
                userId = state.userId,
                status = state.status,
                restrictions = state.restrictions.map(UserRestrictionResponse::from),
            ),
        )
    }

    private fun problem(
        status: HttpStatus,
        title: String,
        detail: String,
        request: HttpServletRequest,
    ): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(status)
            .contentType(MediaType.parseMediaType("application/problem+json"))
            .body(
                ProblemResponse.builder()
                    .type("about:blank")
                    .title(title)
                    .status(status.value())
                    .detail(detail)
                    .instance(request.requestURI)
                    .timestamp(Instant.now())
                    .build(),
            )
}
