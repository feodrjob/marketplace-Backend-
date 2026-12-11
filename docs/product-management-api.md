# API управления товарами: MAR-68, US-3.1–3.4

Основа: `marketplace-docs/docs/analytics/user_stories.md`, `api_specification.md`
и `qa/access-matrix.md`. Предложения из `mar-68-api-contract.md` сверены с
бизнес-логикой. Ниже зафиксировано поведение реализации.

## Общий формат

База HTTP API — `/api/v1`. Управление требует `Authorization: Bearer <accessToken>`:
префикс `/seller` — только SELLER, `/admin` — только ADMIN. Refresh JWT не принимается.
Продавец берётся из `sub` подписанного JWT. `sellerId` — UUID `auth.users.id`,
совпадающий с идентификатором владельца товаров; это не ID строки seller_profiles.

JSON использует **camelCase** (`sellerId`, без псевдонима `seller_id`).
Цена — целое число бонусов, строго больше нуля; фронт должен показывать бонусы.
UUID передаются строками, даты — ISO 8601. Ошибки имеют
`Content-Type: application/problem+json` и поля `type`, `title`, `status`,
`detail`, `instance`, `timestamp`.

Генерируемые JSON/YAML: `/v3/api-docs`, `/v3/api-docs.yaml` на Catalog.
Проверяемый тестами снимок: `catalog/resources/static/openapi/catalog.yaml`.
Swagger UI: `/swagger-ui/index.html`. Для Media контракт отдельный:
`media/resources/static/openapi/media.yaml`, описание — [Media API](media-api.md).

## Модели

`ManagedProductResponse` всегда содержит:

| Поле | Тип |
|---|---|
| id, categoryId, sellerId | UUID |
| title | string, 1–255 символов после trim |
| description | string или null |
| price | integer (int64), бонусы > 0 |
| categoryName, categorySlug | string |
| images | массив `{ mediaId: UUID, sortOrder: integer }` |
| companyName, sellerDescription | string или null |
| status | ACTIVE, HIDDEN, ARCHIVED |
| createdAt, updatedAt | ISO 8601 string |

Страница: `{ items: ManagedProductResponse[], page: integer, size: integer, total: integer }`.
`total` — число всех совпадений до пагинации. Пустая/слишком далёкая страница
возвращает `items: []`, сохраняя `total`.

`SaveProductRequest`:

```json
{
  "title": "Название товара",
  "description": null,
  "price": 150,
  "categoryId": "00000000-0000-0000-0000-000000000001",
  "imageIds": []
}
```

Обязательны `title`, `price`, `categoryId`. Категория и продавец должны существовать.
Пустые title/description обрезаются; пустое описание сохраняется как null.
При отсутствии description/imageIds сохраняются null/пустой массив.
`PUT` полностью заменяет эти поля. Переданный порядок imageIds задаёт sortOrder
с нуля; дубли запрещены. Файлы должны существовать, иметь статус CONFIRMED и
принадлежать продавцу, выполняющему запрос; ADMIN может прикреплять чужие файлы.

Только при создании администратором дополнительно обязателен `sellerId`.
В запросах продавца и при любом PUT непустой sellerId отклоняется с 422:
смена владельца не предусмотрена. Начальный статус — ACTIVE; PUT сохраняет статус.
Неактивность категории сама по себе не запрещает управление товаром, но такой
товар не показывается на публичной витрине.

Предложенный лимит описания в 2000 символов не введён: он отсутствует в
согласованных бизнес-правилах. Отдельного лимита количества imageIds также нет;
обязательны уникальность, наличие, подтверждение и доступ к каждому файлу.

## Списки и фильтры US-3.2

`page` начинается с 0, по умолчанию 0. `size` — 1–100, по умолчанию 20.
Сортировка фиксирована: `createdAt DESC, id ASC`. Параметр sort не принимается.
Неизвестные/повторные параметры, неверные UUID/статусы, отрицательная страница
и неверный размер дают 400. Фильтры разных полей объединяются через AND,
значения одного поля через запятую — через OR. Отрицание фильтров не поддерживается.

| Запрос | Фильтры | Результат |
|---|---|---|
| GET /seller/products | f[status], f[categoryId], f[category] | Только свои товары, по умолчанию все статусы |
| GET /admin/products | Те же + f[sellerId] | Товары всех продавцов |

`f[category]` принимает slug, `f[categoryId]` и `f[sellerId]` — UUID.
Фильтр категории соответствует указанной категории без автоматического включения потомков.
Статусы: ACTIVE, HIDDEN, ARCHIVED. Ответ 200 — страница. Ошибки: 400/401/403/503.

## Карточки, создание и редактирование US-3.3

