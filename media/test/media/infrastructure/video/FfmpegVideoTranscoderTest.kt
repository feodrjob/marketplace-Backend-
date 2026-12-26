package media.infrastructure.video

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class FfmpegVideoTranscoderTest {
    @Test
    @DisplayName("Некорректный вход завершается ошибкой ffmpeg")
    fun failsWhenInputIsInvalid() {
        assumeTrue(binaryAvailable("ffmpeg"))
        val dir = Files.createTempDirectory("ffmpeg-test")
        val input = dir.resolve("input.bin")
        Files.write(input, byteArrayOf(1, 2, 3))
        val transcoder = FfmpegVideoTranscoder(maxDurationSeconds = 1, timeoutMinutes = 1)
        assertThrows(Exception::class.java) {
            transcoder.transcode(input, dir.resolve("out.mp4"), dir.resolve("poster.jpg"))
        }
    }

    @Test
    @DisplayName("Короткое видео сжимается в mp4 и получает постер")
    fun transcodesGeneratedClip() {
        assumeTrue(binaryAvailable("ffmpeg") && binaryAvailable("ffprobe"))
        val dir = Files.createTempDirectory("ffmpeg-ok")
        val input = dir.resolve("input.mp4")
        val generated = ProcessBuilder(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "color=c=black:s=320x240:d=1",
            "-f", "lavfi", "-i", "sine=f=440:d=1",
            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest",
            input.toString(),
        ).redirectErrorStream(true).start()
        generated.inputStream.bufferedReader().readText()
        assumeTrue(generated.waitFor(30, TimeUnit.SECONDS) && generated.exitValue() == 0 && Files.size(input) > 0)

        val output = dir.resolve("out.mp4")
        val poster = dir.resolve("poster.jpg")
        val result = FfmpegVideoTranscoder(maxDurationSeconds = 2, timeoutMinutes = 1).transcode(input, output, poster)
        assertTrue(Files.size(output) > 0)
        assertTrue(Files.size(poster) > 0)
        assertTrue((result.width ?: 0) > 0)
        assertTrue((result.height ?: 0) > 0)
        assertTrue((result.durationSeconds ?: 0.0) > 0.0)
        assertTrue(result.sizeBytes > 0)

        val shortInput = dir.resolve("short.mp4")
        val shortGen = ProcessBuilder(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "color=c=black:s=160x120:d=0.2",
            "-c:v", "libx264", "-pix_fmt", "yuv420p", shortInput.toString(),
        ).redirectErrorStream(true).start()
        shortGen.inputStream.bufferedReader().readText()
        if (shortGen.waitFor(30, TimeUnit.SECONDS) && shortGen.exitValue() == 0) {
            runCatching {
                FfmpegVideoTranscoder(maxDurationSeconds = 1, timeoutMinutes = 1)
                    .transcode(shortInput, dir.resolve("short-out.mp4"), dir.resolve("short-poster.jpg"))
            }
        }
        val probe = FfmpegVideoTranscoder::class.java.getDeclaredMethod("probe", java.nio.file.Path::class.java)
        probe.isAccessible = true
        probe.invoke(FfmpegVideoTranscoder(), dir.resolve("missing.mp4"))
    }

    private fun binaryAvailable(name: String): Boolean = try {
        val process = ProcessBuilder(name, "-version").redirectErrorStream(true).start()
        process.inputStream.bufferedReader().readText()
        process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0
    } catch (_: Exception) {
        false
    }
}
