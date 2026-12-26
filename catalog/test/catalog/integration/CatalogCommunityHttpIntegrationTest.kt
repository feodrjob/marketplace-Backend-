package catalog.integration

import catalog.CatalogApplication
import com.sun.net.httpserver.HttpServer
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.Date
import java.util.UUID

/** Избранное, отзывы, жалобы и модерация на настоящем PostgreSQL и JWT. */
@SpringBootTest(
    classes = [CatalogApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["catalog.search.initialize-on-startup=false", "catalog.search.sync-enabled=false"],
)
class CatalogCommunityHttpIntegrationTest {
    @Value("\${local.server.port}") private var port: Int = 0
    @Autowired private lateinit var jdbc: JdbcTemplate
    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()
    private val buyer = UUID.fromString("00000000-0000-0000-0000-000000000021")
    private val otherBuyer = UUID.fromString("00000000-0000-0000-0000-000000000022")
    private val seller = UUID.fromString("00000000-0000-0000-0000-000000000031")
    private val otherSeller = UUID.fromString("00000000-0000-0000-0000-000000000032")
    private val admin = UUID.fromString("00000000-0000-0000-0000-000000000041")
    private val category = UUID.fromString("00000000-0000-0000-0000-000000000051")
    private val product = UUID.fromString("00000000-0000-0000-0000-000000000061")
    private val emptyStock = UUID.fromString("00000000-0000-0000-0000-000000000062")
    private val media = UUID.fromString("00000000-0000-0000-0000-000000000071")

    @BeforeEach
    fun seed() {
        reviewRestricted = false
        restrictionStatus = 200
        mediaStatus = 200
        mediaItems = """[{"id":"$media","status":"CONFIRMED","contentType":"image/png","publicUrl":"http://media/p.png","kind":"IMAGE"}]"""
        jdbc.execute(
            """
            TRUNCATE catalog.review_media, catalog.reviews, catalog.favorites, catalog.reports,
                     catalog.moderation_events, catalog.moderation_cases, catalog.product_images,
                     catalog.products, catalog.categories CASCADE
            """.trimIndent(),
        )
        jdbc.update("INSERT INTO catalog.categories(id,name,slug) VALUES (?,?,?)", category, "Books", "books")
        jdbc.update(
            "INSERT INTO catalog.products(id,seller_id,category_id,title,description,price,stock,status) VALUES (?,?,?,?,?,?,?,?)",
            product, seller, category, "Blue Phone Case", "Nice case", 1500L, 4, "ACTIVE",
        )
        jdbc.update(
            "INSERT INTO catalog.products(id,seller_id,category_id,title,price,stock,status) VALUES (?,?,?,?,?,?,?)",
            emptyStock, seller, category, "Empty Stock", 200L, 0, "HIDDEN",
        )
        jdbc.update("INSERT INTO catalog.product_images(product_id, media_id, sort_order) VALUES (?,?,?)", product, media, 0)
    }

    @Test
    @DisplayName("Избранное: добавление, список с медиа, идемпотентность и удаление")
    fun favoritesLifecycleAndValidation() {
        assertEquals(401, call("GET", "/favorites").statusCode())
        assertEquals(403, call("GET", "/favorites", jwt = token(seller, "ROLE_SELLER")).statusCode())
        assertEquals(400, call("GET", "/favorites?page=-1", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("GET", "/favorites?size=0", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("GET", "/favorites?size=101", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(404, call("PUT", "/favorites/${UUID.randomUUID()}", jwt = token(buyer, "ROLE_BUYER")).statusCode())

        assertEquals(204, call("PUT", "/favorites/$product", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(204, call("PUT", "/favorites/$product", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(1, jdbc.queryForObject("SELECT favorites_count FROM catalog.products WHERE id=?", Int::class.java, product))

        val page = json.readTree(call("GET", "/favorites", jwt = token(buyer, "ROLE_BUYER")).body())
        assertEquals(1, page["total"].asInt())
        assertEquals(product.toString(), page["items"][0]["id"].asText())
        assertEquals(media.toString(), page["items"][0]["media"][0]["mediaId"].asText())
        assertEquals(product.toString(), json.readTree(call("GET", "/favorites/ids", jwt = token(buyer, "ROLE_BUYER")).body())["productIds"][0].asText())

        val empty = json.readTree(call("GET", "/favorites", jwt = token(otherBuyer, "ROLE_BUYER")).body())
        assertEquals(0, empty["total"].asInt())
        assertEquals(0, empty["items"].size())

        assertEquals(204, call("DELETE", "/favorites/$product", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(204, call("DELETE", "/favorites/$product", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(0, jdbc.queryForObject("SELECT favorites_count FROM catalog.products WHERE id=?", Int::class.java, product))
        assertEquals(200, call("GET", "/favorites", jwt = token(admin, "ROLE_ADMIN")).statusCode())
    }

    @Test
    @DisplayName("Отзывы: создание, сортировки, правка, скрытие и запрет REVIEWS")
    fun reviewsLifecycleFiltersAndRestriction() {
        assertEquals(400, call("GET", "/catalog/products/$product/reviews?page=-1").statusCode())
        assertEquals(400, call("GET", "/catalog/products/$product/reviews?size=101").statusCode())
        assertEquals(400, call("GET", "/catalog/products/$product/reviews?sort=unknown").statusCode())
        assertEquals(404, call("GET", "/catalog/products/${UUID.randomUUID()}/reviews").statusCode())
        assertEquals(400, call("POST", "/catalog/products/$product/reviews", """{"rating":0}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("POST", "/catalog/products/$product/reviews", """{"rating":5,"bodyMarkdown":"${"x".repeat(4001)}"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(
            400,
            call(
                "POST",
                "/catalog/products/$product/reviews",
                """{"rating":5,"mediaIds":["${UUID.randomUUID()}","${UUID.randomUUID()}","${UUID.randomUUID()}","${UUID.randomUUID()}"]}""",
                token(buyer, "ROLE_BUYER"),
            ).statusCode(),
        )
        assertEquals(404, call("POST", "/catalog/products/${UUID.randomUUID()}/reviews", """{"rating":5}""", token(buyer, "ROLE_BUYER")).statusCode())

        val created = call(
            "POST",
            "/catalog/products/$product/reviews",
            """{"rating":5,"bodyMarkdown":"  Отличный товар  ","authorName":" Иван ","mediaIds":["$media"]}""",
            token(buyer, "ROLE_BUYER"),
        )
        assertEquals(201, created.statusCode(), created.body())
        val reviewId = json.readTree(created.body())["id"].asText()
        assertEquals(media.toString(), json.readTree(created.body())["media"][0]["mediaId"].asText())
        assertEquals(409, call("POST", "/catalog/products/$product/reviews", """{"rating":4}""", token(buyer, "ROLE_BUYER")).statusCode())

        val listed = json.readTree(call("GET", "/catalog/products/$product/reviews?sort=rating,desc", jwt = token(buyer, "ROLE_BUYER")).body())
        assertEquals(1, listed["total"].asInt())
        assertEquals(5.0, listed["ratingAvg"].asDouble())
        assertTrue(listed["canReview"].asBoolean())
        assertEquals(reviewId, listed["myReview"]["id"].asText())
        for (sort in listOf("createdAt,asc", "createdAt,desc", "rating,asc")) {
            assertEquals(200, call("GET", "/catalog/products/$product/reviews?sort=$sort").statusCode(), sort)
        }
        val guest = json.readTree(call("GET", "/catalog/products/$product/reviews").body())
        assertFalse(guest["canReview"].asBoolean())
        assertTrue(guest["myReview"].isNull)

        reviewRestricted = true
        val restricted = json.readTree(call("GET", "/catalog/products/$product/reviews", jwt = token(otherBuyer, "ROLE_BUYER")).body())
        assertFalse(restricted["canReview"].asBoolean())
        assertEquals("spam", restricted["reviewRestrictionReason"].asText())
        assertEquals(403, call("POST", "/catalog/products/$product/reviews", """{"rating":3}""", token(otherBuyer, "ROLE_BUYER")).statusCode())
        reviewRestricted = false

        assertEquals(404, call("PATCH", "/reviews/${UUID.randomUUID()}", """{"rating":4}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(403, call("PATCH", "/reviews/$reviewId", """{"rating":4}""", token(otherBuyer, "ROLE_BUYER")).statusCode())
        val updated = call("PATCH", "/reviews/$reviewId", """{"rating":4,"bodyMarkdown":"Норм","mediaIds":[]}""", token(buyer, "ROLE_BUYER"))
        assertEquals(200, updated.statusCode(), updated.body())
        assertEquals(4, json.readTree(updated.body())["rating"].asInt())
        assertEquals(200, call("PATCH", "/reviews/$reviewId", """{"rating":3}""", token(admin, "ROLE_ADMIN")).statusCode())

        assertEquals(400, call("GET", "/admin/reviews?size=0", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(400, call("GET", "/admin/reviews?page=-1", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/admin/reviews", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/admin/reviews?status=%20", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        val adminPage = json.readTree(
            call("GET", "/admin/reviews?status=VISIBLE&productId=$product&authorId=$buyer", jwt = token(admin, "ROLE_ADMIN")).body(),
        )
        assertEquals(1, adminPage["total"].asInt())
        assertEquals(400, call("PATCH", "/admin/reviews/$reviewId/status", """{"status":"NOPE"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("PATCH", "/admin/reviews/${UUID.randomUUID()}/status", """{"status":"HIDDEN"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("PATCH", "/admin/reviews/$reviewId/status", """{"status":"HIDDEN"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("PATCH", "/admin/reviews/$reviewId/status", """{"status":"VISIBLE"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("PATCH", "/admin/reviews/$reviewId/status", """{"status":"DELETED"}""", token(admin, "ROLE_ADMIN")).statusCode())

        val second = call("POST", "/catalog/products/$product/reviews", """{"rating":2,"authorName":"  "}""", token(otherBuyer, "ROLE_BUYER"))
        assertEquals(201, second.statusCode(), second.body())
        val secondId = json.readTree(second.body())["id"].asText()
        assertEquals(403, call("DELETE", "/reviews/$secondId", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(404, call("DELETE", "/reviews/${UUID.randomUUID()}", jwt = token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(204, call("DELETE", "/reviews/$secondId", jwt = token(otherBuyer, "ROLE_BUYER")).statusCode())
        assertEquals(204, call("DELETE", "/reviews/$reviewId", jwt = token(admin, "ROLE_ADMIN")).statusCode())
    }

    @Test
    @DisplayName("Жалобы: создание, очередь админа, санкции и блокировка товара")
    fun reportsLifecycleAndProductBlock() {
        assertEquals(400, call("POST", "/reports", "{}", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("POST", "/reports", """{"entityType":"USER","entityId":"$product","reasonCategory":"SPAM"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("POST", "/reports", """{"entityType":"PRODUCT","reasonCategory":"SPAM"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"$product"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(400, call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"$product","reasonCategory":"NOPE"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(404, call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"${UUID.randomUUID()}","reasonCategory":"SPAM"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(409, call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"$product","reasonCategory":"SPAM"}""", token(seller, "ROLE_SELLER")).statusCode())

        val created = call(
            "POST",
            "/reports",
            """{"entityType":"PRODUCT","entityId":"$product","reasonCategory":"FRAUD","comment":"  "}""",
            token(buyer, "ROLE_BUYER"),
        )
        assertEquals(201, created.statusCode(), created.body())
        val reportId = json.readTree(created.body())["id"].asText()

        val review = call("POST", "/catalog/products/$product/reviews", """{"rating":1,"bodyMarkdown":"плохо"}""", token(otherBuyer, "ROLE_BUYER"))
        val reviewId = json.readTree(review.body())["id"].asText()
        assertEquals(404, call("POST", "/reports", """{"entityType":"REVIEW","entityId":"${UUID.randomUUID()}","reasonCategory":"SPAM"}""", token(buyer, "ROLE_BUYER")).statusCode())
        assertEquals(409, call("POST", "/reports", """{"entityType":"REVIEW","entityId":"$reviewId","reasonCategory":"OFFENSIVE"}""", token(otherBuyer, "ROLE_BUYER")).statusCode())
        val reviewReport = call(
            "POST",
            "/reports",
            """{"entityType":"REVIEW","entityId":"$reviewId","reasonCategory":"OFFENSIVE"}""",
            token(buyer, "ROLE_BUYER"),
        )
        assertEquals(201, reviewReport.statusCode(), reviewReport.body())
        val reviewReportId = json.readTree(reviewReport.body())["id"].asText()

        assertEquals(400, call("GET", "/admin/reports?page=-1", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(400, call("GET", "/admin/reports?size=101", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/admin/reports", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/admin/reports?status=%20&entityType=%20", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        val listed = json.readTree(
            call("GET", "/admin/reports?status=OPEN&entityType=PRODUCT&entityId=$product", jwt = token(admin, "ROLE_ADMIN")).body(),
        )
        assertEquals(1, listed["total"].asInt())
        assertEquals(200, call("GET", "/admin/reports/$reportId", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("GET", "/admin/reports/${UUID.randomUUID()}", jwt = token(admin, "ROLE_ADMIN")).statusCode())

        assertEquals(400, call("POST", "/admin/reports/$reportId/resolve", """{"comment":"ok"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(400, call("POST", "/admin/reports/$reportId/resolve", """{"action":"NOPE","comment":"ok"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(400, call("POST", "/admin/reports/$reportId/resolve", """{"action":"DISMISS"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("POST", "/admin/reports/${UUID.randomUUID()}/resolve", """{"action":"DISMISS","comment":"нет"}""", token(admin, "ROLE_ADMIN")).statusCode())

        val dismissed = call("POST", "/admin/reports/$reportId/resolve", """{"action":"DISMISS","comment":"не подтвердилось"}""", token(admin, "ROLE_ADMIN"))
        assertEquals(200, dismissed.statusCode(), dismissed.body())
        assertEquals("DISMISSED", json.readTree(dismissed.body())["status"].asText())

        val hide = call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"$product","reasonCategory":"SPAM"}""", token(otherBuyer, "ROLE_BUYER"))
        val hideId = json.readTree(hide.body())["id"].asText()
        assertEquals(200, call("POST", "/admin/reports/$hideId/resolve", """{"action":"HIDE_ENTITY","comment":"скрыть"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("HIDDEN", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, product))

        jdbc.update("UPDATE catalog.products SET status='ACTIVE' WHERE id=?", product)
        val blockReport = call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"$product","reasonCategory":"PROHIBITED_CONTENT"}""", token(buyer, "ROLE_BUYER"))
        val blockReportId = json.readTree(blockReport.body())["id"].asText()
        val blocked = call(
            "POST",
            "/admin/reports/$blockReportId/resolve",
            """{"action":"BLOCK_ENTITY","comment":"бан автора","banAuthor":true,"banType":"LOGIN"}""",
            token(admin, "ROLE_ADMIN"),
        )
        assertEquals(200, blocked.statusCode(), blocked.body())
        assertEquals("BLOCKED", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, product))

        assertEquals(200, call("POST", "/admin/reports/$reviewReportId/resolve", """{"action":"HIDE_ENTITY","comment":"скрыть отзыв"}""", token(admin, "ROLE_ADMIN")).statusCode())
        val reviewBlock = call("POST", "/reports", """{"entityType":"REVIEW","entityId":"$reviewId","reasonCategory":"OTHER","comment":"ещё"}""", token(buyer, "ROLE_BUYER"))
        val reviewBlockId = json.readTree(reviewBlock.body())["id"].asText()
        assertEquals(200, call("POST", "/admin/reports/$reviewBlockId/resolve", """{"action":"BLOCK_ENTITY","comment":"блок отзыва","banAuthor":true}""", token(admin, "ROLE_ADMIN")).statusCode())
        val reviewDelete = call("POST", "/reports", """{"entityType":"REVIEW","entityId":"$reviewId","reasonCategory":"SPAM"}""", token(seller, "ROLE_SELLER"))
        val reviewDeleteId = json.readTree(reviewDelete.body())["id"].asText()
        assertEquals(200, call("POST", "/admin/reports/$reviewDeleteId/resolve", """{"action":"DELETE_ENTITY","comment":"удалить отзыв"}""", token(admin, "ROLE_ADMIN")).statusCode())

        jdbc.update("UPDATE catalog.products SET status='ACTIVE', stock=4 WHERE id=?", product)
        val deleteReport = call("POST", "/reports", """{"entityType":"PRODUCT","entityId":"$product","reasonCategory":"OTHER"}""", token(buyer, "ROLE_BUYER"))
        val deleteReportId = json.readTree(deleteReport.body())["id"].asText()
        assertEquals(200, call("POST", "/admin/reports/$deleteReportId/resolve", """{"action":"DELETE_ENTITY","comment":"архив"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("ARCHIVED", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, product))

        assertEquals(400, call("POST", "/admin/products/$emptyStock/block", "{}", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("POST", "/admin/products/${UUID.randomUUID()}/block", """{"reason":"нет"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("POST", "/admin/products/$emptyStock/block", """{"reason":"нарушение"}""", token(admin, "ROLE_ADMIN")).statusCode())
        val unblocked = call("POST", "/admin/products/$emptyStock/unblock", jwt = token(admin, "ROLE_ADMIN"))
        assertEquals(200, unblocked.statusCode(), unblocked.body())
        assertEquals("HIDDEN", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, emptyStock))
        jdbc.update("UPDATE catalog.products SET status='BLOCKED', stock=3 WHERE id=?", emptyStock)
        assertEquals(200, call("POST", "/admin/products/$emptyStock/unblock", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, emptyStock))
        assertEquals(404, call("POST", "/admin/products/$emptyStock/unblock", jwt = token(admin, "ROLE_ADMIN")).statusCode())
    }

    @Test
    @DisplayName("Модерация: повторная отправка, комментарий, одобрение и отказ")
    fun moderationQueueCommentsAndDecisions() {
        assertEquals(400, call("GET", "/admin/moderation?size=101", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(400, call("GET", "/admin/moderation?page=-1", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/admin/moderation", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("GET", "/admin/moderation?entityType=%20&status=%20", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("GET", "/admin/moderation/${UUID.randomUUID()}", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("POST", "/seller/products/${UUID.randomUUID()}/submit-moderation", "{}", token(seller, "ROLE_SELLER")).statusCode())
        assertEquals(403, call("POST", "/seller/products/$product/submit-moderation", "{}", token(otherSeller, "ROLE_SELLER")).statusCode())

        val submitted = call("POST", "/seller/products/$product/submit-moderation", """{"comment":"проверьте"}""", token(seller, "ROLE_SELLER"))
        assertEquals(200, submitted.statusCode(), submitted.body())
        val caseId = json.readTree(submitted.body())["id"].asText()
        assertEquals("PENDING_MODERATION", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, product))

        jdbc.update("UPDATE catalog.products SET title='Blue Phone Case XL' WHERE id=?", product)
        val resubmitted = call("POST", "/seller/products/$product/submit-moderation", """{"comment":"исправил"}""", token(seller, "ROLE_SELLER"))
        assertEquals(200, resubmitted.statusCode(), resubmitted.body())

        val listed = json.readTree(call("GET", "/admin/moderation?entityType=PRODUCT&status=PENDING", jwt = token(admin, "ROLE_ADMIN")).body())
        assertEquals(1, listed["total"].asInt())
        val detail = json.readTree(call("GET", "/admin/moderation/$caseId", jwt = token(admin, "ROLE_ADMIN")).body())
        assertTrue(detail["events"].size() >= 2)
        assertEquals(200, call("GET", "/seller/moderation/$caseId", jwt = token(seller, "ROLE_SELLER")).statusCode())
        assertEquals(403, call("GET", "/seller/moderation/$caseId", jwt = token(otherSeller, "ROLE_SELLER")).statusCode())
        assertEquals(404, call("GET", "/seller/moderation/${UUID.randomUUID()}", jwt = token(seller, "ROLE_SELLER")).statusCode())
        assertEquals(403, call("GET", "/seller/moderation/$caseId", jwt = token(admin, "ROLE_ADMIN")).statusCode())

        assertEquals(400, call("POST", "/admin/moderation/$caseId/comment", """{"comment":"  "}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("POST", "/admin/moderation/${UUID.randomUUID()}/comment", """{"comment":"есть"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("POST", "/admin/moderation/$caseId/comment", """{"comment":"добавьте фото"}""", token(admin, "ROLE_ADMIN")).statusCode())

        assertEquals(404, call("POST", "/admin/moderation/${UUID.randomUUID()}/approve", "{}", token(admin, "ROLE_ADMIN")).statusCode())
        val approved = call("POST", "/admin/moderation/$caseId/approve", """{"comment":"ок"}""", token(admin, "ROLE_ADMIN"))
        assertEquals(200, approved.statusCode(), approved.body())
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, product))

        val emptyCase = call("POST", "/seller/products/$emptyStock/submit-moderation", null, token(seller, "ROLE_SELLER"))
        val emptyCaseId = json.readTree(emptyCase.body())["id"].asText()
        assertEquals(200, call("POST", "/admin/moderation/$emptyCaseId/approve", null, token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("HIDDEN", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, emptyStock))

        val rejectSubmit = call("POST", "/seller/products/$product/submit-moderation", """{"comment":"снова"}""", token(seller, "ROLE_SELLER"))
        val rejectCase = json.readTree(rejectSubmit.body())["id"].asText()
        assertEquals(400, call("POST", "/admin/moderation/$rejectCase/reject", """{"comment":""}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(404, call("POST", "/admin/moderation/${UUID.randomUUID()}/reject", """{"comment":"нет"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("POST", "/admin/moderation/$rejectCase/reject", """{"comment":"нельзя"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("REJECTED", jdbc.queryForObject("SELECT status FROM catalog.products WHERE id=?", String::class.java, product))

        val review = call("POST", "/catalog/products/$emptyStock/reviews", """{"rating":5}""", token(buyer, "ROLE_BUYER"))
        // emptyStock is HIDDEN, review create only checks product existence
        val reviewId = if (review.statusCode() == 201) json.readTree(review.body())["id"].asText() else {
            jdbc.update("UPDATE catalog.products SET status='ACTIVE' WHERE id=?", emptyStock)
            json.readTree(call("POST", "/catalog/products/$emptyStock/reviews", """{"rating":5}""", token(buyer, "ROLE_BUYER")).body())["id"].asText()
        }
        val reviewCase = UUID.randomUUID()
        jdbc.update(
            "INSERT INTO catalog.moderation_cases(id, entity_type, entity_id, status, entity_snapshot, changed_fields, previous_snapshot) VALUES (?,?,?,?,?,?,?)",
            reviewCase, "REVIEW", UUID.fromString(reviewId), "PENDING", """{"id":"$reviewId"}""", """["rating"]""", """{"rating":"1"}""",
        )
        jdbc.update(
            "INSERT INTO catalog.moderation_events(case_id, type, author_id, author_role, comment) VALUES (?, 'SUBMITTED', ?, 'SELLER', 'отзыв')",
            reviewCase, seller,
        )
        assertEquals(200, call("GET", "/seller/moderation/$reviewCase", jwt = token(otherSeller, "ROLE_SELLER")).statusCode())
        assertEquals(200, call("POST", "/admin/moderation/$reviewCase/comment", """{"comment":"правка"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals(200, call("POST", "/admin/moderation/$reviewCase/approve", """{"comment":"видно"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("VISIBLE", jdbc.queryForObject("SELECT status FROM catalog.reviews WHERE id=?", String::class.java, UUID.fromString(reviewId)))
        jdbc.update("UPDATE catalog.moderation_cases SET status='PENDING' WHERE id=?", reviewCase)
        assertEquals(200, call("POST", "/admin/moderation/$reviewCase/reject", """{"comment":"скрыть"}""", token(admin, "ROLE_ADMIN")).statusCode())
        assertEquals("HIDDEN", jdbc.queryForObject("SELECT status FROM catalog.reviews WHERE id=?", String::class.java, UUID.fromString(reviewId)))

        jdbc.update("UPDATE catalog.moderation_cases SET entity_snapshot='not-json', previous_snapshot='also-bad', changed_fields='{' WHERE id=?", reviewCase)
        assertEquals(200, call("GET", "/admin/moderation/$reviewCase", jwt = token(admin, "ROLE_ADMIN")).statusCode())
        jdbc.update("UPDATE catalog.products SET status='ACTIVE' WHERE id=?", product)
        call("POST", "/seller/products/$product/submit-moderation", """{"comment":"ещё"}""", token(seller, "ROLE_SELLER"))
        jdbc.update("UPDATE catalog.moderation_cases SET entity_snapshot='broken' WHERE entity_id=?", product)
        assertEquals(200, call("POST", "/seller/products/$product/submit-moderation", """{"comment":"после порчи"}""", token(seller, "ROLE_SELLER")).statusCode())
    }

    private fun call(method: String, path: String, body: String? = null, jwt: String? = null): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/api/v1$path"))
        if (jwt != null) builder.header("Authorization", "Bearer $jwt")
        if (body != null) builder.header("Content-Type", "application/json")
        return http.send(
            builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    private fun token(subject: UUID, role: String): String =
        Jwts.builder().issuer("marketplace_auth").subject(subject.toString()).claim("role", role).claim("token_use", "ACCESS")
            .expiration(Date.from(Instant.now().plusSeconds(180))).signWith(Keys.hmacShaKeyFor(SECRET.toByteArray())).compact()

    companion object {
        private const val SECRET = "marketplace-auth-default-secret-key-for-development-32bytes!"
        @Volatile private var reviewRestricted = false
        @Volatile private var restrictionStatus = 200
        @Volatile private var mediaStatus = 200
        @Volatile private var mediaItems = "[]"
        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine").apply { start() }
        private val stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/internal/users/") { exchange ->
                val restricted = reviewRestricted
                val body = if (restricted) {
                    """{"userId":"${exchange.requestURI.path.split('/')[3]}","status":"ACTIVE","restrictions":[{"id":"${UUID.randomUUID()}","type":"REVIEWS","reason":"spam","expiresAt":null}]}"""
                } else {
                    """{"userId":"${exchange.requestURI.path.split('/')[3]}","status":"ACTIVE","restrictions":[]}"""
                }.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(restrictionStatus, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            createContext("/api/v1/admin/users/") { exchange ->
                exchange.requestBody.readAllBytes()
                exchange.sendResponseHeaders(200, -1)
                exchange.responseBody.close()
            }
            createContext("/internal/media/lookup") { exchange ->
                exchange.requestBody.readAllBytes()
                val bytes = """{"items":$mediaItems}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(mediaStatus, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("catalog.auth.base-url") { "http://127.0.0.1:${stub.address.port}" }
            registry.add("catalog.auth.internal-token") { "test-internal-token" }
            registry.add("catalog.media.base-url") { "http://127.0.0.1:${stub.address.port}" }
            registry.add("catalog.media.internal-token") { "test-internal-token" }
        }
    }
}
