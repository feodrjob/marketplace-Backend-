package commerce.web.controller

import commerce.domain.service.WalletService
import commerce.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Открывает бонусный счёт покупателя при регистрации (US-1.1). */
@Hidden
@RestController
@RequestMapping("/internal/wallets")
class InternalWalletController(
    private val walletService: WalletService,
    @param:Value("\${commerce.internal.token:}") private val token: String,
) {
    @PutMapping("/{buyerId}")
    fun openWallet(
        @PathVariable buyerId: UUID,
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
    ): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse(
                    type = "about:blank",
                    title = "Forbidden",
                    status = 403,
                    detail = "Internal service token required",
                    instance = "/internal/wallets/$buyerId",
                    timestamp = Instant.now(),
                ),
            )
        }
        walletService.openWallet(buyerId)
        return ResponseEntity.noContent().build<Void>()
    }
}
