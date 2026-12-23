package catalog.web.controller

import catalog.domain.model.CatalogActor
import catalog.exception.InvalidCatalogQueryException
import catalog.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID

/** Очередь и единый тред модерации товаров и отзывов (MAR-101). */
@Tag(name = "Moderation", description = "Очередь и единый тред модерации товаров/отзывов (MAR-101)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ModerationController(
    private val jdbc: JdbcTemplate,
) {
    private val json = JsonMapper.builder().build()

    @GetMapping("/admin/moderation")
    @Operation(operationId = "listModerationCases", summary = "Очередь контента на модерации")
    fun list(
        @RequestParam(required = false) entityType: String?,
        @RequestParam(required = false) status: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ModerationCasePageResponse {
        if (page < 0 || size !in 1..100) throw InvalidCatalogQueryException("Invalid page or size")
        val conditions = mutableListOf("1 = 1")
        val params = mutableListOf<Any>()
        if (!entityType.isNullOrBlank()) {
            conditions.add("entity_type = ?")
            params.add(entityType.trim())
        }
        if (!status.isNullOrBlank()) {
            conditions.add("status = ?")
            params.add(status.trim())
        }
        val where = conditions.joinToString(" AND ")
        val total = jdbc.queryForObject("SELECT count(*) FROM catalog.moderation_cases WHERE $where", Long::class.java, *params.toTypedArray()) ?: 0L
        val selectParams = params.toMutableList().apply {
            add(size)
            add(page.toLong() * size)
        }
        val items = jdbc.query(
            """
            SELECT id, entity_type, entity_id, status, last_comment, created_at, updated_at
            FROM catalog.moderation_cases
            WHERE $where
            ORDER BY updated_at DESC, id ASC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ -> mapCaseSummary(rs) },
            *selectParams.toTypedArray(),
        )
        return ModerationCasePageResponse(items = items, page = page, size = size, total = total)
    }

    @GetMapping("/admin/moderation/{caseId}")
    @Operation(operationId = "getAdminModerationCase", summary = "Карточка заявки модерации с историей")
    fun getAdmin(@PathVariable caseId: UUID, request: HttpServletRequest): ResponseEntity<*> =
        fetchDetail(caseId)?.let { ResponseEntity.ok(it) }
            ?: problem(HttpStatus.NOT_FOUND, "Not Found", "Заявка модерации не найдена", request)

    @GetMapping("/seller/moderation/{caseId}")
    @Operation(operationId = "getSellerModerationCase", summary = "Замечания модератора по своему товару")
    fun getSeller(
        @PathVariable caseId: UUID,
        @AuthenticationPrincipal actor: CatalogActor,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val detail = fetchDetail(caseId)
            ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Заявка модерации не найдена", request)
        if (detail.entityType == "PRODUCT") {
            val sellerId = jdbc.query(
                "SELECT seller_id FROM catalog.products WHERE id = ?",
                { rs, _ -> rs.getObject("seller_id", UUID::class.java) },
                detail.entityId,
            ).firstOrNull()
            if (sellerId != actor.accountId && !actor.isAdmin()) {
                return problem(HttpStatus.FORBIDDEN, "Forbidden", "Доступ запрещён", request)
            }
        }
        return ResponseEntity.ok(detail)
    }

    @PostMapping("/seller/products/{id}/submit-moderation", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "resubmitProductForModeration", summary = "Отправить товар на повторную модерацию в той же заявке")
    fun resubmit(
        @PathVariable id: UUID,
        @RequestBody(required = false) body: ModerationCommentRequest?,
        @AuthenticationPrincipal actor: CatalogActor,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val product = jdbc.query(
            "SELECT id, seller_id, title, description, price, stock, category_id, status FROM catalog.products WHERE id = ?",
            { rs, _ ->
                mapOf(
                    "id" to rs.getObject("id", UUID::class.java).toString(),
                    "sellerId" to rs.getObject("seller_id", UUID::class.java),
                    "title" to rs.getString("title"),
                    "description" to rs.getString("description"),
                    "price" to rs.getLong("price"),
                    "stock" to rs.getInt("stock"),
                    "categoryId" to rs.getObject("category_id", UUID::class.java).toString(),
                    "status" to rs.getString("status"),
                )
            },
            id,
        ).firstOrNull() ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Товар не найден", request)

        if (product["sellerId"] != actor.accountId && !actor.isAdmin()) {
            return problem(HttpStatus.FORBIDDEN, "Forbidden", "Нельзя отправить чужой товар", request)
        }
        val currentSnapshotMap = product.filterKeys { it != "sellerId" }
        val currentSnapshotJson = json.writeValueAsString(currentSnapshotMap)

        val existingCase = jdbc.query(
            "SELECT id, entity_snapshot FROM catalog.moderation_cases WHERE entity_type = 'PRODUCT' AND entity_id = ?",
            { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getString("entity_snapshot") },
            id,
        ).firstOrNull()

        val comment = body?.comment?.trim()?.takeIf { it.isNotEmpty() }
        val caseId: UUID
        val eventType: String
        if (existingCase == null) {
            caseId = UUID.randomUUID()
            eventType = "SUBMITTED"
            jdbc.update(
                """
                INSERT INTO catalog.moderation_cases(id, entity_type, entity_id, status, last_comment, entity_snapshot)
                VALUES (?, 'PRODUCT', ?, 'PENDING', ?, ?)
                """.trimIndent(),
                caseId,
                id,
                comment,
                currentSnapshotJson,
            )
        } else {
            caseId = existingCase.first
            eventType = "RESUBMITTED"
            val prevJson = existingCase.second
            val changed = computeChangedFields(prevJson, currentSnapshotMap)
            jdbc.update(
                """
                UPDATE catalog.moderation_cases
                SET status = 'PENDING',
                    last_comment = coalesce(?, last_comment),
                    previous_snapshot = entity_snapshot,
                    entity_snapshot = ?,
                    changed_fields = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """.trimIndent(),
                comment,
                currentSnapshotJson,
                json.writeValueAsString(changed),
                caseId,
            )
        }
        jdbc.update(
            "INSERT INTO catalog.moderation_events(case_id, type, author_id, author_role, comment) VALUES (?, ?, ?, 'SELLER', ?)",
            caseId,
            eventType,
            actor.accountId,
            comment,
        )
        jdbc.update(
            "UPDATE catalog.products SET status = 'PENDING_MODERATION', moderation_case_id = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            caseId,
            id,
        )
        return ResponseEntity.ok(fetchSummary(caseId)!!)
    }

    @PostMapping("/admin/moderation/{caseId}/comment", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "addModerationComment", summary = "Добавить комментарий модератора без смены статуса")
    fun comment(
        @PathVariable caseId: UUID,
        @RequestBody body: RejectModerationRequest,
        @AuthenticationPrincipal actor: CatalogActor,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val text = body.comment?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw InvalidCatalogQueryException("comment is required")
        val exists = fetchSummary(caseId) ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Заявка не найдена", request)
        jdbc.update("UPDATE catalog.moderation_cases SET last_comment = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", text, caseId)
        jdbc.update(
            "INSERT INTO catalog.moderation_events(case_id, type, author_id, author_role, comment) VALUES (?, 'COMMENT', ?, 'ADMIN', ?)",
            caseId,
            actor.accountId,
            text,
        )
        if (exists.entityType == "PRODUCT") {
            jdbc.update("UPDATE catalog.products SET moderation_comment = ? WHERE id = ?", text, exists.entityId)
        }
        return ResponseEntity.ok(fetchDetail(caseId)!!)
    }

    @PostMapping("/admin/moderation/{caseId}/approve", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "approveModerationCase", summary = "Одобрить заявку модерации")
    fun approve(
        @PathVariable caseId: UUID,
        @RequestBody(required = false) body: ModerationCommentRequest?,
        @AuthenticationPrincipal actor: CatalogActor,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val summary = fetchSummary(caseId) ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Заявка не найдена", request)
        val comment = body?.comment?.trim()?.takeIf { it.isNotEmpty() }
        jdbc.update(
            "UPDATE catalog.moderation_cases SET status = 'APPROVED', last_comment = coalesce(?, last_comment), updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            comment,
            caseId,
        )
        jdbc.update(
            "INSERT INTO catalog.moderation_events(case_id, type, author_id, author_role, comment) VALUES (?, 'APPROVED', ?, 'ADMIN', ?)",
            caseId,
            actor.accountId,
            comment,
        )
        if (summary.entityType == "PRODUCT") {
            jdbc.update(
                """
                UPDATE catalog.products
                SET status = CASE WHEN stock > 0 THEN 'ACTIVE' ELSE 'HIDDEN' END,
                    moderation_comment = ?,
                    blocked_reason = NULL,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """.trimIndent(),
                comment,
                summary.entityId,
            )
        } else if (summary.entityType == "REVIEW") {
            jdbc.update("UPDATE catalog.reviews SET status = 'VISIBLE', updated_at = CURRENT_TIMESTAMP WHERE id = ?", summary.entityId)
        }
        return ResponseEntity.ok(fetchDetail(caseId)!!)
    }

    @PostMapping("/admin/moderation/{caseId}/reject", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @Transactional
    @Operation(operationId = "rejectModerationCase", summary = "Отклонить заявку модерации с обязательным комментарием")
    fun reject(
        @PathVariable caseId: UUID,
        @RequestBody body: RejectModerationRequest,
        @AuthenticationPrincipal actor: CatalogActor,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val comment = body.comment?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw InvalidCatalogQueryException("comment is required")
        val summary = fetchSummary(caseId) ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Заявка не найдена", request)
        jdbc.update(
            "UPDATE catalog.moderation_cases SET status = 'REJECTED', last_comment = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            comment,
            caseId,
        )
        jdbc.update(
            "INSERT INTO catalog.moderation_events(case_id, type, author_id, author_role, comment) VALUES (?, 'REJECTED', ?, 'ADMIN', ?)",
            caseId,
            actor.accountId,
            comment,
        )
        if (summary.entityType == "PRODUCT") {
            jdbc.update(
                "UPDATE catalog.products SET status = 'REJECTED', moderation_comment = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                comment,
                summary.entityId,
            )
        } else if (summary.entityType == "REVIEW") {
            jdbc.update("UPDATE catalog.reviews SET status = 'HIDDEN', updated_at = CURRENT_TIMESTAMP WHERE id = ?", summary.entityId)
        }
        return ResponseEntity.ok(fetchDetail(caseId)!!)
    }

    private fun computeChangedFields(prevJson: String?, current: Map<String, Any?>): List<String> {
        if (prevJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val prevNode = json.readTree(prevJson)
            current.entries.filter { (k, v) ->
                val oldVal = prevNode[k]?.asString()
                val newVal = v?.toString()
                oldVal != newVal
            }.map { it.key }
        }.getOrDefault(emptyList())
    }

    private fun fetchSummary(caseId: UUID): ModerationCaseResponse? =
        jdbc.query(
            "SELECT id, entity_type, entity_id, status, last_comment, created_at, updated_at FROM catalog.moderation_cases WHERE id = ?",
            { rs, _ -> mapCaseSummary(rs) },
            caseId,
        ).firstOrNull()

    private fun fetchDetail(caseId: UUID): ModerationCaseDetailResponse? {
        val row = jdbc.query(
            """
            SELECT id, entity_type, entity_id, status, last_comment, changed_fields, entity_snapshot, previous_snapshot, created_at, updated_at
            FROM catalog.moderation_cases WHERE id = ?
            """.trimIndent(),
            { rs, _ ->
                val summary = mapCaseSummary(rs)
                val changedJson = rs.getString("changed_fields")
                val changed: List<String> = if (changedJson.isNullOrBlank()) {
                    emptyList()
                } else {
                    runCatching {
                        json.readTree(changedJson).toList().map { n -> n.asString() }
                    }.getOrDefault(emptyList())
                }
                val entitySnap: Map<String, Any?>? = rs.getString("entity_snapshot")?.let {
                    @Suppress("UNCHECKED_CAST")
                    runCatching { json.readValue(it, Map::class.java) as Map<String, Any?> }.getOrNull()
                }
                val prevSnap: Map<String, Any?>? = rs.getString("previous_snapshot")?.let {
                    @Suppress("UNCHECKED_CAST")
                    runCatching { json.readValue(it, Map::class.java) as Map<String, Any?> }.getOrNull()
                }
                ModerationDetailRow(summary, changed, entitySnap, prevSnap)
            },
            caseId,
        ).firstOrNull() ?: return null

        val events = jdbc.query(
            "SELECT id, type, author_id, author_role, comment, created_at FROM catalog.moderation_events WHERE case_id = ? ORDER BY created_at ASC, id ASC",
            { rs, _ ->
                ModerationEvent(
                    id = rs.getObject("id", UUID::class.java),
                    type = rs.getString("type"),
                    authorId = rs.getObject("author_id", UUID::class.java),
                    authorRole = rs.getString("author_role"),
                    comment = rs.getString("comment"),
                    createdAt = rs.getTimestamp("created_at").toInstant(),
                )
            },
            caseId,
        )
        return ModerationCaseDetailResponse(
            id = row.summary.id,
            entityType = row.summary.entityType,
            entityId = row.summary.entityId,
            status = row.summary.status,
            lastComment = row.summary.lastComment,
            changedFields = row.changed,
            entitySnapshot = row.entitySnap,
            previousSnapshot = row.prevSnap,
            events = events,
            createdAt = row.summary.createdAt,
            updatedAt = row.summary.updatedAt,
        )
    }

    private data class ModerationDetailRow(
        val summary: ModerationCaseResponse,
        val changed: List<String>,
        val entitySnap: Map<String, Any?>?,
        val prevSnap: Map<String, Any?>?,
    )

    private fun mapCaseSummary(rs: java.sql.ResultSet) = ModerationCaseResponse(
        id = rs.getObject("id", UUID::class.java),
        entityType = rs.getString("entity_type"),
        entityId = rs.getObject("entity_id", UUID::class.java),
        status = rs.getString("status"),
        lastComment = rs.getString("last_comment"),
        createdAt = rs.getTimestamp("created_at").toInstant(),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
    )

    private fun problem(status: HttpStatus, title: String, detail: String, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(status).contentType(MediaType.parseMediaType("application/problem+json")).body(
            ProblemResponse("about:blank", title, status.value(), detail, request.requestURI, Instant.now()),
        )

    data class ModerationCommentRequest(val comment: String? = null)
    data class RejectModerationRequest(val comment: String? = null)
    data class ModerationEvent(
        val id: UUID,
        val type: String,
        val authorId: UUID?,
        val authorRole: String,
        val comment: String?,
        val createdAt: Instant,
    )
    data class ModerationCaseResponse(
        val id: UUID,
        val entityType: String,
        val entityId: UUID,
        val status: String,
        val lastComment: String?,
        val createdAt: Instant,
        val updatedAt: Instant,
    )
    data class ModerationCaseDetailResponse(
        val id: UUID,
        val entityType: String,
        val entityId: UUID,
        val status: String,
        val lastComment: String?,
        val changedFields: List<String>,
        val entitySnapshot: Map<String, Any?>?,
        val previousSnapshot: Map<String, Any?>?,
        val events: List<ModerationEvent>,
        val createdAt: Instant,
        val updatedAt: Instant,
    )
    data class ModerationCasePageResponse(
        val items: List<ModerationCaseResponse>,
        val page: Int,
        val size: Int,
        val total: Long,
    )
}
