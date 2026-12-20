# Контракты API для генерации клиента

Источником OpenAPI 3.1 служат HTTP-контроллеры, DTO и конфигурация Springdoc.
В каждом сервисе доступны Swagger UI по `/swagger-ui.html`, JSON по
`/v3/api-docs` и YAML по `/v3/api-docs.yaml`. Для чтения документации JWT не нужен.
Доступ к самим операциям зависит от роли и способа авторизации.

| Сервис | Swagger UI в локальном Compose | Снимок для клиента |
| --- | --- | --- |
| Auth | [localhost:8080](http://localhost:8080/swagger-ui.html) | [auth.yaml](../auth/resources/static/openapi/auth.yaml) |
| Media | [localhost:8082](http://localhost:8082/swagger-ui.html) | [media.yaml](../media/resources/static/openapi/media.yaml) |
| Catalog | [localhost:8083](http://localhost:8083/swagger-ui.html) | [catalog.yaml](../catalog/resources/static/openapi/catalog.yaml) |
| Commerce | [localhost:8084](http://localhost:8084/swagger-ui.html) | [commerce.yaml](../commerce/resources/static/openapi/commerce.yaml) |

Это порты по умолчанию. При запуске из IDE или через Gradle Auth слушает порт
8081. Сохранённый снимок также доступен в запущенном сервисе по
`/openapi/<имя-сервиса>.yaml`, например `/openapi/auth.yaml`.

## Обновление и проверка

После изменения контроллеров или DTO выполните из корня backend с JDK 21

```powershell
.\gradlew.bat exportOpenApi
.\gradlew.bat verifyOpenApi
```

В Linux и macOS используйте `./gradlew exportOpenApi` и `./gradlew verifyOpenApi`.
При первом запуске Gradle загружает зависимости. Docker, работающие сервисы,
файл `.env` и учётные данные для экспорта не требуются.

1. Gradle запускает сервисы на временных портах по адресу `127.0.0.1`.
   Для сервисов с БД используется H2 в памяти. Миграции, генерация таблиц,
   инициализация индекса Elasticsearch и бакета MinIO отключены.
2. Springdoc генерирует YAML из кода. Экспортёр проверяет HTTP-ответ,
   версию и набор путей, сохраняет результат в `<сервис>/build/openapi/`
   и останавливает приложение. Межсервисные маршруты выгружаются отдельно.
3. `exportOpenApi` обновляет снимки в репозитории после успешной генерации
   всех файлов. Просмотрите изменения и включите их в коммит вместе с кодом.
   `verifyOpenApi` только сравнивает результаты со снимками. Отсутствие файла
   или расхождение, кроме перевода строк CRLF/LF, прерывает сборку в CI.

## Подключение на фронтенде

В успешном запуске Backend CI скачайте артефакт `openapi-public` или возьмите
снимки из таблицы для того же коммита. Каждый сервис имеет свою базовую
ссылку. Передайте соответствующий YAML как входную спецификацию Orval
в репозитории фронтенда, затем запустите принятую там генерацию клиента.
Схемы задают типы, а `operationId` — имена методов. При изменении API обновляйте
входную спецификацию и перегенерируйте клиент. Сам backend клиент не собирает.

Для защищённых операций передавайте access JWT как `Authorization: Bearer …`.
Для обновления сессии Auth браузер отправляет HttpOnly cookie `refreshToken`;
между разными origin учитывайте `credentials`, `Secure` и `SameSite=Strict`.

### Commerce

Корзина, кошелёк, checkout и свои заказы требуют роли BUYER. Кабинет продавца
доступен с ролью SELLER, административные операции — с ролью ADMIN.
Для checkout и обоих способов пополнения кошелька передавайте UUID в заголовке
`Idempotency-Key`. При интеграции с Auth у сервисов должен совпадать
`AUTH_JWT_SECRET`. Локальный стек запускается [через Compose](media-api.md#запуск).

## Внутренние контракты

Внутренние YAML лежат вне статических ресурсов приложений. В обычном режиме
`/v3/api-docs` и Swagger UI показывают только клиентские операции.
Для межсервисного запроса передавайте `X-Internal-Token` соответствующей пары.
Если секрет не настроен, пуст или не совпадает, доступ закрыт.

| Принимает | Маршрут | Переменная секрета |
| --- | --- | --- |
| [Media](openapi/internal/media.yaml) | `POST /internal/media/lookup` | `MEDIA_CATALOG_INTERNAL_TOKEN` |
| [Catalog](openapi/internal/catalog.yaml) | `GET /internal/media/{mediaId}/usage` | `MEDIA_CATALOG_INTERNAL_TOKEN` |
| [Catalog](openapi/internal/catalog.yaml) | `POST /internal/products/validate-batch` | `CATALOG_COMMERCE_INTERNAL_TOKEN` |
| [Catalog](openapi/internal/catalog.yaml) | `POST /internal/products/reserve-stock` | `CATALOG_COMMERCE_INTERNAL_TOKEN` |
| [Catalog](openapi/internal/catalog.yaml) | `POST /internal/products/release-stock` | `CATALOG_COMMERCE_INTERNAL_TOKEN` |
| [Commerce](openapi/internal/commerce.yaml) | `GET /internal/orders/has-product/{productId}` | `CATALOG_COMMERCE_INTERNAL_TOKEN` |

Если Commerce недоступен, Catalog возвращает 503 и сохраняет товар.
Подробности приведены в [контракте управления товарами](product-management-api.md).
