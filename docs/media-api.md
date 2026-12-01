# Media US-3.1: интеграция и проверка API

## Что подготовлено

Модуль `media` (порт 8082) связывает контроллеры, доменный `MediaService`,
PostgreSQL (`media.media_files`), MinIO и проверку ссылок в Catalog.
Контракт соответствует `marketplace-docs/docs/analytics/api_specification.md`:
JSON-инициализация → Presigned PUT → confirm, без multipart.

Веб-слой сохранён отдельно в ветке `feat/media-web-layer`.
`feat/media-layer-integration` содержит его копию и реализацию зависимостей.
Обе задачи оставлены без коммитов в отдельных worktree: изменения физически
хранятся в этих каталогах, а не в коммитах веток. До коммитов ветки нельзя
считать переносимыми только по имени; рабочие каталоги необходимо сохранить.
Контракт frontend/backend лежит в `marketplace-docs`, ветка
`feat/frontend-backend-api-contract`. Ранее подготовленный Catalog OpenAPI
остаётся в `feat/catalog-api-contract`, на котором основаны обе backend-ветки.

## Запуск

1. Скопируйте `.env.example` в `.env`.
2. Задайте `POSTGRES_PASSWORD`, `MINIO_ROOT_PASSWORD` (минимум 8 символов) и
   непустой `MEDIA_CATALOG_INTERNAL_TOKEN`. JWT-секрет Auth и Media должен совпадать.
3. Выполните `docker compose up --build --wait`.

Снаружи Compose: Auth — `http://localhost:8080`, Catalog — `http://localhost:8083`,
Media — `http://localhost:8082`, S3 — `http://localhost:9000`, консоль MinIO — порт 9001.
Внутри сети сервисы используют DNS-имена `auth`, `catalog`, `minio`.
`MEDIA_S3_PUBLIC_ENDPOINT` должен быть доступен браузеру; hostname нельзя менять
после подписания PUT URL. CORS Media и MinIO настраивается
`MEDIA_CORS_ALLOWED_ORIGINS` (локально localhost:5173 и localhost:3000).

Для запуска JAR/IDE вместо Compose задайте `SPRING_DATASOURCE_*`,
`MEDIA_S3_ENDPOINT`, `MEDIA_S3_PUBLIC_ENDPOINT`, `MEDIA_S3_ACCESS_KEY`,
`MEDIA_S3_SECRET_KEY`, `MEDIA_CATALOG_BASE_URL`, `MEDIA_CATALOG_INTERNAL_TOKEN`.
В Catalog задаётся тот же `MEDIA_CATALOG_INTERNAL_TOKEN`.

`MEDIA_S3_INITIALIZE_BUCKET=true` создаёт выделенный бакет, устанавливает
публичное чтение только `images/*` и lifecycle для удаления `pending/*` старше
одного дня. Эти настройки применяются к выделенному бакету целиком.
По умолчанию инициализация отключена; Compose включает её для локального MinIO.
Для существующего бакета политики и lifecycle следует настроить отдельно.
Истёкшие PENDING-метаданные сохраняются до явного удаления владельцем.

## Поведение и границы

- JPEG/PNG/WEBP, до 10 MiB. При confirm проверяются фактический размер,
  content-type и сигнатура формата. Это проверка формата, без обработки/перекодирования изображения.
- JWT Auth проверяется локально: подпись, issuer `marketplace_auth`, срок,
  `token_use=ACCESS`, `sub`, роль. Для загрузки нужны SELLER/ADMIN;
  confirm/delete дополнительно проверяют владельца.
- Confirm копирует проверенный объект с условием ETag из `pending/{id}` в
  `images/{id}`. Повторный PUT по билету не меняет подтверждённое публичное фото.
- Confirm/delete одного файла сериализуются блокировкой строки PostgreSQL.
- `GET /internal/media/{id}/usage` Catalog принимает `X-Internal-Token` и учитывает
  ссылки товаров во всех статусах. Без настроенного/верного токена доступ закрыт.
  Публичный OpenAPI Catalog не включает этот внутренний маршрут.
- Занятый файл даёт `409`; сбой Catalog/MinIO/БД — `503`. Неизвестный результат
  проверки ссылок не разрешает удаление.
- Прикрепление через `imageIds` выполняется будущим CRUD US-3.3. Сейчас проверена
  существующая связь `catalog.product_images` и её отображение в публичной карточке.
  При добавлении CRUD необходимо согласовать конкурентное прикрепление/удаление
  между сервисами и проверять CONFIRMED, владельца/ADMIN. Текущий HTTP usage-check
  сам по себе не предоставляет распределённую блокировку для будущих операций записи.

## Автоматические проверки

```powershell
.\gradlew.bat :auth:test :catalog:test :media:test
```

Веб-тесты используют настоящий HTTP и security с контролируемым бизнес-портом.
MediaLayerIntegrationTest запускает настоящие PostgreSQL и MinIO; контролирует
HTTP Catalog для проверки `409`, `503`, владения, валидации байтов и конкурентного
confirm. CatalogLayerIntegrationTest проверяет реальный запрос использования
изображения, закрытый service token и ссылки архивных товаров.
Для интеграционных тестов нужен Docker.

Финальный `gradlew build --max-workers=2` прошёл для корневого приложения и всех
модулей: 161 тест, без ошибок и пропусков. Корневому тесту передана отдельная
локальная PostgreSQL через `SPRING_DATASOURCE_*`. Веб-ветка отдельно проходит
свои 7 тестов без Docker. Документация проходит `npm run build` и `npm run typecheck`.

## Проверка работающего API — 1 декабря 2026

Проверены настоящие процессы Auth/Catalog/Media, PostgreSQL 17, Elasticsearch 9
и MinIO RELEASE.2025-04-22T22-12-26Z. Токен получен регистрацией в настоящем Auth.
Выполнено **26 HTTP-проверок**, все успешны. Запросы выполнены консольным
HTTP-клиентом Python, без Postman и без подмены сервисов.

| Сценарий | Фактический результат |
| --- | --- |
| Регистрация seller/buyer | 201 / 201 |
| Публичный магазин Auth | 200 |
| Upload без токена / от покупателя | 401 / 403 |
| Неподдерживаемый тип / превышение размера / неверный UUID | 415 / 413 / 400 |
| Создание PENDING, публичное чтение с `publicUrl=null` | 200 / 200 |
| Confirm до PUT | 404 |
| Прямой бинарный PUT / confirm / повтор confirm | 200 / 200 / 200 |
| Публичные байты идентичны исходным / метаданные CONFIRMED | 200 / 200 |
| Удаление покупателем | 403 |
| Карточка Catalog с данными настоящего магазина и mediaId | 200 |
| Удаление при двух ссылках / при оставшейся ссылке HIDDEN-товара | 409 / 409 |
| Удаление после снятия последней ссылки | 204 |
| Чтение удалённых метаданных / объекта MinIO | 404 / 404 |
| Карточка после отвязки содержит `images=[]` | 200 |
| OpenAPI Media / Catalog | 200 / 200 |

Для тестовых товаров и связей использовались SQL-фикстуры, потому что CRUD US-3.3
ещё не реализован. Они удалены после сценария; SQL-вставки не выдаются за проверку
несуществующего HTTP API создания товаров.

JSON-отчёт выполненной проверки сохранён в `build/manual-api/results.json`,
без JWT, cookie и PUT-ссылок. Python-скрипт проверки в репозиторий не включён.
Консольный сценарий не проверяет поведение настоящего браузера; preflight Media
проверен отдельным HTTP-тестом, CORS MinIO задан конфигурацией контейнера.
