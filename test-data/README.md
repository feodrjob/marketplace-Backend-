# Тестовые данные (HighLoad-сидер, MAR-89)

Демо-миграции `V2__seed_demo_users.sql` и `V2__seed_demo_catalog.sql` удалены из Flyway-миграций сервисов `auth` и `catalog`. Все тестовые данные теперь живут отдельно в папке `test-data/` и заливаются скриптом `test-data/seed.py`.

## Что внутри `test-data/`

- `seed.py` — кроссплатформенный скрипт на чистом Python 3 (без pip-зависимостей).
- `images/` — 64 подготовленных изображения товаров (~1.4 МБ суммарно, по 8 различных фото/расцветок на каждую из 8 активных подкатегорий, переиспользуются в `catalog.product_images` для 100% товаров).

По умолчанию `seed.py` создаёт (идемпотентно, повторный запуск безопасен):
- **121 пользователя** (пароль у всех: **`Demo1234!`**):
  - `20` продавцов: `seller.tech@tmarket.local`, `seller.craft@tmarket.local`, а также `seller.3@tmarket.local` ... `seller.20@tmarket.local`
  - `100` покупателей: `buyer.ivan@tmarket.local`, `buyer.maria@tmarket.local`, а также `buyer.3@tmarket.local` ... `buyer.100@tmarket.local`
  - `1` администратор: `admin@tmarket.local`
- **13 категорий** (4 корневых, 8 активных подкатегорий, 1 неактивная архивная категория).
- **64 изображения** в MinIO + `media.media_files` (загружаются через `auth` + `media` API один раз).
- **200 000 товаров** (18 базовых демо-товаров + 199 982 сгенерированных товара через `generate_series`, все 100% с картинками).
- **Индексацию в Elasticsearch** (`_bulk` + `_refresh` без перезапуска `catalog`).

---

## Быстрый запуск локально (Docker Compose)

1. Поднять стек бэкенда (PostgreSQL, Elasticsearch, MinIO, `auth`, `media`, `catalog`):
   ```bash
   docker compose up -d --build
   ```
2. Дождаться статуса `healthy` у сервисов и запустить сидер:
   ```bash
   python test-data/seed.py
   ```
3. Если нужно больше/меньше данных или полный сброс перед заливкой:
   ```bash
   # Сбросить auth/catalog и залить 200 000 товаров и 121 пользователя
   python test-data/seed.py --reset --products 200000

   # Уменьшить объём (например, 50 000 товаров)
   python test-data/seed.py --products 50000
   ```

> **Про 200k vs 1M и память Elasticsearch:** на текущих `-Xmx512m` у Elasticsearch **200 000 товаров** занимают ~130 МБ на диске и ~36% JVM heap (184/512 МБ). Для тестов на 500k–1M рекомендуется предварительно увеличить `ES_JAVA_OPTS` (например, до `-Xms1g -Xmx2g`), иначе возможны OOM/долгие GC при индексации и `trackTotalHits`.

---

## Применение на сервере (Docker Swarm)

### Важно: если БД на сервере уже работала со старыми `V2__seed_demo_*`
После удаления `V2__seed_demo_users.sql` и `V2__seed_demo_catalog.sql` из сервисов `auth` и `catalog`, на уже существующей БД Flyway при старте упадёт с ошибкой валидации, если в `flyway_schema_history` остались записи про версию `2`.

Перед деплоем новых образов `auth` и `catalog` (или вместе с очисткой старых демо-данных) выполните на ВМ одно из двух:
- **Вариант А (оставить текущую БД и убрать отметку V2 из истории Flyway):**
  ```bash
  PG_CID=$(docker ps -q --filter "name=postgres" | head -n 1)
  docker exec "$PG_CID" psql -U marketplace -d marketplace -c \
    "DELETE FROM auth.flyway_schema_history WHERE version = '2'; DELETE FROM catalog.flyway_schema_history WHERE version = '2';"
  ```
- **Вариант Б (чистый старт БД):** удалить том БД и поднять `auth`/`catalog` заново с пустой схемой (`V1`).

### Заливка данных на ВМ
Скопировать папку `test-data/` на ВМ (например, в `/opt/marketplace/test-data`) и запустить после поднятия всех сервисов:

```bash
python3 /opt/marketplace/test-data/seed.py \
  --auth-url https://87.242.102.190.nip.io \
  --media-url https://87.242.102.190.nip.io \
  --catalog-url https://87.242.102.190.nip.io
```

*(Скрипт сам найдёт контейнеры PostgreSQL и Elasticsearch через `docker ps` и зальёт данные; если на ВМ нужно заливать по внешнему порту/имени контейнера, используйте `--pg-container`, `--es-container` или `--skip-images`.)*
