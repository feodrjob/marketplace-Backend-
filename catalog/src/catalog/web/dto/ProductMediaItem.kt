package catalog.web.dto

import io.swagger.v3.oas.annotations.media.Schema
import java.util.UUID

data class MediaVariantsResponse(
    val thumb: String? = null,
    val card: String? = null,
    val full: String? = null,
    val poster: String? = null,
    val original: String? = null,
)

@Schema(description = "Элемент медиа-слайдера товара (MAR-98)")
data class ProductMediaItem(
    val mediaId: UUID,
    val sortOrder: Int,
    val kind: String = "IMAGE",
    val contentType: String = "image/webp",
    val posterUrl: String? = null,
    val variants: MediaVariantsResponse? = null,
)
