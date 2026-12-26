package media

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.containers.PostgreSQLContainer

class MediaApplicationMainTest {
    @Test
    @DisplayName("main доходит до Spring и останавливается без базы")
    fun mainStopsWhenDatabaseIsUnreachable() {
        MediaApplication()
        assertThrows(Throwable::class.java) {
            MediaApplication.main(
                arrayOf(
                    "--server.port=0",
                    "--spring.main.banner-mode=off",
                    "--media.storage.initialize-bucket=false",
                    "--media.video.ffmpeg-enabled=false",
                    "--spring.datasource.url=jdbc:postgresql://127.0.0.1:1/none?connectTimeout=1",
                    "--spring.datasource.username=none",
                    "--spring.datasource.password=none",
                    "--spring.datasource.hikari.connection-timeout=250",
                    "--spring.datasource.hikari.initialization-fail-timeout=1",
                ),
            )
        }
    }

    @Test
    @DisplayName("main поднимает media на тестовой базе и завершает контекст")
    fun mainStartsAndReturns() {
        postgres.start()
        try {
                MediaApplication::class.java.getMethod("main", Array<String>::class.java).invoke(
                null,
                arrayOf(
                    "--server.port=0",
                    "--spring.main.banner-mode=off",
                    "--media.storage.initialize-bucket=false",
                    "--media.video.ffmpeg-enabled=false",
                    "--spring.datasource.url=${postgres.jdbcUrl}",
                    "--spring.datasource.username=${postgres.username}",
                    "--spring.datasource.password=${postgres.password}",
                ),
            )
        } finally {
            closeStartedContexts()
        }
    }

    companion object {
        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine")

        private fun closeStartedContexts() {
            val hookField = SpringApplication::class.java.getDeclaredField("shutdownHook")
            hookField.isAccessible = true
            val hook = hookField.get(null)
            val contextsField = hook.javaClass.getDeclaredField("contexts")
            contextsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val contexts = (contextsField.get(hook) as Set<ConfigurableApplicationContext>).toList()
            contexts.forEach { context ->
                if (context.isActive) {
                    context.close()
                }
            }
        }
    }
}
