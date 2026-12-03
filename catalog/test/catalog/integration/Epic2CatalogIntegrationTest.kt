package catalog.integration

import catalog.CatalogApplication
import catalog.common.enums.ProductStatus
import catalog.infrastructure.search.ElasticsearchUnitTestConfiguration
import catalog.infrastructure.search.ProductDocument
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/**
 * Основные сценарии эпика 2 через HTTP, PostgreSQL и поисковый индекс.
 *
 * <p>
 * Гость не передаёт JWT. Скрытые товары не попадают в список.
 * Поиск, фильтры, сортировка и страница проверяются на живой выдаче.
 * </p>
 */
@SpringBootTest(classes = [CatalogApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class Epic2CatalogIntegrationTest : ElasticsearchUnitTestConfiguration() {

    @LocalServerPort
    private var port: Int = 0

    private val client = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    @BeforeEach
    fun seed() {
        documents.clear()
        insertCategory(BOOKS, null, "Книги", "books", 1, true)
        insertCategory(AUTO, null, "Авто", "auto", 2, true)
        insertCategory(CLOSED, null, "Закрыто", "closed", 3, false)
        insertCategory(SECRET, CLOSED, "Секрет", "secret", 0, true)

        save(101, "Новая книга", "Учебник", 30, BOOKS, "books", SELLER_A, ProductStatus.ACTIVE, true, EARLY)
        save(102, "Фильтр", "Сборник книг", 15, AUTO, "auto", SELLER_A, ProductStatus.ACTIVE, true, MIDDLE)
        save(103, "Редкая книга", null, 50, BOOKS, "books", SELLER_B, ProductStatus.ACTIVE, true, LATE)
        save(104, "Скрытая книга", "книга", 5, BOOKS, "books", SELLER_A, ProductStatus.HIDDEN, true, LATE)
        save(105, "Архивная книга", "книга", 5, BOOKS, "books", SELLER_A, ProductStatus.ARCHIVED, true, LATE)
        save(106, "Секретная книга", "книга", 5, SECRET, "secret", SELLER_A, ProductStatus.ACTIVE, false, LATE)

        jdbcTemplate.update(
            "INSERT INTO catalog.product_images(product_id, media_id, sort_order) VALUES (?, ?, 2), (?, ?, 0)",
            id(101), id(202), id(101), id(201),
        )
        indexRepository.saveAll(documents)
    }

    private val documents = mutableListOf<ProductDocument>()

    @Nested
    @DisplayName("US-2.1. Просмотр каталога и карточки")
    inner class Storefront {

        @Test
        @DisplayName("AC 1 и AC 2: гость без JWT видит только ACTIVE в публичной категории")
        fun guestSeesOnlyActivePublicProducts() {
            val body = ok("/products")

            assertEquals(3, body["total"].asInt())
            assertEquals(setOf(id(101), id(102), id(103)).map { it.toString() }.toSet(), ids(body))
            assertFalse(body.toString().contains("Скрытая"))
            assertFalse(body.toString().contains("Архивная"))
            assertFalse(body.toString().contains("Секретная"))
        }

        @Test
        @DisplayName("AC 3: карточка содержит название, описание, цену, фото и магазин")
        fun cardContainsPricePhotosAndShop() {
            val card = ok("/products/${id(101)}")

            assertEquals("Новая книга", card["title"].stringValue())
            assertEquals("Учебник", card["description"].stringValue())
            assertEquals(30L, card["price"].asLong())
            assertEquals("books", card["categorySlug"].stringValue())
            assertEquals(listOf(id(201).toString(), id(202).toString()), card["images"].toList().map { it["mediaId"].stringValue() })
            assertEquals(SELLER_A.toString(), card["sellerId"].stringValue())
            assertEquals("Магазин книг", card["companyName"].stringValue())
            assertEquals("Описание магазина", card["sellerDescription"].stringValue())
        }

        @Test
        @DisplayName("AC 2: скрытый, архивный и товар неактивной ветки не открываются")
        fun hiddenProductsLookMissing() {
            for (number in listOf(104, 105, 106)) {
                val response = send("/products/${id(number)}")
                assertEquals(404, response.statusCode())
                assertTrue(response.headers().firstValue("content-type").orElse("").startsWith("application/problem+json"))
            }
        }
    }

    @Nested
    @DisplayName("US-2.2. Поиск, фильтры, сортировка и страница")
    inner class Search {

        @Test
        @DisplayName("AC 1: текст ищется в названии и описании, название стоит выше")
        fun searchesTitleAndDescription() {
            val byDescription = ok("/products", "q" to "сборник")
            assertEquals(listOf(id(102).toString()), byDescription["items"].toList().map { it["id"].stringValue() })

            val ranked = ok("/products", "q" to "книг")
            val rankedIds = ranked["items"].toList().map { it["id"].stringValue() }
            assertTrue(rankedIds.contains(id(101).toString()))
            assertTrue(rankedIds.contains(id(102).toString()))
            assertTrue(rankedIds.indexOf(id(101).toString()) < rankedIds.indexOf(id(102).toString()))
            assertFalse(rankedIds.contains(id(104).toString()))
        }

        @Test
        @DisplayName("AC 2: диапазон цены и продавец сужают выдачу")
        fun filtersByPriceAndSeller() {
            val priced = ok("/products", "f[price]" to "10,20", "sort" to "price,asc")
            assertEquals(listOf(id(102).toString()), priced["items"].toList().map { it["id"].stringValue() })

            val seller = ok("/products", "f[sellerId]" to SELLER_B.toString())
            assertEquals(listOf(id(103).toString()), seller["items"].toList().map { it["id"].stringValue() })
        }

        @Test
        @DisplayName("AC 3: сортировка по цене и дате вместе со страницей")
        fun sortsAndPaginates() {
            val cheapest = ok("/products", "sort" to "price,asc", "page" to "0", "size" to "1")
            assertEquals(id(102).toString(), cheapest["items"][0]["id"].stringValue())
            assertEquals(0, cheapest["page"].asInt())
            assertEquals(1, cheapest["size"].asInt())
            assertEquals(3, cheapest["total"].asInt())

            val next = ok("/products", "sort" to "price,asc", "page" to "1", "size" to "1")
            assertEquals(id(101).toString(), next["items"][0]["id"].stringValue())

            val newest = ok("/products", "sort" to "createdAt,desc", "size" to "1")
            assertEquals(id(103).toString(), newest["items"][0]["id"].stringValue())
        }

        @Test
        @DisplayName("AC 4: некорректные параметры возвращают 400 и не игнорируются")
        fun rejectsInvalidParameters() {
            val invalid = listOf(
                listOf("f[color]" to "red"),
                listOf("f[price]" to "50,10"),
                listOf("page" to "-1"),
                listOf("sort" to "title,asc"),
            )
            for (parameters in invalid) {
                val response = send("/products", parameters)
                assertEquals(400, response.statusCode(), parameters.toString() + " " + response.body())
                assertTrue(
                    response.headers().firstValue("content-type").orElse("").startsWith("application/problem+json"),
                    response.headers().toString(),
                )
                val body = json.readTree(response.body())
                assertEquals(400, body["status"].asInt())
                assertTrue(body["detail"].stringValue().isNotBlank())
                assertTrue(body.has("timestamp"))
            }
        }
    }

    private fun ok(path: String, vararg parameters: Pair<String, String>): JsonNode {
        val response = send(path, parameters.toList())
        assertEquals(200, response.statusCode(), response.body())
        return json.readTree(response.body())
    }

    private fun send(path: String, parameters: List<Pair<String, String>> = emptyList()): HttpResponse<String> {
        val extra = parameters.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, StandardCharsets.UTF_8)}=${URLEncoder.encode(value, StandardCharsets.UTF_8)}"
        }
        val separator = when {
            extra.isEmpty() -> ""
            path.contains("?") -> "&"
            else -> "?"
        }
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/v1/catalog$path$separator$extra"))
            .GET()
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun ids(page: JsonNode): Set<String> = page["items"].toList().map { it["id"].stringValue() }.toSet()

    private fun insertCategory(id: UUID, parentId: UUID?, name: String, slug: String, sortOrder: Int, active: Boolean) {
        jdbcTemplate.update(
            "INSERT INTO catalog.categories(id, parent_id, name, slug, sort_order, is_active) VALUES (?, ?, ?, ?, ?, ?)",
            id, parentId, name, slug, sortOrder, active,
        )
    }

    private fun save(
        number: Int,
        title: String,
        description: String?,
        price: Long,
        categoryId: UUID,
        slug: String,
        sellerId: UUID,
        status: ProductStatus,
        categoryActive: Boolean,
        createdAt: Instant,
    ) {
        jdbcTemplate.update(
            "INSERT INTO catalog.products(id, seller_id, category_id, title, description, price, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            id(number), sellerId, categoryId, title, description, price, status.name, Timestamp.from(createdAt),
        )
        documents.add(
            ProductDocument(
                id = id(number).toString(),
                sellerId = sellerId.toString(),
                categoryId = categoryId.toString(),
                categorySlug = slug,
                categoryActive = categoryActive,
                status = status.name,
                title = title,
                description = description,
                price = price,
                createdAt = createdAt,
            ),
        )
    }

    private fun id(number: Int): UUID = UUID.fromString("00000000-0000-0000-0000-${number.toString().padStart(12, '0')}")

    companion object {
        private val BOOKS = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val AUTO = UUID.fromString("00000000-0000-0000-0000-000000000002")
        private val CLOSED = UUID.fromString("00000000-0000-0000-0000-000000000003")
        private val SECRET = UUID.fromString("00000000-0000-0000-0000-000000000004")
        private val SELLER_A = UUID.fromString("00000000-0000-0000-0000-000000000010")
        private val SELLER_B = UUID.fromString("00000000-0000-0000-0000-000000000011")
        private val EARLY: Instant = Instant.parse("2026-11-19T10:00:00Z")
        private val MIDDLE: Instant = Instant.parse("2026-11-19T12:00:00Z")
        private val LATE: Instant = Instant.parse("2026-11-19T14:00:00Z")

        private val authServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/v1/sellers/") { exchange ->
                val sellerId = exchange.requestURI.path.removeSuffix("/shop").substringAfterLast('/')
                val body = """{"sellerId":"$sellerId","companyName":"Магазин книг","description":"Описание магазина"}"""
                    .toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun configureAuth(registry: DynamicPropertyRegistry) {
            registry.add("catalog.auth.base-url") { "http://127.0.0.1:${authServer.address.port}" }
        }
    }
}
