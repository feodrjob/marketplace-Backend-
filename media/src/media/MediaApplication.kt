package media

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/** Точка входа сервиса изображений. */
@SpringBootApplication
class MediaApplication {
    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            runApplication<MediaApplication>(*args)
        }
    }
}
