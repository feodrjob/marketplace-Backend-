# Веб-слой Media — US-3.1

`MediaController` принимает JSON-метаданные; байты загружаются клиентом напрямую в MinIO.
DTO преобразуются в команды и результаты порта `MediaService` через `MediaDtoMapper`.
Реализация порта и подключение хранилищ находятся в задаче интеграции слоёв.

| Метод | Путь | Доступ |
| --- | --- | --- |
| POST | /api/v1/media/upload | SELLER, ADMIN |
| POST | /api/v1/media/{mediaId}/confirm | Автор, ADMIN |
| GET | /api/v1/media/{mediaId} | Гость |
| DELETE | /api/v1/media/{mediaId} | Автор, ADMIN; только без ссылок товаров |

JWT проверяется локально по подписи, issuer `marketplace_auth`, сроку действия и
`token_use=ACCESS`. Секрет `AUTH_JWT_SECRET` должен совпадать с Auth.
Контроллер не принимает ownerId от клиента. Домен проверяет владение при confirm/delete.
Все ожидаемые ошибки используют `application/problem+json`.

Контракт: `/v3/api-docs`, `/v3/api-docs.yaml`, `/swagger-ui.html`.
Проверка веб-слоя без Docker: `.\gradlew.bat :media:test --tests media.web.MediaControllerTest`.
Тесты используют настоящий HTTP-сервер и security, подменяя только порт бизнес-слоя.
