package catalog.web.controller

import catalog.domain.model.CatalogActor
import catalog.exception.InvalidCatalogQueryException
import catalog.infrastructure.auth.AuthRestrictionsClient
import catalog.web.dto.error.ProblemResponse
import catalog.web.security.principalAccountId
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.util.UUID

/** Жалобы пользователей (reports) и блокировка/разблокировка товаров (MAR-102). */
@Tag(name = "Reports", description = "Жалобы пользователей и обработка в админ-панели (MAR-102)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ReportsController(
    private val jdbc: JdbcTemplate,
    private val authRestrictions: AuthRestrictionsClient,
) {
    @PostMapping("/reports", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "createReport", summary = "Отправить жалобу на товар или отзыв")
    fun create(
        @RequestBody body: CreateReportRequest,
        @AuthenticationPrincipal principal: Any,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val reporterId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val entityType = body.entityType ?: throw InvalidCatalogQueryException("entityType is required")
        if (entityType !in setOf("PRODUCT", "REVIEW")) throw InvalidCatalogQueryException("entityType must be PRODUCT or REVIEW")
        val entityId = body.entityId ?: throw InvalidCatalogQueryException("entityId is required")
        val reason = body.reasonCategory ?: throw InvalidCatalogQueryException("reasonCategory is required")
        if (reason !in setOf("SPAM", "PROHIBITED_CONTENT", "FRAUD", "OFFENSIVE", "OTHER")) {
            throw InvalidCatalogQueryException("Invalid reasonCategory")
        }

        val target = resolveTarget(entityType, entityId)
            ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Объект жалобы не найден", request)
        if (target.second == reporterId) {
            return problem(HttpStatus.CONFLICT, "Conflict", "Нельзя пожаловаться на собственный товар или отзыв", request)
        }

        val reportId = UUID.randomUUID()
        jdbc.update(
            """
            INSERT INTO catalog.reports(id, entity_type, entity_id, reporter_id, target_title, target_author_id, reason_category, comment, status)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'OPEN')
            """.trimIndent(),
            reportId,
            entityType,
            entityId,
            reporterId,
            target.first?.take(500),
            target.second,
            reason,
            body.comment?.trim()?.takeIf { it.isNotEmpty() },
        )
        return ResponseEntity.status(HttpStatus.CREATED).body(fetchById(reportId)!!)
    }

    @GetMapping("/admin/reports")
    @Operation(operationId = "listAdminReports", summary = "Очередь жалоб для админ-панели")
    fun listAdmin(
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) entityType: String?,
        @RequestParam(required = false) entityId: UUID?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ReportPageResponse {
        if (page < 0 || size !in 1..100) throw InvalidCatalogQueryException("Invalid page or size")
        val conditions = mutableListOf("1 = 1")
        val params = mutableListOf<Any>()
        if (!status.isNullOrBlank()) {
            conditions.add("status = ?")
            params.add(status.trim())
        }
        if (!entityType.isNullOrBlank()) {
            conditions.add("entity_type = ?")
            params.add(entityType.trim())
        }
        if (entityId != null) {
            conditions.add("entity_id = ?")
            params.add(entityId)
        }
        val where = conditions.joinToString(" AND ")
        val total = jdbc.queryForObject("SELECT count(*) FROM catalog.reports WHERE $where", Long::class.java, *params.toTypedArray()) ?: 0L
        val selectParams = params.toMutableList().apply {
            add(size)
            add(page.toLong() * size)
        }
        val items = jdbc.query(
            "SELECT * FROM catalog.reports WHERE $where ORDER BY created_at DESC, id ASC LIMIT ? OFFSET ?",
            { rs, _ -> mapReport(rs) },
            *selectParams.toTypedArray(),
        )
        return ReportPageResponse(items = items, page = page, size = size, total = total)
    }

    @GetMapping("/admin/reports/{reportId}")
    @Operation(operationId = "getAdminReport", summary = "Детали жалобы для админ-панели")
    fun getAdmin(@PathVariable reportId: UUID, request: HttpServletRequest): ResponseEntity<*> =
        fetchById(reportId)?.let { ResponseEntity.ok(it) }
            ?: problem(HttpStatus.NOT_FOUND, "Not Found", "Жалоба не найдена", request)

    @PostMapping("/admin/reports/{reportId}/resolve", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "resolveReport", summary = "Обработать жалобу и применить санкцию")
    fun resolve(
        @PathVariable reportId: UUID,
        @RequestBody body: ResolveReportRequest,
        @AuthenticationPrincipal admin: CatalogActor,
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) bearerHeader: String?,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val action = body.action ?: throw InvalidCatalogQueryException("action is required")
        if (action !in setOf("DISMISS", "HIDE_ENTITY", "BLOCK_ENTITY", "DELETE_ENTITY")) {
            throw InvalidCatalogQueryException("Invalid action: $action")
        }
        val comment = body.comment?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw InvalidCatalogQueryException("comment is required")
        val report = fetchById(reportId)
            ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Жалоба не найдена", request)

        when (action) {
            "HIDE_ENTITY" -> {
                if (report.entityType == "PRODUCT") {
                    jdbc.update("UPDATE catalog.products SET status = 'HIDDEN', updated_at = CURRENT_TIMESTAMP WHERE id = ?", report.entityId)
                } else {
                    jdbc.update("UPDATE catalog.reviews SET status = 'HIDDEN', updated_at = CURRENT_TIMESTAMP WHERE id = ?", report.entityId)
                }
            }
            "BLOCK_ENTITY" -> {
                if (report.entityType == "PRODUCT") {
                    jdbc.update(
                        "UPDATE catalog.products SET status = 'BLOCKED', blocked_reason = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                        comment,
                        report.entityId,
                    )
                } else {
                    jdbc.update("UPDATE catalog.reviews SET status = 'HIDDEN', updated_at = CURRENT_TIMESTAMP WHERE id = ?", report.entityId)
                }
            }
            "DELETE_ENTITY" -> {
                if (report.entityType == "PRODUCT") {
                    jdbc.update("UPDATE catalog.products SET status = 'ARCHIVED', blocked_reason = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", comment, report.entityId)
                } else {
                    jdbc.update("UPDATE catalog.reviews SET status = 'DELETED', updated_at = CURRENT_TIMESTAMP WHERE id = ?", report.entityId)
                }
            }
        }

        if (body.banAuthor && report.targetAuthorId != null && !bearerHeader.isNullOrBlank()) {
            val banType = body.banType ?: if (report.entityType == "REVIEW") "REVIEWS" else "LOGIN"
            authRestrictions.applyRestriction(
                userId = report.targetAuthorId,
                type = banType,
                reason = comment,
                expiresAt = body.banExpiresAt,
                adminBearerHeader = bearerHeader,
            )
        }

        val newStatus = if (action == "DISMISS") "DISMISSED" else "RESOLVED"
        jdbc.update(
            """
            UPDATE catalog.reports
            SET status = ?, resolution_action = ?, resolution_comment = ?, resolved_by = ?, resolved_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """.trimIndent(),
            newStatus,
            action,
            comment,
            admin.accountId,
            reportId,
        )
        return ResponseEntity.ok(fetchById(reportId)!!)
    }

    @PostMapping("/admin/products/{id}/block", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "blockProduct", summary = "Заблокировать товар с указанием причины")
    fun blockProduct(
        @PathVariable id: UUID,
        @RequestBody body: BlockProductRequest,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val reason = body.reason?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw InvalidCatalogQueryException("reason is required")
        val updated = jdbc.update(
            "UPDATE catalog.products SET status = 'BLOCKED', blocked_reason = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            reason,
            id,
        )
        if (updated == 0) return problem(HttpStatus.NOT_FOUND, "Not Found", "Товар не найден", request)
        return ResponseEntity.ok(mapOf("id" to id, "status" to "BLOCKED", "blockedReason" to reason))
    }

    @PostMapping("/admin/products/{id}/unblock")
    @Transactional
    @Operation(operationId = "unblockProduct", summary = "Разблокировать товар")
    fun unblockProduct(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<*> {
        val updated = jdbc.update(
            """
            UPDATE catalog.products
            SET status = CASE WHEN stock > 0 THEN 'ACTIVE' ELSE 'HIDDEN' END,
                blocked_reason = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND status = 'BLOCKED'
            """.trimIndent(),
            id,
        )
        if (updated == 0) return problem(HttpStatus.NOT_FOUND, "Not Found", "Заблокированный товар не найден", request)
        return ResponseEntity.ok(mapOf("id" to id, "blockedReason" to null))
    }

    private fun resolveTarget(entityType: String, entityId: UUID): Pair<String?, UUID?>? =
        if (entityType == "PRODUCT") {
            jdbc.query(
                "SELECT title, seller_id FROM catalog.products WHERE id = ?",
                { rs, _ -> rs.getString("title") to rs.getObject("seller_id", UUID::class.java) },
                entityId,
            ).firstOrNull()
        } else {
            jdbc.query(
                "SELECT body_markdown, author_id FROM catalog.reviews WHERE id = ?",
                { rs, _ -> rs.getString("body_markdown") to rs.getObject("author_id", UUID::class.java) },
                entityId,
            ).firstOrNull()
        }

    private fun fetchById(reportId: UUID): ReportResponse? =
        jdbc.query("SELECT * FROM catalog.reports WHERE id = ?", { rs, _ -> mapReport(rs) }, reportId).firstOrNull()

    private fun mapReport(rs: java.sql.ResultSet) = ReportResponse(
        id = rs.getObject("id", UUID::class.java),
        entityType = rs.getString("entity_type"),
        entityId = rs.getObject("entity_id", UUID::class.java),
        targetTitle = rs.getString("target_title"),
        targetAuthorId = rs.getObject("target_author_id", UUID::class.java),
        reporterId = rs.getObject("reporter_id", UUID::class.java),
        reasonCategory = rs.getString("reason_category"),
        comment = rs.getString("comment"),
        status = rs.getString("status"),
        resolutionAction = rs.getString("resolution_action"),
        resolutionComment = rs.getString("resolution_comment"),
        resolvedBy = rs.getObject("resolved_by", UUID::class.java),
        resolvedAt = rs.getTimestamp("resolved_at")?.toInstant(),
        createdAt = rs.getTimestamp("created_at").toInstant(),
    )

    private fun problem(status: HttpStatus, title: String, detail: String, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(status).contentType(MediaType.parseMediaType("application/problem+json")).body(
            ProblemResponse("about:blank", title, status.value(), detail, request.requestURI, Instant.now()),
        )

    data class CreateReportRequest(
        val entityType: String? = null,
        val entityId: UUID? = null,
        val reasonCategory: String? = null,
        val comment: String? = null,
    )
    data class ResolveReportRequest(
        val action: String? = null,
        val comment: String? = null,
        val banAuthor: Boolean = false,
        val banType: String? = null,
        val banExpiresAt: Instant? = null,
    )
    data class BlockProductRequest(val reason: String? = null)
    data class ReportResponse(
        val id: UUID,
        val entityType: String,
        val entityId: UUID,
        val targetTitle: String?,
        val targetAuthorId: UUID?,
        val reporterId: UUID,
        val reasonCategory: String,
        val comment: String?,
        val status: String,
        val resolutionAction: String?,
        val resolutionComment: String?,
        val resolvedBy: UUID?,
        val resolvedAt: Instant?,
        val createdAt: Instant,
    )
    data class ReportPageResponse(val items: List<ReportResponse>, val page: Int, val size: Int, val total: Long)
}
