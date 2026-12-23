package media.domain.service

import java.nio.file.Path

data class TranscodedVideoResult(
    val width: Int?,
    val height: Int?,
    val durationSeconds: Double?,
    val sizeBytes: Long,
)

/** Порт асинхронного сжатия и генерации постера для коротких видео (MAR-98 max). */
interface VideoTranscoder {
    fun transcode(input: Path, outputVideo: Path, outputPoster: Path): TranscodedVideoResult
}
