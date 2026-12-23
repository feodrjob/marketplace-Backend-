package media.web.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import media.domain.model.MediaActor
import media.domain.service.MediaService
import media.web.dto.*
import media.web.mapper.MediaDtoMapper
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*
import java.util.UUID

/** Принимает метаданные; бинарный PUT клиент отправляет напрямую в MinIO. */
@RestController
@RequestMapping("/api/v1/media", produces = ["application/json"])
@Tag(name = "Media", description = "Изображения товаров US-3.1")
@ApiResponses(
    ApiResponse(responseCode = "400", description = "Некорректный JSON, UUID или параметры файла", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    ApiResponse(responseCode = "503", description = "Зависимость Media недоступна", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
)
class MediaController(private val service: MediaService, private val mapper: MediaDtoMapper) {
    @PostMapping("/upload", consumes = ["application/json"])
    @Operation(operationId = "initiateMediaUpload", summary = "Получить ссылку PUT на 15 минут", security = [SecurityRequirement(name = "bearerAuth")])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Создан PENDING файл и ссылка загрузки"),
        ApiResponse(responseCode = "401", description = "Нужен access JWT", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "403", description = "Нужна роль SELLER или ADMIN", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "413", description = "Файл больше 10 MiB", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "415", description = "Разрешены JPEG, PNG, WEBP", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun upload(@Valid @RequestBody request: UploadRequest, @AuthenticationPrincipal actor: MediaActor): UploadResponse =
        mapper.toResponse(service.initiate(mapper.toCommand(request), actor))

    @PostMapping("/{mediaId}/confirm")
    @Operation(operationId = "confirmMediaUpload", summary = "Проверить объект в MinIO и подтвердить загрузку", security = [SecurityRequirement(name = "bearerAuth")])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "CONFIRMED; повторное подтверждение возвращает тот же результат"),
        ApiResponse(responseCode = "401", description = "Нужен access JWT", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "403", description = "Только автор или ADMIN", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "404", description = "Метаданные или объект в MinIO не найдены", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "413", description = "Объект больше 10 MiB", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "415", description = "Тип или сигнатура файла не соответствуют изображению", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun confirm(@PathVariable mediaId: UUID, @AuthenticationPrincipal actor: MediaActor): ConfirmResponse =
        mapper.toConfirmedResponse(service.confirm(mediaId, actor))

    @GetMapping("/{mediaId}")
    @Operation(operationId = "getMedia", summary = "Получить публичные метаданные изображения")
    @ApiResponses(ApiResponse(responseCode = "200", description = "Метаданные без автора и ключа хранилища"), ApiResponse(responseCode = "404", description = "Изображение не найдено", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]))
    fun get(@PathVariable mediaId: UUID): MediaResponse = mapper.toResponse(service.find(mediaId))

    @PostMapping("/batch", consumes = ["application/json"])
    @Operation(operationId = "getMediaBatch", summary = "Получить метаданные нескольких медиафайлов одним запросом")
    fun batch(@Valid @RequestBody request: MediaBatchRequest): MediaBatchResponse =
        MediaBatchResponse(service.findBatch(request.mediaIds).map(mapper::toResponse))

    @DeleteMapping("/{mediaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "deleteMedia", summary = "Удалить неиспользуемое изображение", security = [SecurityRequirement(name = "bearerAuth")])
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Метаданные и файл удалены", content = [Content()]),
        ApiResponse(responseCode = "401", description = "Нужен access JWT", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "403", description = "Только автор или ADMIN", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "404", description = "Изображение не найдено", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "409", description = "Изображение используется хотя бы одним товаром", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun delete(@PathVariable mediaId: UUID, @AuthenticationPrincipal actor: MediaActor) = service.delete(mediaId, actor)
}
