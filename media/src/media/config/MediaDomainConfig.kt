package media.config

import io.minio.MinioClient
import io.minio.BucketExistsArgs
import io.minio.MakeBucketArgs
import io.minio.SetBucketPolicyArgs
import io.minio.SetBucketLifecycleArgs
import io.minio.messages.Expiration
import io.minio.messages.LifecycleConfiguration
import io.minio.messages.LifecycleRule
import io.minio.messages.RuleFilter
import io.minio.messages.Status
import media.domain.repository.*
import media.domain.service.*
import media.infrastructure.storage.MinioObjectStorage
import media.infrastructure.video.FfmpegVideoTranscoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Duration
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@Configuration
class MediaDomainConfig {
    @Bean
    fun mediaVariantBuilder(
        @Value("\${media.imgproxy.base-url:}") imgproxyBaseUrl: String,
        @Value("\${media.storage.endpoint:}") internalEndpoint: String,
        @Value("\${media.storage.public-endpoint:}") publicEndpoint: String,
    ): MediaVariantBuilder = MediaVariantBuilder(imgproxyBaseUrl, internalEndpoint, publicEndpoint)

    @Bean(destroyMethod = "shutdown")
    fun mediaTranscodeExecutor(): ExecutorService = Executors.newFixedThreadPool(2)

    @Bean
    fun mediaService(
        files: MediaRepository,
        storage: ObjectStorage,
        usage: ProductImageUsage,
        variantBuilder: MediaVariantBuilder,
        transcodeExecutor: ExecutorService,
        @Value("\${media.video.ffmpeg-enabled:false}") ffmpegEnabled: Boolean,
        @Value("\${media.video.max-duration-seconds:60}") maxDurationSeconds: Int,
    ): MediaService {
        val transcoder = if (ffmpegEnabled) FfmpegVideoTranscoder(maxDurationSeconds) else null
        return MediaServiceImpl(files, storage, usage, Clock.systemUTC(), variantBuilder, transcoder, transcodeExecutor)
    }

    @Bean
    fun objectStorage(
        @Value("\${media.storage.endpoint}") endpoint: String,
        @Value("\${media.storage.public-endpoint}") publicEndpoint: String,
        @Value("\${media.storage.access-key}") accessKey: String,
        @Value("\${media.storage.secret-key}") secretKey: String,
        @Value("\${media.storage.bucket}") bucket: String,
        @Value("\${media.storage.initialize-bucket}") initializeBucket: Boolean,
    ): ObjectStorage {
        val http = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
        val client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey)
            .region("us-east-1").httpClient(http).build()
        if (initializeBucket) {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build())
            }
            client.setBucketPolicy(SetBucketPolicyArgs.builder().bucket(bucket).config(
                """{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":"*","Action":["s3:GetObject"],"Resource":["arn:aws:s3:::$bucket/images/*","arn:aws:s3:::$bucket/videos/*"]}]}""",
            ).build())
            // Ссылка PUT живёт 15 минут; приватные временные объекты удаляются S3 lifecycle.
            val pendingExpiration = LifecycleRule(
                Status.ENABLED, null, Expiration(null as java.time.ZonedDateTime?, 1, null),
                RuleFilter("pending/"), "expire-pending-uploads", null, null, null,
            )
            client.setBucketLifecycle(SetBucketLifecycleArgs.builder().bucket(bucket)
                .config(LifecycleConfiguration(listOf(pendingExpiration))).build())
        }
        return MinioObjectStorage(client,
            MinioClient.builder().endpoint(publicEndpoint).credentials(accessKey, secretKey)
                .region("us-east-1").httpClient(http).build(), bucket, publicEndpoint)
    }

    @Bean
    fun catalogClient(@Value("\${media.catalog.base-url}") baseUrl: String): RestClient {
        val factory = SimpleClientHttpRequestFactory()
        factory.setConnectTimeout(Duration.ofSeconds(2))
        factory.setReadTimeout(Duration.ofSeconds(3))
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build()
    }
}