| Метод | Путь | Успех | Дополнительные ошибки |
|---|---|---|---|
| GET | /seller/products/{id} | 200 ManagedProductResponse | 400, 404 |
| GET | /admin/products/{id} | 200 ManagedProductResponse | 400, 404 |
| POST | /seller/products | 201 ManagedProductResponse + Location | 400, 422 |
| POST | /admin/products | 201 ManagedProductResponse + Location | 400, 422 |
| PUT | /seller/products/{id} | 200 ManagedProductResponse | 400, 404, 422 |
| PUT | /admin/products/{id} | 200 ManagedProductResponse | 400, 404, 422 |

Для всех запросов возможны 401/403/503. Продавец не читает и не меняет чужой
товар: 403. Отсутствующий товар — 404. Ошибки полей/ссылок — 422;
некорректный JSON/UUID и дробная цена — 400. Location указывает на соответствующий
`/api/v1/seller/products/{id}` или `/api/v1/admin/products/{id}`.

## Статусы и удаление US-3.4

`PATCH /seller/products/{id}/status` и `PATCH /admin/products/{id}/status`
принимают `{ "status": "ACTIVE" }` или `{ "status": "HIDDEN" }`.
Успех — 200 ManagedProductResponse. Тот же статус — 200 без изменения updatedAt.
Попытка сменить состояние ARCHIVED — 409; неверный/отсутствующий статус — 400.
Остальные ошибки: 400/401/403/404/503.

`DELETE /seller/products/{id}` и `DELETE /admin/products/{id}`:

- 204, пустое тело: товар физически удалён вместе со связями product_images.
- 409 Problem Details: товар присутствует в заказах и уже сохранён как ARCHIVED.
  В ответе нет вложенного product; фронт перечитывает карточку через GET.
- 503: Commerce недоступен, токен не настроен или ответ не содержит настоящего
  JSON boolean hasOrders. Товар остаётся без изменений.
- Остальные ошибки: 400/401/403/404.

Редактирование полей ARCHIVED сохранено, как в существующей бизнес-логике;
переход в ACTIVE/HIDDEN запрещён. Удаление ARCHIVED снова проверяет историю заказов.
Файлы MinIO при удалении товара автоматически не удаляются: это сохраняет файлы,
которые могут использоваться другими товарами. Непривязанный файл удаляется через Media.

## Выбор продавца администратором

`GET /admin/sellers?q=<текст>&page=0&size=20` — только ADMIN.
Поиск без учёта регистра по буквальной подстроке названия компании или email;
пустой q возвращает всех продавцов. Пагинация имеет те же границы.
Сортировка: название компании без учёта регистра, затем sellerId.

```json
{
  "items": [{ "sellerId": "00000000-0000-0000-0000-000000000001", "companyName": "Магазин", "email": "seller@example.org" }],
  "page": 0,
  "size": 20,
  "total": 1
}
```

Ошибки: 400/401/403/503. Catalog обращается в Auth с тем же access JWT;
email не добавлен в публичный контракт магазина.

## Внутренние зависимости

`POST /internal/media/lookup` на Media принимает `{ "ids": ["uuid"] }`,
требует `X-Internal-Token` со значением MEDIA_CATALOG_INTERNAL_TOKEN.
Ответ 200: `{ items: [{ id, ownerId, status, contentType, sizeBytes, publicUrl }] }`.
Отсутствующие ID пропускаются, Catalog превращает отсутствие ссылки в 422.
Неверный/отсутствующий токен — 403; некорректный JSON — 400; сбой БД — 503.
ownerId доступен только в этом закрытом контракте.

`GET /internal/orders/has-product/{productId}` ожидается на Commerce:
`X-Internal-Token: <CATALOG_COMMERCE_INTERNAL_TOKEN>`,
ответ 200 `{ "hasOrders": true|false }`.
Клиент реализован в Catalog, но сам Commerce пока содержит только заготовку
приложения. Его HTTP/БД-реализация истории заказов в эти задачи не добавлялась.
До её появления DELETE безопасно возвращает 503. Успешные ветки проверены
с контролируемым HTTP-ответом Commerce, что отдельно отмечено в отчёте.

Catalog: CATALOG_AUTH_BASE_URL, CATALOG_MEDIA_BASE_URL,
CATALOG_COMMERCE_BASE_URL, MEDIA_CATALOG_INTERNAL_TOKEN,
CATALOG_COMMERCE_INTERNAL_TOKEN. AUTH_JWT_SECRET должен совпадать у Auth,
Catalog и Media. Таймауты клиентов Media/Commerce: 2 секунды соединение,
3 секунды чтение. Внутренние маршруты не публикуются через Traefik и не входят
в публичный OpenAPI.

Результаты проверок: [US-3 API verification](us-3-api-verification.md).
