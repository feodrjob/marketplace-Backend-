package media.domain.service

import media.domain.model.MediaKind
import media.domain.model.MediaVariants
import java.util.Base64

/**
 * Строит адаптивные URL для изображений (через imgproxy, если настроен)
 * и видео (original + poster).
 */
class MediaVariantBuilder(
    private val imgproxyBaseUrl: String = "",
) {
    private val base = imgproxyBaseUrl.trim().trimEnd('/')

    fun build(kind: MediaKind, publicUrl: String?, posterUrl: String? = null): MediaVariants? {
        if (publicUrl == null) return null
        if (kind == MediaKind.VIDEO) {
            return MediaVariants(
                thumb = posterUrl,
                card = posterUrl,
                full = publicUrl,
                poster = posterUrl,
                original = publicUrl,
            )
        }
        if (base.isEmpty()) {
            return MediaVariants(
                thumb = publicUrl,
                card = publicUrl,
                full = publicUrl,
                poster = null,
                original = publicUrl,
            )
        }
        val encodedSource = Base64.getUrlEncoder().withoutPadding().encodeToString(publicUrl.toByteArray(Charsets.UTF_8))
        return MediaVariants(
            thumb = "$base/insecure/rs:fit:320:320/q:80/$encodedSource.webp",
            card = "$base/insecure/rs:fit:720:720/q:82/$encodedSource.webp",
            full = "$base/insecure/rs:fit:1600:1600/q:85/$encodedSource.webp",
            poster = null,
            original = publicUrl,
        )
    }
}
