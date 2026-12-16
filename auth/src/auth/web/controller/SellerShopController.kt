package auth.web.controller

import auth.domain.repository.PublicSellerPage
import auth.domain.repository.SellerDirectory
import auth.domain.service.UserService
import auth.web.dto.user.SellerShopResponse
import auth.web.mapper.AuthDtoMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Отдаёт публичные данные магазинов и список продавцов.
 */
@RestController
@RequestMapping("/api/v1/sellers")
@Tag(name = "Sellers", description = "Публичные данные магазинов")
class SellerShopController(
    private val userService: UserService,
    private val mapper: AuthDtoMapper,
    private val directory: SellerDirectory,
) {
    // Поиск публичных магазинов по названию компании.
    @GetMapping
    @Operation(summary = "Поиск публичных магазинов продавцов")
    @ApiResponse(responseCode = "200", description = "Список продавцов")
    @ApiResponse(responseCode = "400", description = "Некорректные параметры запроса")
    fun listPublicSellers(@RequestParam parameters: MultiValueMap<String, String>): PublicSellerPage {
        val parsed = parseSellerDirectoryQuery(parameters)
        return directory.searchPublic(parsed.query, parsed.page, parsed.size)
    }

    // Возвращает публичные данные магазина.
    @GetMapping("/{sellerId}/shop")
    @Operation(summary = "Получить публичные данные магазина")
    @ApiResponse(responseCode = "200", description = "Магазин найден")
    @ApiResponse(responseCode = "400", description = "Некорректный UUID")
    @ApiResponse(responseCode = "404", description = "Магазин не найден")
    fun getShop(
        @PathVariable(name = "sellerId") sellerId: UUID,
    ): SellerShopResponse {
        val profile = userService.getSellerShop(sellerId)

        return mapper.toSellerShopResponse(profile)
    }
}
