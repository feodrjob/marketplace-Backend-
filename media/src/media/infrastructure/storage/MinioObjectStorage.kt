package media.infrastructure.storage

import io.minio.*
import io.minio.errors.ErrorResponseException
import io.minio.http.Method
import media.domain.repository.*
import media.exception.*
import org.slf4j.LoggerFactory

/** Разделяет внутренний S3 endpoint и адрес, доступный браузеру. */
class MinioObjectStorage(
    private val client: MinioClient,
    private val signer: MinioClient,
    private val bucket: String,
    private val publicEndpoint: String,
) : ObjectStorage {
    private val logger = LoggerFactory.getLogger(javaClass)

    override fun presignUpload(key: String): String = operation {
        signer.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder().method(Method.PUT).bucket(bucket).`object`(key).expiry(900).build())
    }

    override fun inspect(key: String): StoredObject = operation {
        val stat = client.statObject(StatObjectArgs.builder().bucket(bucket).`object`(key).build())
        val bytes = client.getObject(GetObjectArgs.builder().bucket(bucket).`object`(key).offset(0).length(12).extraHeaders(mapOf("If-Match" to stat.etag())).build())
            .use { it.readNBytes(12) }
        StoredObject(stat.size(), stat.contentType(), stat.etag(), bytes)
    }

    override fun publish(uploadKey: String, publicKey: String, etag: String): String = operation {
        client.copyObject(CopyObjectArgs.builder().bucket(bucket).`object`(publicKey)
            .source(CopySource.builder().bucket(bucket).`object`(uploadKey).matchETag(etag).build()).build())
        "${publicEndpoint.trimEnd('/')}/$bucket/$publicKey"
    }

    override fun delete(key: String) { operation { client.removeObject(RemoveObjectArgs.builder().bucket(bucket).`object`(key).build()) } }

    private fun <T> operation(action: () -> T): T = try {
        action()
    } catch (exception: ErrorResponseException) {
        when (exception.errorResponse().code()) {
            "NoSuchKey", "NoSuchObject" -> throw MediaException(MediaError.NOT_FOUND, "Uploaded object not found")
            "PreconditionFailed" -> throw MediaException(MediaError.INVALID_REQUEST, "Object changed during confirmation; retry")
            else -> unavailable(exception)
        }
    } catch (exception: Exception) {
        unavailable(exception)
    }

    private fun unavailable(exception: Exception): Nothing {
        logger.error("Media object storage is unavailable", exception)
        throw MediaException(MediaError.UNAVAILABLE, "Object storage is temporarily unavailable")
    }
}
