package media.config

import media.domain.repository.MediaRepository
import media.domain.repository.ObjectStorage
import media.domain.repository.ProductImageUsage
import media.domain.service.MediaVariantBuilder
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class MediaDomainConfigTest {
    @Test
    @DisplayName("Конфиг Media собирает варианты, ffmpeg и хранилище без бакета")
    fun buildsBeansWithoutBucketInit() {
        val config = MediaDomainConfig()
        assertNotNull(config.mediaVariantBuilder("", "", ""))
        val executor = config.mediaTranscodeExecutor()
        val service = config.mediaService(
            mock(MediaRepository::class.java),
            mock(ObjectStorage::class.java),
            mock(ProductImageUsage::class.java),
            MediaVariantBuilder(),
            executor,
            true,
            30,
        )
        assertNotNull(service)
        config.mediaService(
            mock(MediaRepository::class.java),
            mock(ObjectStorage::class.java),
            mock(ProductImageUsage::class.java),
            MediaVariantBuilder(),
            executor,
            false,
            60,
        )
        executor.shutdown()
        assertNotNull(
            config.objectStorage(
                "http://127.0.0.1:1",
                "http://127.0.0.1:1",
                "key",
                "secret",
                "bucket",
                false,
            ),
        )
        assertNotNull(config.catalogClient("http://127.0.0.1:1"))
        assertNotNull(SecurityConfig().corsConfigurationSource("http://localhost:5173, ,http://localhost:3000"))
    }
}
