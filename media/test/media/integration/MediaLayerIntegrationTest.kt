package media.integration

import com.sun.net.httpserver.HttpServer
import io.minio.*
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import media.MediaApplication
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.ImageFromDockerfile
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.*
import java.nio.file.Path
import java.time.Instant
import java.util.*
import java.util.concurrent.CompletableFuture

/** Настоящие PostgreSQL, MinIO, HTTP и JWT; Catalog контролируется для проверки сбоев. */
@SpringBootTest(classes = [MediaApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MediaLayerIntegrationTest {
    @LocalServerPort private var port: Int = 0
    @Autowired private lateinit var jdbc: JdbcTemplate
    @Autowired private lateinit var files: media.domain.repository.MediaRepository
    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()
    private val owner = UUID.randomUUID()
    private val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a0uUAAAAASUVORK5CYII=")

    @BeforeEach fun reset() {
        used = false; usageStatus = 200
        jdbc.execute("TRUNCATE media.media_files")
    }

    @Test fun uploadsConfirmsReadsAndDeletesRealObject() {
        val lifecycle = storage.getBucketLifecycle(GetBucketLifecycleArgs.builder().bucket("marketplace-media").build())
        assertEquals("pending/", lifecycle.rules().single().filter().prefix())
        assertEquals(1, lifecycle.rules().single().expiration().days())
        val ticket = initiate()
        val id = ticket["mediaId"].asText()
        val pending = call("GET", "/$id")
        assertTrue(json.readTree(pending.body())["publicUrl"].isNull)
        assertEquals(404, call("POST", "/$id/confirm", token = token()).statusCode())
        put(ticket["uploadUrl"].asText(), png)
        assertEquals(403, call("POST", "/$id/confirm", token = token(UUID.randomUUID())).statusCode())
        val confirm = call("POST", "/$id/confirm", token = token())
        assertEquals(200, confirm.statusCode(), confirm.body())
        val result = json.readTree(confirm.body())
        assertEquals("CONFIRMED", result["status"].asText())
        val publicUrl = result["publicUrl"].asText()
        assertArrayEquals(png, http.send(HttpRequest.newBuilder(URI(publicUrl)).GET().build(), HttpResponse.BodyHandlers.ofByteArray()).body())
        assertEquals(result, json.readTree(call("POST", "/$id/confirm", token = token()).body()))
        // Повторный PUT по ещё живому билету не меняет подтверждённое публичное изображение.
        put(ticket["uploadUrl"].asText(), byteArrayOf(1, 2, 3))
        assertArrayEquals(png, http.send(HttpRequest.newBuilder(URI(publicUrl)).GET().build(), HttpResponse.BodyHandlers.ofByteArray()).body())
        assertEquals(403, call("DELETE", "/$id", token = token(UUID.randomUUID())).statusCode())
        used = true
        assertEquals(409, call("DELETE", "/$id", token = token()).statusCode())
        used = false; usageStatus = 500
        val failed = call("DELETE", "/$id", token = token())
        assertEquals(503, failed.statusCode(), failed.body())
        assertEquals(200, call("GET", "/$id").statusCode())
        assertEquals(200, http.send(HttpRequest.newBuilder(URI(publicUrl)).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode())
        usageStatus = 200
        assertEquals(204, call("DELETE", "/$id", token = token(UUID.randomUUID(), admin = true)).statusCode())
        assertEquals(404, call("GET", "/$id").statusCode())
        assertEquals(404, http.send(HttpRequest.newBuilder(URI(publicUrl)).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode())
    }

    @Test fun validatesDeclaredAndActualImageData() {
        assertEquals(413, call("POST", "/upload", """{"fileName":"x.png","contentType":"image/png","sizeBytes":10485761}""", token()).statusCode())
        assertEquals(415, call("POST", "/upload", """{"fileName":"x.svg","contentType":"image/svg+xml","sizeBytes":10}""", token()).statusCode())
        assertEquals(400, call("POST", "/upload", """{"fileName":"../x.png","contentType":"image/png","sizeBytes":10}""", token()).statusCode())
        val badSize = initiate()
        put(badSize["uploadUrl"].asText(), png + byteArrayOf(0))
        assertEquals(400, call("POST", "/${badSize["mediaId"].asText()}/confirm", token = token()).statusCode())
        val badType = initiate()
        put(badType["uploadUrl"].asText(), ByteArray(png.size))
        assertEquals(415, call("POST", "/${badType["mediaId"].asText()}/confirm", token = token()).statusCode())
        val expired = initiate()
        jdbc.update("UPDATE media.media_files SET expires_at = now() - interval '1 minute' WHERE id = ?", UUID.fromString(expired["mediaId"].asText()))
        assertEquals(400, call("POST", "/${expired["mediaId"].asText()}/confirm", token = token()).statusCode())
    }

    @Test fun serializesConcurrentConfirmation() {
        val ticket = initiate()
        put(ticket["uploadUrl"].asText(), png)
        val path = "/${ticket["mediaId"].asText()}/confirm"
        val first = CompletableFuture.supplyAsync { call("POST", path, token = token()) }
        val second = CompletableFuture.supplyAsync { call("POST", path, token = token()) }
        assertEquals(200, first.get().statusCode())
        assertEquals(first.get().body(), second.get().body())
    }

    @Test fun protectsInternalLookupAndReturnsOwnerOnlyToCatalog() {
        val id = initiate()["mediaId"].asText()
        fun lookup(secret: String?): HttpResponse<String> {
            val builder = HttpRequest.newBuilder(URI("http://localhost:$port/internal/media/lookup"))
                .header("Content-Type", "application/json")
            if (secret != null) builder.header("X-Internal-Token", secret)
            return http.send(builder.POST(HttpRequest.BodyPublishers.ofString("""{"ids":["$id"]}""")).build(), HttpResponse.BodyHandlers.ofString())
        }
        assertEquals(403, lookup(null).statusCode())
        assertEquals(403, lookup("wrong").statusCode())
        val response = lookup("integration-secret")
        assertEquals(200, response.statusCode(), response.body())
        assertEquals(owner.toString(), json.readTree(response.body())["items"][0]["ownerId"].asText())
        assertEquals("PENDING", json.readTree(response.body())["items"][0]["status"].asText())
        assertFalse(json.readTree(call("GET", "/$id").body()).has("ownerId"))
        val denied = http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/unknown")).header("Authorization", "Bearer ${token()}").GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, denied.statusCode(), denied.body())
        media.config.MediaDomainConfig().objectStorage(endpoint, endpoint, "minioadmin", "minioadmin", "coverage-bucket", true)
        val legacy = UUID.randomUUID()
        jdbc.update("ALTER TABLE media.media_files ALTER COLUMN kind DROP NOT NULL")
        jdbc.update("ALTER TABLE media.media_files ALTER COLUMN purpose DROP NOT NULL")
        jdbc.update(
            """INSERT INTO media.media_files(id, owner_id, file_name, content_type, size_bytes, status, public_url, kind, purpose, created_at, expires_at)
               VALUES (?, ?, 'legacy.png', 'image/png', 8, 'PENDING', NULL, NULL, NULL, now(), now() + interval '10 minutes')""",
            legacy, owner,
        )
        assertEquals(200, call("GET", "/$legacy").statusCode())
        jdbc.update("DELETE FROM media.media_files WHERE id=?", legacy)
        jdbc.update("ALTER TABLE media.media_files ALTER COLUMN kind SET NOT NULL")
        jdbc.update("ALTER TABLE media.media_files ALTER COLUMN purpose SET NOT NULL")
        val batch = call("POST", "/batch", """{"mediaIds":["$id"]}""")
        assertEquals(200, batch.statusCode(), batch.body())
        assertThrows(media.exception.MediaException::class.java) {
            files.withLocked(UUID.randomUUID()) { it }
        }
    }

    private fun initiate(): tools.jackson.databind.JsonNode {
        val response = call("POST", "/upload", """{"fileName":"photo.png","contentType":"image/png","sizeBytes":${png.size}}""", token())
        assertEquals(200, response.statusCode(), response.body())
        return json.readTree(response.body())
    }

    private fun put(url: String, data: ByteArray) {
        val response = http.send(HttpRequest.newBuilder(URI(url)).header("Content-Type", "image/png").PUT(HttpRequest.BodyPublishers.ofByteArray(data)).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode(), response.body())
    }

    private fun call(method: String, path: String, body: String? = null, token: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/media$path"))
        if (token != null) request.header("Authorization", "Bearer $token")
        if (body != null) request.header("Content-Type", "application/json")
        return http.send(request.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun token(id: UUID = owner, admin: Boolean = false): String = Jwts.builder().subject(id.toString()).issuer("marketplace_auth")
        .claim("role", if (admin) "ROLE_ADMIN" else "ROLE_SELLER").claim("token_use", "ACCESS").expiration(Date.from(Instant.now().plusSeconds(120)))
        .signWith(Keys.hmacShaKeyFor("marketplace-auth-default-secret-key-for-development-32bytes!".toByteArray())).compact()

    companion object {
        private val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine").apply { start() }
        private val minioImage = ImageFromDockerfile("marketplace-minio:release-2025-10-15", false)
            .withFileFromPath("Dockerfile", Path.of(System.getProperty("media.test.minio.dockerfile", "../infra/minio/Dockerfile")))
        private val minio = GenericContainer<Nothing>(minioImage).apply {
            withEnv("MINIO_ROOT_USER", "minioadmin"); withEnv("MINIO_ROOT_PASSWORD", "minioadmin")
            withCommand("server", "/data"); withExposedPorts(9000)
            waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000)); start()
        }
        private val endpoint = "http://${minio.host}:${minio.getMappedPort(9000)}"
        private val storage = MinioClient.builder().endpoint(endpoint).credentials("minioadmin", "minioadmin").build().apply {
            makeBucket(MakeBucketArgs.builder().bucket("marketplace-media").build())
            setBucketPolicy(SetBucketPolicyArgs.builder().bucket("marketplace-media").config("""{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":"*","Action":["s3:GetObject"],"Resource":["arn:aws:s3:::marketplace-media/images/*"]}]}""").build())
        }
        @Volatile private var used = false
        @Volatile private var usageStatus = 200
        private val catalog = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/internal/media/") { exchange ->
                val code = if (exchange.requestHeaders.getFirst("X-Internal-Token") == "integration-secret") usageStatus else 403
                val body = """{"inUse":$used}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(code, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }; start()
        }
        @JvmStatic @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("media.storage.endpoint") { endpoint }
            registry.add("media.storage.public-endpoint") { endpoint }
            registry.add("media.storage.initialize-bucket") { "true" }
            registry.add("media.catalog.base-url") { "http://127.0.0.1:${catalog.address.port}" }
            registry.add("media.catalog.internal-token") { "integration-secret" }
        }
    }
}
