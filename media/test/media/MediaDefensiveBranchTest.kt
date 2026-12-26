package media

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import media.DAO.repositoryImpl.MediaRepositoryImpl
import media.DAO.repositoryImpl.ProductImageUsageImpl
import media.domain.model.MediaActor
import media.domain.model.MediaFile
import media.domain.model.MediaKind
import media.domain.model.MediaMetadata
import media.domain.model.MediaPurpose
import media.domain.model.MediaRole
import media.domain.model.MediaStatus
import media.domain.model.UploadCommand
import media.domain.repository.MediaRepository
import media.domain.repository.ObjectStorage
import media.domain.repository.ProductImageUsage
import media.domain.repository.StoredObject
import media.domain.service.MediaServiceImpl
import media.domain.service.MediaVariantBuilder
import media.domain.service.VideoTranscoder
import media.exception.MediaError
import media.exception.MediaException
import media.infrastructure.video.FfmpegVideoTranscoder
import media.web.exception.GlobalExceptionHandler
import media.web.security.JwtAuthenticationFilter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.anything
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.lang.reflect.Proxy
import java.nio.file.Path
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Ветки media на неполных данных: старые строки базы, пустые ответы Catalog и чужие сигнатуры файлов. */
class MediaDefensiveBranchTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val mediaId = UUID.fromString("00000000-0000-0000-0000-000000000201")
    private val seller = MediaActor(UUID.fromString("00000000-0000-0000-0000-000000000010"), MediaRole.SELLER)

    @Test
    @DisplayName("Строка без kind и purpose читается со значениями по умолчанию")
    fun repositoryReadsLegacyAndFullRows() {
        val legacy = repository(row("video/mp4")).find(mediaId)!!.metadata
        assertEquals(MediaKind.VIDEO, legacy.kind)
        assertEquals(MediaPurpose.PRODUCT, legacy.purpose)
        assertNull(legacy.width)
        assertNull(legacy.height)
        assertNull(legacy.durationSeconds)

        val full = repository(
            row("video/mp4") + mapOf("kind" to "VIDEO", "purpose" to "REVIEW", "width" to 640, "height" to 360, "duration_seconds" to 1.5),
        ).findByIds(listOf(mediaId, mediaId)).single().metadata
        assertEquals(MediaPurpose.REVIEW, full.purpose)
        assertEquals(640, full.width)
        assertEquals(360, full.height)
        assertEquals(1.5, full.durationSeconds)
    }

    @Test
    @DisplayName("Пустой список id не идёт в базу, транзакция без результата считается ошибкой")
    fun repositoryHandlesEmptyInput() {
        val jdbc = mock(JdbcTemplate::class.java)
        val repository = MediaRepositoryImpl(jdbc, mock(TransactionTemplate::class.java))
        assertTrue(repository.findByIds(emptyList()).isEmpty())
        verifyNoInteractions(jdbc)
        assertThrows(IllegalStateException::class.java) { repository.withLocked(mediaId) { true } }
    }

    @Test
    @DisplayName("Проверка использования: без токена и с пустым ответом Catalog недоступна")
    fun usageCheckFailsClosed() {
        fun usage(body: String, token: String = "token"): Boolean {
            val builder = RestClient.builder().baseUrl("http://stub")
            MockRestServiceServer.bindTo(builder).build().expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON))
            return ProductImageUsageImpl(builder.build(), token).isUsed(mediaId)
        }
        assertTrue(usage("""{"inUse":true}"""))
        assertEquals(MediaError.UNAVAILABLE, assertThrows(MediaException::class.java) { usage("{}", " ") }.error)
        for (body in listOf("", """{"inUse":null}""")) {
            assertEquals(MediaError.UNAVAILABLE, assertThrows(MediaException::class.java) { usage(body) }.error, body)
        }
    }

    @Test
    @DisplayName("Подтверждение отклоняет чужое содержимое webp и mp4")
    fun confirmRejectsForeignSignatures() {
        val cases = listOf(
            "image/webp" to "RIFF0000WAVE", "image/webp" to "JUNK0000WEBP", "image/webp" to "RIFF",
            "video/mp4" to "0000junk", "video/quicktime" to "ftyp",
        )
        for ((type, content) in cases) {
            val error = assertThrows(MediaException::class.java, { confirm(type, content.toByteArray()) }, "$type $content")
            assertEquals(MediaError.UNSUPPORTED_TYPE, error.error)
        }
        assertEquals(MediaStatus.CONFIRMED, confirm("image/webp", "RIFF0000WEBP".toByteArray()).status)
    }

    @Test
    @DisplayName("Без исполнителя видео публикуется сразу, транскодер не вызывается")
    fun videoWithoutExecutorIsPublishedAsIs() {
        val transcoder = mock(VideoTranscoder::class.java)
        assertEquals(MediaStatus.CONFIRMED, confirm("video/mp4", "0000ftyp".toByteArray(), transcoder).status)
        verifyNoInteractions(transcoder)
    }

    @Test
    @DisplayName("Подтверждённый файл без ссылки отдаётся без вариантов")
    fun confirmedFileWithoutUrlHasNoVariants() {
        val files = SingleFile()
        val metadata = MediaMetadata(mediaId, "a.png", "image/png", 8, null, MediaStatus.CONFIRMED)
        files.insert(MediaFile(metadata, seller.id, now, now))
        assertNull(service(files, ByteArray(0), "image/png").find(mediaId).variants)
        assertEquals(setOf("image/jpeg", "image/png", "image/webp"), MediaServiceImpl.IMAGE_TYPES)
        assertEquals(setOf("video/mp4", "video/webm", "video/quicktime"), MediaServiceImpl.VIDEO_TYPES)
        assertEquals(Duration.ofMinutes(15), MediaServiceImpl.UPLOAD_TTL)
    }

    @Test
    @DisplayName("JWT без subject не даёт входа, ошибка без текста описывается статусом")
    fun jwtWithoutSubjectAndProblemWithoutMessage() {
        SecurityContextHolder.clearContext()
        val token = Jwts.builder().issuer("marketplace_auth").claim("token_use", "ACCESS").claim("role", "ROLE_SELLER")
            .expiration(Date.from(Instant.now().plusSeconds(600))).signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()
        val request = MockHttpServletRequest("GET", "/api/v1/media").apply { addHeader("Authorization", "Bearer $token") }
        JwtAuthenticationFilter(secret).doFilter(request, MockHttpServletResponse(), FilterChain { _, _ -> })
        assertNull(SecurityContextHolder.getContext().authentication)

        val silent = mock(MediaException::class.java)
        `when`(silent.error).thenReturn(MediaError.IN_USE)
        val problem = GlobalExceptionHandler().handleMedia(silent, request)
        assertEquals(409, problem.statusCode.value())
        assertEquals("Conflict", problem.body!!.detail)
    }

    @Test
    @DisplayName("ffprobe: у звука нет размеров кадра, но есть длительность")
    fun probeOfAudioHasNoFrameSize(@TempDir dir: Path) {
        val audio = dir.resolve("tone.wav")
        assumeTrue(run("ffmpeg", "-y", "-f", "lavfi", "-i", "sine=f=440:d=1", audio.toString()) && run("ffprobe", "-version"))
        val probe = FfmpegVideoTranscoder::class.java.getDeclaredMethod("probe", Path::class.java).apply { isAccessible = true }
        val info = probe.invoke(FfmpegVideoTranscoder(), audio)
        fun value(name: String) = info.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(info)
        assertNull(value("width"))
        assertNull(value("height"))
        assertEquals(1.0, value("durationSeconds") as Double, 0.1)
    }

    private fun run(vararg command: String): Boolean = try {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        process.inputStream.bufferedReader().readText()
        process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0
    } catch (_: java.io.IOException) {
        false
    }

    private fun confirm(type: String, content: ByteArray, transcoder: VideoTranscoder? = null): MediaMetadata {
        val service = service(SingleFile(), content, type, transcoder)
        val ticket = service.initiate(UploadCommand("file", type, content.size.toLong()), seller)
        return service.confirm(ticket.mediaId, seller)
    }

    private fun service(files: MediaRepository, content: ByteArray, type: String, transcoder: VideoTranscoder? = null) =
        MediaServiceImpl(
            files, FixedStorage(content, type), object : ProductImageUsage { override fun isUsed(mediaId: UUID) = false },
            clock, MediaVariantBuilder(), transcoder, null,
        )

    private fun repository(row: Map<String, Any?>): MediaRepositoryImpl {
        val jdbc = mock(JdbcTemplate::class.java, Answer<Any?> { call ->
            (call.arguments[1] as RowMapper<*>).let { listOf(it.mapRow(resultSet(row), 0)) }
        })
        return MediaRepositoryImpl(jdbc, mock(TransactionTemplate::class.java))
    }

    private fun row(contentType: String): Map<String, Any?> = mapOf(
        "id" to mediaId, "file_name" to "clip", "content_type" to contentType, "size_bytes" to 4L, "status" to "CONFIRMED",
        "owner_id" to seller.id, "created_at" to Timestamp.from(now), "expires_at" to Timestamp.from(now),
    )

    private fun resultSet(row: Map<String, Any?>): ResultSet =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ResultSet::class.java)) { _, method, arguments ->
            val value = row[arguments?.firstOrNull()]
            if (method.returnType == Long::class.javaPrimitiveType) (value as? Number)?.toLong() ?: 0L else value
        } as ResultSet

    private class SingleFile : MediaRepository {
        private var file: MediaFile? = null
        override fun insert(file: MediaFile) { this.file = file }
        override fun find(id: UUID): MediaFile? = file
        override fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T = action(file!!)
        override fun save(file: MediaFile) { this.file = file }
        override fun delete(id: UUID) { file = null }
    }

    private class FixedStorage(private val content: ByteArray, private val type: String) : ObjectStorage {
        override fun presignUpload(key: String) = "http://storage/$key"
        override fun inspect(key: String) = StoredObject(content.size.toLong(), type, "etag", content)
        override fun publish(uploadKey: String, publicKey: String, etag: String) = "http://storage/$publicKey"
        override fun delete(key: String) = Unit
        override fun download(key: String, target: Path) = Unit
        override fun upload(key: String, source: Path, contentType: String) = "http://storage/$key"
    }
}
