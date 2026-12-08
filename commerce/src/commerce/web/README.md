# Web слой модуля commerce

Порт `8084`, префикс `/api/v1`.
В `controller` лежат корзина, кошелёк и заказы. В `dto` — тела запросов и ответов, в `mapper` — перевод DTO в команды domain.
В `security` — проверка JWT. Контроллеры не вызывают repository, DAO и infrastructure.
