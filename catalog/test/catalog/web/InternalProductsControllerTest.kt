package catalog.web

import catalog.common.enums.ProductStatus
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerShop
import catalog.domain.service.InternalProductValidationService
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.web.controller.InternalProductsController
import catalog.web.exception.GlobalExceptionHandler
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Instant
import java.util.UUID

class InternalProductsControllerTest {
    private lateinit var mockMvc: MockMvc
    private val productId = UUID.randomUUID()
    private val sellerId = UUID.randomUUID()
    private val mediaId = UUID.randomUUID()
    private val categoryId = UUID.randomUUID()
    private val token = "test-internal-token"

    @BeforeEach
    fun setUp() {
        val products = InMemoryProductRepository()
        val categories = InMemoryCategoryRepository()
        val shops = InMemorySellerShopLookup()

        categories.save(CategoryModel(categoryId, null, "Книги", "books", 0, true))
        shops.save(SellerShop(sellerId, "Магазин", null))
        val now = Instant.parse("2026-12-01T00:00:00Z")
        products.save(
            ProductModel(
                id = productId,
                sellerId = sellerId,
                categoryId = categoryId,
                title = "Товар",
                description = null,
                price = 1200,
                status = ProductStatus.ACTIVE,
                stock = 5,
                images = listOf(ProductImageRef(productId, mediaId, 0)),
                createdAt = now,
                updatedAt = now,
            ),
        )

        val service = InternalProductValidationService(products, categories, shops, storedProducts = products)
        val controller = InternalProductsController(service, token)
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .build()
    }

    @Test
    fun rejectsMissingOrInvalidInternalToken() {
        mockMvc.perform(
            post("/internal/products/validate-batch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"productIds":["$productId"]}"""),
        )
            .andExpect(status().isForbidden)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))

        mockMvc.perform(
            post("/internal/products/validate-batch")
                .header("X-Internal-Token", "wrong-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"productIds":["$productId"]}"""),
        )
            .andExpect(status().isForbidden)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun returnsBadRequestWhenProductIdsMissingOrContainsNull() {
        mockMvc.perform(
            post("/internal/products/validate-batch")
                .header("X-Internal-Token", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{}"""),
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))

        mockMvc.perform(
            post("/internal/products/validate-batch")
                .header("X-Internal-Token", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"productIds":[null]}"""),
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun validatesBatchWithValidToken() {
        mockMvc.perform(
            post("/internal/products/validate-batch")
                .header("X-Internal-Token", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"productIds":["$productId"]}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].productId").value(productId.toString()))
            .andExpect(jsonPath("$.items[0].sellerId").value(sellerId.toString()))
            .andExpect(jsonPath("$.items[0].companyName").value("Магазин"))
            .andExpect(jsonPath("$.items[0].title").value("Товар"))
            .andExpect(jsonPath("$.items[0].price").value(1200))
            .andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
            .andExpect(jsonPath("$.items[0].available").value(true))
            .andExpect(jsonPath("$.items[0].imageMediaId").value(mediaId.toString()))
    }
}
