package media.web

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import media.MediaApplication
import media.domain.model.*
import media.domain.service.MediaService
import media.exception.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.context.annotation.Configuration
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.*
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.*

/** Настоящий HTTP и SecurityFilterChain с контролируемым портом бизнес-слоя. */
@SpringBootTest(classes = [MediaControllerTest.Fixture::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MediaControllerTest {
    @LocalServerPort private var port: Int = 0
    @Autowired private lateinit var service: RecordingService
    private val client = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()
    private val id = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val payload = """{"fileName":"photo.png","contentType":"image/png","sizeBytes":68}"""

    @BeforeEach fun reset() { service.failure = null; service.actor = null }

    @Test fun requiresAccessToken() {
        assertProblem(401, call("POST", "/upload", payload))
        assertProblem(401, call("POST", "/upload", payload, token(use = "REFRESH")))
        assertProblem(401, call("POST", "/upload", payload, token(expires = Instant.now().minusSeconds(10))))
        assertProblem(401, call("POST", "/upload", payload, token(issuer = "other")))
        assertProblem(401, call("POST", "/upload", payload, "broken"))
        assertProblem(401, call("POST", "/upload", payload, token(secret = "another-secret-key-for-development-at-least-32bytes!")))
        assertProblem(401, call("POST", "/$id/confirm"))
        assertProblem(401, call("DELETE", "/$id"))
    }

    @Test fun mapsRequestsAndPrincipalAndReturnsExactContract() {
        val response = call("POST", "/upload", payload, token())
        assertEquals(200, response.statusCode())
        assertEquals(setOf("mediaId", "kind", "uploadUrl", "expiresAt"), json.readTree(response.body()).propertyNames().toSet())
        assertEquals(MediaActor(id, media.domain.model.MediaRole.SELLER), service.actor)
        assertEquals(UploadCommand("photo.png", "image/png", 68), service.command)
        val confirmed = call("POST", "/$id/confirm", token = token("ROLE_ADMIN"))
        assertEquals(200, confirmed.statusCode())
        assertEquals(setOf("id", "kind", "publicUrl", "posterUrl", "variants", "status"), json.readTree(confirmed.body()).propertyNames().toSet())
        assertTrue(service.actor!!.admin)
        assertEquals(204, call("DELETE", "/$id", token = token()).statusCode())
    }

    @Test fun returnsBatchMetadata() {
        val response = call("POST", "/batch", """{"mediaIds":["$id"]}""")
        assertEquals(200, response.statusCode(), response.body())
        assertEquals(id.toString(), json.readTree(response.body())["items"][0]["id"].asText())
    }

    @Test fun returnsPublicMetadataWithoutInternalFields() {
        val response = call("GET", "/$id")
        assertEquals(200, response.statusCode())
        val body = json.readTree(response.body())
        assertEquals(
            setOf("id", "kind", "purpose", "fileName", "contentType", "sizeBytes", "width", "height", "durationSeconds", "publicUrl", "posterUrl", "variants", "status", "failureReason"),
            body.propertyNames().toSet(),
        )
        assertTrue(body["publicUrl"].isNull)
    }

    @Test fun rejectsMalformedRequestsBeforeCallingBusinessLayer() {
        for (body in listOf("{}", "{", payload.replace("68", "0"), payload.replace("photo.png", " "))) {
            assertProblem(400, call("POST", "/upload", body, token()))
        }
        assertProblem(400, call("GET", "/not-a-uuid"))
        assertProblem(415, call("POST", "/upload", payload, token(), "multipart/form-data"))
        assertNull(service.actor)
    }

    @Test fun mapsBusinessFailuresToProblemDetails() {
        val expected = mapOf(MediaError.INVALID_REQUEST to 400, MediaError.FORBIDDEN to 403, MediaError.NOT_FOUND to 404,
            MediaError.IN_USE to 409, MediaError.TOO_LARGE to 413, MediaError.UNSUPPORTED_TYPE to 415, MediaError.UNAVAILABLE to 503)
        for ((error, status) in expected) {
            service.failure = MediaException(error, "scenario failed")
            assertProblem(status, call("POST", "/$id/confirm", token = token()))
        }
    }

    @Test fun publishesOpenApiAndSwagger() {
        val response = client.send(HttpRequest.newBuilder(URI("http://localhost:$port/v3/api-docs")).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode())
        val paths = json.readTree(response.body())["paths"]
        assertEquals(
            setOf("/api/v1/media/upload", "/api/v1/media/batch", "/api/v1/media/{mediaId}", "/api/v1/media/{mediaId}/confirm"),
            paths.propertyNames().toSet(),
        )
        assertTrue(paths["/api/v1/media/{mediaId}"]["get"]["security"] == null)
        assertTrue(paths["/api/v1/media/upload"]["post"]["requestBody"]["content"].has("application/json"))
        for (path in paths) {
            for (operation in path) {
                for ((code, response) in operation["responses"].properties()) {
                    if (code.toInt() >= 400) {
                        assertEquals("#/components/schemas/ProblemResponse",
                            response["content"]["application/problem+json"]["schema"]["\$ref"].stringValue())
                    }
                }
            }
        }
        val yaml = client.send(HttpRequest.newBuilder(URI("http://localhost:$port/v3/api-docs.yaml")).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, yaml.statusCode())
        val output = Path.of("build/generated/openapi/media.yaml")
        Files.createDirectories(output.parent)
        Files.writeString(output, yaml.body())
        val swagger = client.send(HttpRequest.newBuilder(URI("http://localhost:$port/swagger-ui/index.html")).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, swagger.statusCode())
    }

    @Test fun acceptsBrowserPreflightForConfiguredOrigin() {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/media/upload"))
            .header("Origin", "http://localhost:5173").header("Access-Control-Request-Method", "POST")
            .header("Access-Control-Request-Headers", "authorization,content-type").method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode())
        assertEquals("http://localhost:5173", response.headers().firstValue("Access-Control-Allow-Origin").orElse(""))
    }

    private fun assertProblem(status: Int, response: HttpResponse<String>) {
        assertEquals(status, response.statusCode(), response.body())
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"))
        val body = json.readTree(response.body())
        assertEquals(status, body["status"].asInt())
        for (field in listOf("type", "title", "detail", "instance", "timestamp")) assertTrue(body.has(field), field)
    }

    private fun call(method: String, path: String, body: String? = null, token: String? = null, contentType: String = "application/json"): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/media$path"))
        if (token != null) builder.header("Authorization", "Bearer $token")
        if (body != null) builder.header("Content-Type", contentType)
        return client.send(builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun token(role: String = "ROLE_SELLER", use: String = "ACCESS", expires: Instant = Instant.now().plusSeconds(120), issuer: String = "marketplace_auth",
        secret: String = "marketplace-auth-default-secret-key-for-development-32bytes!"): String = Jwts.builder()
        .subject(id.toString()).issuer(issuer).claim("role", role).claim("token_use", use)
        .expiration(Date.from(expires)).signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(excludeName = ["org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration", "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"])
    @Import(media.web.controller.MediaController::class, media.web.mapper.MediaDtoMapper::class,
        media.web.exception.GlobalExceptionHandler::class, media.web.security.JwtAuthenticationFilter::class,
        media.config.SecurityConfig::class, media.config.OpenApiConfig::class)
    class Fixture { @Bean fun recordingService() = RecordingService() }

    class RecordingService : MediaService {
        var failure: MediaException? = null
        var actor: MediaActor? = null
        var command: UploadCommand? = null
        private val id = UUID.fromString("00000000-0000-0000-0000-000000000001")
        override fun initiate(command: UploadCommand, actor: MediaActor): UploadTicket {
            failure?.let { throw it }; this.actor = actor; this.command = command
            return UploadTicket(id, "http://storage/presigned", Instant.now().plusSeconds(900))
        }
        override fun find(id: UUID): MediaMetadata { failure?.let { throw it }; return MediaMetadata(id, "photo.png", "image/png", 68, null, MediaStatus.PENDING) }
        override fun confirm(id: UUID, actor: MediaActor): MediaMetadata {
            failure?.let { throw it }; this.actor = actor
            return find(id).copy(publicUrl = "http://storage/images/$id", status = MediaStatus.CONFIRMED)
        }
        override fun delete(id: UUID, actor: MediaActor) { failure?.let { throw it }; this.actor = actor }
    }
}
