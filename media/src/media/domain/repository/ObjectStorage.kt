package media.domain.repository

import java.nio.file.Path

data class StoredObject(val sizeBytes: Long, val contentType: String, val etag: String, val signature: ByteArray)

interface ObjectStorage {
    fun presignUpload(key: String): String
    fun inspect(key: String): StoredObject
    /** Копирует именно проверенную версию; публичный ключ не доступен через PUT-ссылку. */
    fun publish(uploadKey: String, publicKey: String, etag: String): String
    fun delete(key: String)
    fun download(key: String, target: Path) {
        throw UnsupportedOperationException("download is not implemented by ${javaClass.simpleName}")
    }
    fun upload(key: String, source: Path, contentType: String): String {
        throw UnsupportedOperationException("upload is not implemented by ${javaClass.simpleName}")
    }
}

interface ProductImageUsage {
    /** Неизвестный результат проверки должен прерывать удаление. */
    fun isUsed(mediaId: java.util.UUID): Boolean
}
