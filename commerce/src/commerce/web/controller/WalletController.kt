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
import io.swagger.v3.oas.annotations.Operation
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
class WalletController(
    private val walletService: WalletService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @GetMapping("/wallet")
    @Operation(operationId = "getWallet", summary = "Получить текущий баланс бонусов покупателя")
    fun getWallet(@AuthenticationPrincipal actor: CommerceActor): WalletResponse =
        mapper.toWalletResponse(walletService.getWallet(actor.id))

    @GetMapping("/wallet/transactions")
    @Operation(operationId = "listWalletTransactions", summary = "Получить историю операций по бонусному счёту")
    fun listWalletTransactions(
        @AuthenticationPrincipal actor: CommerceActor,
        request: HttpServletRequest,
    ): BonusTransactionPageResponse {
        val query = queryMapper.bonusTransactionQuery(request)
        return mapper.toTransactionPageResponse(walletService.listTransactions(actor.id, query))
    }

    @PostMapping("/wallet/top-up", consumes = ["application/json"])
    @Operation(operationId = "topUpOwnWallet", summary = "Пополнить свой баланс (Fake SBP)")
    fun topUpOwnWallet(
        @AuthenticationPrincipal actor: CommerceActor,
        @RequestHeader("Idempotency-Key", required = false) rawKey: String?,
        @RequestBody body: SelfTopUpWalletRequest,
    ): WalletTopUpResponse {
        val key = queryMapper.requireIdempotencyKey(rawKey)
        val result = walletService.selfTopUp(actor.id, key, body.amount ?: -1L, body.method)
        return mapper.toWalletTopUpResponse(result)
    }

    @PostMapping("/admin/wallets/{userId}/top-up", consumes = ["application/json"])
    @Operation(operationId = "topUpWallet", summary = "Начислить бонусы покупателю (Admin)")
    fun topUpWallet(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable userId: UUID,
        @RequestHeader("Idempotency-Key", required = false) rawKey: String?,
        @RequestBody body: TopUpWalletRequest,
    ): WalletTopUpResponse {
        val key = queryMapper.requireIdempotencyKey(rawKey)
        val result = walletService.adminTopUp(actor.id, userId, key, body.amount ?: -1L, body.reason)
        return mapper.toWalletTopUpResponse(result)
    }
}
