package auth.web.controller

import auth.common.enums.AccountStatus
import auth.common.enums.Role
import auth.common.enums.ThemePreference
import auth.common.enums.UserRestrictionType
import auth.domain.model.TokenClaims
import auth.domain.service.UserRestrictionService
import auth.exception.ValidationException
import auth.web.dto.error.ProblemResponse
import auth.web.dto.user.AdminUserPageResponse
import auth.web.dto.user.ApplyRestrictionRequest
import auth.web.dto.user.UserProfileResponse
import auth.web.dto.user.UserRestrictionResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.util.UUID

@Tag(name = "Admin", description = "Управление пользователями, банами и ограничениями (ROLE_ADMIN)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/admin/users", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminUserController(
    private val jdbc: JdbcTemplate,
    private val restrictionService: UserRestrictionService,
) {
    @GetMapping
    @Operation(operationId = "listAdminUsers", summary = "Список и поиск аккаунтов для админ-панели (MAR-102)")
    fun listUsers(
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) role: Role?,
        @RequestParam(required = false) status: AccountStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): AdminUserPageResponse {
        if (page < 0 || size !in 1..100) {
            throw ValidationException("page", "page must be >= 0 and size must be between 1 and 100")
        }
        val query = q?.trim().orEmpty()
        val params = mutableListOf<Any>()
        val conditions = mutableListOf("1 = 1")
        if (query.isNotEmpty()) {
            conditions.add(
                "(position(lower(?) in lower(u.email)) > 0 " +
                    "OR position(lower(?) in lower(coalesce(b.full_name, ''))) > 0 " +
                    "OR position(lower(?) in lower(coalesce(s.company_name, ''))) > 0)",
            )
            params.add(query)
            params.add(query)
            params.add(query)
        }
        if (role != null) {
            conditions.add("u.role = CAST(? AS auth.user_role)")
            params.add(role.name)
        }
        if (status == AccountStatus.BANNED) {
            conditions.add(
                "EXISTS (SELECT 1 FROM auth.user_restrictions r " +
                    "WHERE r.user_id = u.id AND r.type = 'LOGIN' AND (r.expires_at IS NULL OR r.expires_at > CURRENT_TIMESTAMP))",
            )
        } else if (status == AccountStatus.ACTIVE) {
            conditions.add(
                "NOT EXISTS (SELECT 1 FROM auth.user_restrictions r " +
                    "WHERE r.user_id = u.id AND r.type = 'LOGIN' AND (r.expires_at IS NULL OR r.expires_at > CURRENT_TIMESTAMP))",
            )
        }

        val fromAndWhere = """
            FROM auth.users u
            LEFT JOIN auth.buyer_profiles b ON b.user_id = u.id
            LEFT JOIN auth.seller_profiles s ON s.user_id = u.id
            WHERE ${conditions.joinToString(" AND ")}
        """.trimIndent()

        val total = jdbc.queryForObject("SELECT count(*) $fromAndWhere", Long::class.java, *params.toTypedArray()) ?: 0L
        val selectParams = params.toMutableList().apply {
            add(size)
            add(page.toLong() * size)
        }
        val rows = jdbc.query(
            """
            SELECT u.id, u.email, u.role::text AS role_text, u.department, u.theme, u.created_at, u.updated_at,
                   b.full_name, b.phone,
                   s.company_name, s.inn, s.description
            $fromAndWhere
            ORDER BY u.created_at DESC, u.id ASC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ ->
                UserProfileResponse.builder()
                    .id(rs.getObject("id", UUID::class.java))
                    .email(rs.getString("email"))
                    .role(Role.valueOf(rs.getString("role_text")))
                    .fullName(rs.getString("full_name"))
                    .phone(rs.getString("phone"))
                    .companyName(rs.getString("company_name"))
                    .inn(rs.getString("inn"))
                    .description(rs.getString("description"))
                    .department(rs.getString("department"))
                    .theme(rs.getString("theme")?.let { ThemePreference.valueOf(it) } ?: ThemePreference.SYSTEM)
                    .createdAt(rs.getTimestamp("created_at").toInstant())
                    .updatedAt(rs.getTimestamp("updated_at").toInstant())
                    .build()
            },
            *selectParams.toTypedArray(),
        )
        val states = restrictionService.getStatesByUserIds(rows.map { it.id })
        rows.forEach { profile ->
            val state = states[profile.id]
            if (state != null) {
                profile.status = state.status
                profile.restrictions = state.restrictions.map(UserRestrictionResponse::from)
            }
        }
        return AdminUserPageResponse(items = rows, page = page, size = size, total = total)
    }

    @GetMapping("/{userId}")
    @Operation(operationId = "getAdminUser", summary = "Получить карточку пользователя и его активные ограничения")
    fun getUser(@PathVariable userId: UUID, request: HttpServletRequest): ResponseEntity<*> {
        val state = try {
            restrictionService.getState(userId)
        } catch (ex: auth.exception.UserNotFoundException) {
            return notFound(request, ex.message ?: "Аккаунт не найден")
        }
        val rows = jdbc.query(
            """
            SELECT u.id, u.email, u.role::text AS role_text, u.department, u.theme, u.created_at, u.updated_at,
                   b.full_name, b.phone,
                   s.company_name, s.inn, s.description
            FROM auth.users u
            LEFT JOIN auth.buyer_profiles b ON b.user_id = u.id
            LEFT JOIN auth.seller_profiles s ON s.user_id = u.id
            WHERE u.id = ?
            """.trimIndent(),
            { rs, _ ->
                UserProfileResponse.builder()
                    .id(rs.getObject("id", UUID::class.java))
                    .email(rs.getString("email"))
                    .role(Role.valueOf(rs.getString("role_text")))
                    .fullName(rs.getString("full_name"))
                    .phone(rs.getString("phone"))
                    .companyName(rs.getString("company_name"))
                    .inn(rs.getString("inn"))
                    .description(rs.getString("description"))
                    .department(rs.getString("department"))
                    .theme(rs.getString("theme")?.let { ThemePreference.valueOf(it) } ?: ThemePreference.SYSTEM)
                    .status(state.status)
                    .restrictions(state.restrictions.map(UserRestrictionResponse::from))
                    .createdAt(rs.getTimestamp("created_at").toInstant())
                    .updatedAt(rs.getTimestamp("updated_at").toInstant())
                    .build()
            },
            userId,
        )
        return rows.firstOrNull()?.let { ResponseEntity.ok(it) } ?: notFound(request, "Аккаунт не найден")
    }

    @PostMapping("/{userId}/restrictions", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(operationId = "applyUserRestriction", summary = "Забанить пользователя или запретить оставлять отзывы")
    fun applyRestriction(
        @PathVariable userId: UUID,
        @RequestBody body: ApplyRestrictionRequest,
        @AuthenticationPrincipal admin: TokenClaims?,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val type = body.type ?: throw ValidationException("type", "Тип ограничения обязателен (LOGIN или REVIEWS)")
        val reason = body.reason ?: throw ValidationException("reason", "Причина ограничения обязательна")
        val saved = try {
            restrictionService.applyRestriction(userId, type, reason, body.expiresAt, admin?.userId)
        } catch (ex: auth.exception.UserNotFoundException) {
            return notFound(request, ex.message ?: "Аккаунт не найден")
        }
        return ResponseEntity.ok(UserRestrictionResponse.from(saved))
    }

    @DeleteMapping("/{userId}/restrictions/{type}")
    @Operation(operationId = "removeUserRestriction", summary = "Снять ограничение с пользователя (разбан)")
    fun removeRestriction(
        @PathVariable userId: UUID,
        @PathVariable type: UserRestrictionType,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        try {
            restrictionService.removeRestriction(userId, type)
        } catch (ex: auth.exception.UserNotFoundException) {
            return notFound(request, ex.message ?: "Аккаунт не найден")
        }
        return ResponseEntity.noContent().build<Void>()
    }

    private fun notFound(request: HttpServletRequest, detail: String): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(HttpStatus.NOT_FOUND)
            .contentType(MediaType.parseMediaType("application/problem+json"))
            .body(
                ProblemResponse.builder()
                    .type("about:blank")
                    .title("Not Found")
                    .status(404)
                    .detail(detail)
                    .instance(request.requestURI)
                    .timestamp(Instant.now())
                    .build(),
            )
}
