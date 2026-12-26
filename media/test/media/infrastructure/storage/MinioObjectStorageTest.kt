package media.infrastructure.storage

import io.minio.CopyObjectArgs
import io.minio.GetObjectArgs
import io.minio.GetObjectResponse
import io.minio.GetPresignedObjectUrlArgs
import io.minio.MinioClient
import io.minio.PutObjectArgs
import io.minio.RemoveObjectArgs
import io.minio.StatObjectArgs
import io.minio.StatObjectResponse
import io.minio.errors.ErrorResponseException
import io.minio.messages.ErrorResponse
import media.exception.MediaError
import media.exception.MediaException
import okhttp3.Headers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.ByteArrayInputStream
import java.nio.file.Files

class MinioObjectStorageTest {
    private val client = mock(MinioClient::class.java)
    private val signer = mock(MinioClient::class.java)
    private val storage = MinioObjectStorage(client, signer, "media", "http://localhost:9000/")

    @Test
    @DisplayName("Успешные операции MinIO и отображение ошибок хранилища")
    fun mapsStorageOperationsAndErrors() {
        `when`(signer.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs::class.java))).thenReturn("http://put")
        assertEquals("http://put", storage.presignUpload("pending/a"))

        val stat = mock(StatObjectResponse::class.java)
        `when`(stat.size()).thenReturn(12)
        `when`(stat.contentType()).thenReturn("image/png")
        `when`(stat.etag()).thenReturn("etag")
        `when`(client.statObject(any(StatObjectArgs::class.java))).thenReturn(stat)
        val stream = object : GetObjectResponse(Headers.headersOf(), "media", "us-east-1", "pending/a", ByteArrayInputStream(ByteArray(12) { 1 })) {}
        `when`(client.getObject(any(GetObjectArgs::class.java))).thenReturn(stream)
        val inspected = storage.inspect("pending/a")
        assertEquals(12, inspected.sizeBytes)
        assertEquals("etag", inspected.etag)

        `when`(client.copyObject(any(CopyObjectArgs::class.java))).thenReturn(null)
        assertEquals("http://localhost:9000/media/images/a", storage.publish("pending/a", "images/a", "etag"))
        storage.delete("images/a")

        val target = Files.createTempFile("minio-dl", ".bin")
        val download = object : GetObjectResponse(Headers.headersOf(), "media", "us-east-1", "images/a", ByteArrayInputStream(byteArrayOf(9))) {}
        `when`(client.getObject(any(GetObjectArgs::class.java))).thenReturn(download)
        storage.download("images/a", target)
        assertEquals(1, Files.size(target))

        val source = Files.createTempFile("minio-up", ".bin")
        Files.write(source, byteArrayOf(1, 2, 3))
        `when`(client.putObject(any(PutObjectArgs::class.java))).thenReturn(null)
        assertEquals("http://localhost:9000/media/videos/a", storage.upload("videos/a", source, "video/mp4"))

        val missing = error("NoSuchKey")
        val precondition = error("PreconditionFailed")
        val denied = error("AccessDenied")
        `when`(client.removeObject(any(RemoveObjectArgs::class.java))).thenThrow(missing)
        assertEquals(MediaError.NOT_FOUND, assertThrows(MediaException::class.java) { storage.delete("missing") }.error)
        `when`(client.copyObject(any(CopyObjectArgs::class.java))).thenThrow(precondition)
        assertEquals(MediaError.INVALID_REQUEST, assertThrows(MediaException::class.java) { storage.publish("a", "b", "e") }.error)
        `when`(client.statObject(any(StatObjectArgs::class.java))).thenThrow(denied)
        assertEquals(MediaError.UNAVAILABLE, assertThrows(MediaException::class.java) { storage.inspect("a") }.error)
        `when`(signer.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs::class.java))).thenThrow(IllegalStateException("down"))
        assertEquals(MediaError.UNAVAILABLE, assertThrows(MediaException::class.java) { storage.presignUpload("a") }.error)
        val noSuchObject = error("NoSuchObject")
        `when`(client.removeObject(any(RemoveObjectArgs::class.java))).thenThrow(noSuchObject)
        assertEquals(MediaError.NOT_FOUND, assertThrows(MediaException::class.java) { storage.delete("gone") }.error)
    }

    private fun error(code: String): ErrorResponseException {
        val response = mock(ErrorResponse::class.java)
        `when`(response.code()).thenReturn(code)
        val exception = mock(ErrorResponseException::class.java)
        `when`(exception.errorResponse()).thenReturn(response)
        return exception
    }
}
