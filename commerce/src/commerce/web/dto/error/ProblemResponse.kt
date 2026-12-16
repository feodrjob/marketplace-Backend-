package commerce.web.dto.error

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(
    description = "Ошибка в формате RFC 7807 / RFC 9457 Problem Details",
    requiredProperties = ["type", "title", "status", "detail", "instance", "timestamp"],
)
data class ProblemResponse(
    @field:Schema(format = "uri-reference") val type: String,
    val title: String,
    val status: Int,
    val detail: String,
    @field:Schema(format = "uri-reference") val instance: String,
    val timestamp: Instant,
)

@Schema(
    description = "Ошибка валидации полей запроса (422 Unprocessable Entity)",
    requiredProperties = ["type", "title", "status", "detail", "details", "instance", "timestamp"],
)
data class ValidationProblemResponse(
    val type: String = "ValidationError",
    val title: String = "Unprocessable Entity",
    val status: Int = 422,
    val detail: String = "Validation failed",
    val details: Map<String, String>,
    val instance: String,
    val timestamp: Instant,
)
