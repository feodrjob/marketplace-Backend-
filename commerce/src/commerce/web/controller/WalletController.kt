package commerce.web.controller

import commerce.domain.model.CommerceActor
import commerce.domain.service.WalletService
import commerce.web.dto.BonusTransactionPageResponse
import commerce.web.dto.SelfTopUpWalletRequest
import commerce.web.dto.TopUpWalletRequest
import commerce.web.dto.WalletResponse
import commerce.web.dto.WalletTopUpResponse
import commerce.web.mapper.CommerceDtoMapper
import commerce.web.mapper.CommerceQueryMapper
import commerce.web.dto.error.ProblemResponse
import commerce.web.dto.error.ValidationProblemResponse
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = ["application/json"])
@Tag(name = "Wallet", description = "US-5.1, US-5.2: Бонусный кошелёк и история операций")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "Требуется access JWT",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
@ApiResponse(responseCode = "403", description = "Недостаточно прав",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
@ApiResponse(responseCode = "503", description = "Сервис недоступен",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
class WalletController(
    private val walletService: WalletService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @GetMapping("/wallet")
    @Operation(operationId = "getWallet", summary = "Получить текущий баланс бонусов покупателя")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    fun getWallet(@AuthenticationPrincipal actor: CommerceActor): WalletResponse =
        mapper.toWalletResponse(walletService.getWallet(actor.id))

    @GetMapping("/wallet/transactions")
    @Operation(operationId = "listWalletTransactions", summary = "Получить историю операций по бонусному счёту")
    @Parameter(name = "f[operationType]", `in` = ParameterIn.QUERY, description = "Коды операций через запятую: SELF_TOPUP, ADMIN_TOPUP, ORDER_PAYMENT, ORDER_REFUND", schema = Schema(type = "string"))
    @Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0"))
    @Parameter(name = "size", `in` = ParameterIn.QUERY,
        schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20"))
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun listWalletTransactions(
        @AuthenticationPrincipal actor: CommerceActor,
        request: HttpServletRequest,
    ): BonusTransactionPageResponse {
        val query = queryMapper.bonusTransactionQuery(request)
        return mapper.toTransactionPageResponse(walletService.listTransactions(actor.id, query))
    }

    @PostMapping("/wallet/top-up", consumes = ["application/json"])
    @Operation(operationId = "topUpOwnWallet", summary = "Пополнить свой баланс (Fake SBP)")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "409", description = "Конфликт с текущим состоянием ресурса",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "422", description = "Ошибки валидации полей",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ValidationProblemResponse::class))])
    fun topUpOwnWallet(
        @AuthenticationPrincipal actor: CommerceActor,
        @Parameter(required = true, schema = Schema(type = "string", format = "uuid"))
        @RequestHeader("Idempotency-Key", required = false) rawKey: String?,
        @RequestBody body: SelfTopUpWalletRequest,
    ): WalletTopUpResponse {
        val key = queryMapper.requireIdempotencyKey(rawKey)
        val result = walletService.selfTopUp(actor.id, key, body.amount ?: -1L, body.method)
        return mapper.toWalletTopUpResponse(result)
    }

    @PostMapping("/admin/wallets/{userId}/top-up", consumes = ["application/json"])
    @Operation(operationId = "topUpWallet", summary = "Начислить бонусы покупателю (Admin)")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "404", description = "Ресурс не найден",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "409", description = "Конфликт с текущим состоянием ресурса",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "422", description = "Ошибки валидации полей",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ValidationProblemResponse::class))])
    fun topUpWallet(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable userId: UUID,
        @Parameter(required = true, schema = Schema(type = "string", format = "uuid"))
        @RequestHeader("Idempotency-Key", required = false) rawKey: String?,
        @RequestBody body: TopUpWalletRequest,
    ): WalletTopUpResponse {
        val key = queryMapper.requireIdempotencyKey(rawKey)
        val result = walletService.adminTopUp(actor.id, userId, key, body.amount ?: -1L, body.reason)
        return mapper.toWalletTopUpResponse(result)
    }
}
