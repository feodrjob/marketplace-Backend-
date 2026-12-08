package commerce

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/** Точка входа сервиса корзины, бонусов и заказов. */
@SpringBootApplication
class CommerceApplication {
    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            runApplication<CommerceApplication>(*args)
        }
    }
}
