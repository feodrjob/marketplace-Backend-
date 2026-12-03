# Тестовые данные (Seed-миграции)

Директория содержит идемпотентные SQL-скрипты с демонстрационными данными для локального запуска и стендов.  
Все `INSERT` используют `ON CONFLICT DO NOTHING` и фиксированные UUID, поэтому скрипты можно безопасно запускать повторно.

---

## Что содержится в скриптах

### `01_auth.sql` — пользователи и профили (схема `auth`)

Пароль для **всех** тестовых аккаунтов: **`Demo1234!`**

| Роль | Email | Название / Имя | UUID пользователя |
| :--- | :--- | :--- | :--- |
| `SELLER` | `seller.tech@tmarket.local` | ООО «ТехноМерч» (ИНН `7701234567`) | `11111111-1111-4111-8111-111111111101` |
| `SELLER` | `seller.craft@tmarket.local` | ИП Соколова А.В. (ИНН `770234567890`) | `11111111-1111-4111-8111-111111111102` |
| `BUYER` | `buyer.ivan@tmarket.local` | Иван Петров (`+79991112233`) | `22222222-2222-4222-8222-222222222201` |
| `BUYER` | `buyer.maria@tmarket.local` | Мария Смирнова (`+79994445566`) | `22222222-2222-4222-8222-222222222202` |
| `ADMIN` | `admin@tmarket.local` | Администратор (`Администрация`) | `33333333-3333-4333-8333-333333333301` |

### `02_catalog.sql` — категории и товары (схема `catalog`)

- **Категории (13 шт.):**
  - 4 активные корневые категории (`Электроника`, `Одежда и мерч`, `Дом и офис`, `Книги и канцелярия`) и по 2 подкатегории в каждой.
  - 1 неактивная категория (`Архивная категория`, `is_active = false`) для проверки фильтрации скрытых категорий на витрине.
- **Товары (18 шт.):**
  - 11 товаров у `ООО «ТехноМерч»`: 9 `ACTIVE`, 1 `HIDDEN` (черновик), 1 `ARCHIVED`.
  - 7 товаров у `ИП Соколова А.В.`: 6 `ACTIVE` в активных категориях и 1 `ACTIVE` в неактивной категории (для проверки скрытия).
  - Цены указаны в целых бонусах (от `500` до `12500`).
  - Таблица `catalog.product_images` не заполняется, так как сервис `media` не имеет собственной БД и предзагруженных файлов.

---

## Как применить миграции

> **Важно:** перед накатом скриптов сервисы `auth` и `catalog` должны хотя бы один раз запуститься, чтобы Flyway создал схемы и таблицы (`auth.*`, `catalog.*`).

### 1. Поднимите сервисы через Docker Compose

```bash
docker compose up -d
```

### 2. Накатите SQL-скрипты в контейнер PostgreSQL

**PowerShell (Windows) — через `docker compose cp` (без искажения кириллицы):**
```powershell
docker compose cp .\test-data\01_auth.sql db:/tmp/01_auth.sql
docker compose cp .\test-data\02_catalog.sql db:/tmp/02_catalog.sql
docker compose exec -T db psql -U marketplace -d marketplace -f /tmp/01_auth.sql
docker compose exec -T db psql -U marketplace -d marketplace -f /tmp/02_catalog.sql
```

**Bash (Linux / macOS):**
```bash
docker compose exec -T db psql -U marketplace -d marketplace < ./test-data/01_auth.sql
docker compose exec -T db psql -U marketplace -d marketplace < ./test-data/02_catalog.sql
```

### 3. Перезапустите `catalog` для индексации в Elasticsearch

При прямой вставке через SQL JPA-слушатели не срабатывают, но при старте `catalog` компонент `ProductIndexInitializer` автоматически загрузит все товары из PostgreSQL в Elasticsearch:

```bash
docker compose restart catalog
```
