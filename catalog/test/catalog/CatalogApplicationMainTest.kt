package catalog

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.containers.PostgreSQLContainer

class CatalogApplicationMainTest {
    @Test
    @DisplayName("main доходит до Spring и останавливается без базы")
    fun mainStopsWhenDatabaseIsUnreachable() {
        CatalogApplication()
        assertThrows(Throwable::class.java) {
            CatalogApplication.main(
                arrayOf(
                    "--server.port=0",
                    "--spring.main.banner-mode=off",
                    "--catalog.search.initialize-on-startup=false",
                    "--catalog.search.sync-enabled=false",
                    "--spring.elasticsearch.uris=http://127.0.0.1:1",
                    "--spring.elasticsearch.connection-timeout=200ms",
                    "--spring.elasticsearch.socket-timeout=200ms",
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
    @DisplayName("main поднимает каталог на тестовой базе и завершает контекст")
    fun mainStartsAndReturns() {
        postgres.start()
        try {
            CatalogApplication::class.java.getMethod("main", Array<String>::class.java).invoke(
                null,
                arrayOf(
                    "--server.port=0",
                    "--spring.main.banner-mode=off",
                    "--catalog.search.initialize-on-startup=false",
                    "--catalog.search.sync-enabled=false",
                    "--spring.datasource.url=${schemaUrl()}",
                    "--spring.datasource.username=${postgres.username}",
                    "--spring.datasource.password=${postgres.password}",
                    "--spring.jpa.hibernate.ddl-auto=validate",
                    "--spring.jpa.properties.hibernate.default_schema=catalog",
                    "--spring.jpa.open-in-view=false",
                ),
            )
        } finally {
            closeStartedContexts()
        }
    }

    companion object {
        private val postgres: PostgreSQLContainer<*> = PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("marketplace")
            .withUsername("postgres")
            .withPassword("postgres")

        private fun schemaUrl(): String {
            val url = postgres.jdbcUrl
            return if (url.contains("?")) "$url&currentSchema=catalog,public" else "$url?currentSchema=catalog,public"
        }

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
