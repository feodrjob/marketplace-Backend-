package commerce.common.enums

import io.swagger.v3.oas.annotations.media.Schema

@Schema(enumAsRef = true)
enum class OrderStatus {
    PAID,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
}

@Schema(enumAsRef = true)
enum class BonusOperationType {
    SELF_TOPUP,
    ADMIN_TOPUP,
    ORDER_PAYMENT,
    ORDER_REFUND,
}

enum class TopUpMethod {
    FAKE_SBP,
}

enum class IdempotencyOperation {
    CHECKOUT,
    SELF_TOPUP,
    ADMIN_TOPUP,
}

enum class CommerceRole {
    BUYER,
    SELLER,
    ADMIN,
}

enum class CartProductStatus {
    ACTIVE,
    HIDDEN,
    ARCHIVED,
    DELETED,
}
