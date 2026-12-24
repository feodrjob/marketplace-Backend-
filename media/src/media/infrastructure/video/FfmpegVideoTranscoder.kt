package media.infrastructure.video

import media.domain.service.TranscodedVideoResult
import media.domain.service.VideoTranscoder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Сжимает видео в MP4 (H.264/AAC, до 1280x720, до 60 сек, faststart для стриминга)
 * и извлекает постер-кадр JPEG с помощью ffmpeg/ffprobe.
 */
class FfmpegVideoTranscoder(
    private val maxDurationSeconds: Int = 60,
    private val timeoutMinutes: Long = 3,
) : VideoTranscoder {

    override fun transcode(input: Path, outputVideo: Path, outputPoster: Path): TranscodedVideoResult {
        runCommand(
            listOf(
                "ffmpeg", "-y", "-i", input.toString(),
                "-t", maxDurationSeconds.toString(),
                "-vf", "scale='min(1280,iw)':'min(720,ih)':force_original_aspect_ratio=decrease,scale=trunc(iw/2)*2:trunc(ih/2)*2",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "26",
                "-movflags", "+faststart",
                "-c:a", "aac", "-b:a", "96k",
                outputVideo.toString(),
            ),
            "ffmpeg transcode",
        )

        // Пробуем взять кадр на 0.5 сек; если видео короче — берём первый кадр.
        val posterOk = runCatching {
            runCommand(
                listOf("ffmpeg", "-y", "-ss", "00:00:00.500", "-i", outputVideo.toString(), "-vframes", "1", "-q:v", "3", outputPoster.toString()),
                "ffmpeg poster",
            )
            Files.exists(outputPoster) && Files.size(outputPoster) > 0
        }.getOrDefault(false)

        if (!posterOk) {
            runCommand(
                listOf("ffmpeg", "-y", "-i", outputVideo.toString(), "-vframes", "1", "-q:v", "3", outputPoster.toString()),
                "ffmpeg poster fallback",
            )
        }

        val probe = probe(outputVideo)
        return TranscodedVideoResult(
            width = probe.width,
            height = probe.height,
            durationSeconds = probe.durationSeconds,
            sizeBytes = Files.size(outputVideo),
        )
    }

    private data class ProbeInfo(val width: Int?, val height: Int?, val durationSeconds: Double?)

    private fun probe(video: Path): ProbeInfo {
        val process = ProcessBuilder(
            "ffprobe", "-v", "error",
            "-select_streams", "v:0",
            "-show_entries", "stream=width,height:format=duration",
            "-of", "default=noprint_wrappers=1:nokey=0",
            video.toString(),
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
            return ProbeInfo(null, null, null)
        }
        val kv = output.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
            }.toMap()
        return ProbeInfo(
            width = kv["width"]?.toIntOrNull(),
            height = kv["height"]?.toIntOrNull(),
            durationSeconds = kv["duration"]?.toDoubleOrNull(),
        )
    }

    private fun runCommand(command: List<String>, label: String) {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        val finished = process.waitFor(timeoutMinutes, TimeUnit.MINUTES)
        if (!finished) {
            process.destroyForcibly()
            throw IllegalStateException("$label timed out after $timeoutMinutes min")
        }
        if (process.exitValue() != 0) {
            throw IllegalStateException("$label failed (exit=${process.exitValue()}): ${log.takeLast(300)}")
        }
    }
}
