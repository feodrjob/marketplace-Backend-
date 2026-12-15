package commerce.exception

/** Базовое доменное исключение модуля commerce. */
open class CommerceException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class InvalidCommerceQueryException(message: String) : CommerceException(message)

class ResourceNotFoundException(message: String) : CommerceException(message)

class CommerceAccessDeniedException(message: String) : CommerceException(message)

class BusinessConflictException(message: String) : CommerceException(message)

class ValidationBusinessException(message: String) : CommerceException(message)

class FieldValidationException(
    val details: Map<String, String>,
    message: String = "Validation failed",
) : CommerceException(message)

class CommerceDependencyException(message: String, cause: Throwable? = null) : CommerceException(message, cause)
