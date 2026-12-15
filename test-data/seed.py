#!/usr/bin/env python3
"""
HighLoad-сидер тестовых данных для Т-Маркета (auth + media/MinIO + catalog + Elasticsearch).
Использует только стандартную библиотеку Python 3 (без внешних pip-зависимостей).

По умолчанию создаёт:
- 121 пользователя: 20 продавцов, 100 покупателей, 1 администратора (пароль у всех: Demo1234!)
- 13 категорий (4 корневых, 8 активных подкатегорий, 1 неактивную архивную категорию)
- 15 реальных изображений категорий в MinIO + media.media_files (если доступен media/auth API)
- 200 000 товаров (включая базовые демо-товары, 1 HIDDEN, 1 ARCHIVED и 1 в скрытой категории) + 100% привязок фото
- Батчевую индексацию всех товаров в Elasticsearch без рестарта catalog

Примеры:
  python test-data/seed.py
  python test-data/seed.py --products 50000 --sellers 30 --buyers 150
  python test-data/seed.py --reset --products 200000
"""

from __future__ import annotations

import argparse
import json
import pathlib
import subprocess
import sys
import time
import urllib.error
import urllib.request

# BCrypt-хеш пароля "Demo1234!" ($2a$10$)
DEMO_PASSWORD_HASH = "$2a$10$C05.hqapKwNF4SjSh2ZUweWtOuPnzZgglxyyEg1OGaHZ6KKlGk9x6"
DEMO_PASSWORD_PLAIN = "Demo1234!"

IMAGES_DIR = pathlib.Path(__file__).resolve().parent / "images"

# Карта подкатегория -> (slug, список файлов изображений из test-data/images)
SUBCATEGORY_IMAGES: dict[str, tuple[str, list[str]]] = {
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001": (
        "audio",
        [f"audio_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002": (
        "accessories",
        [f"accessories_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003": (
        "hoodies",
        [f"hoodies_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004": (
        "tshirts-caps",
        [f"tshirts_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005": (
        "mugs-thermoses",
        [f"mugs_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006": (
        "workspace",
        [f"workspace_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb007": (
        "it-books",
        [f"books_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
    "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb008": (
        "notebooks",
        [f"notebooks_{i}_v{v}.jpg" for i in (1, 2) for v in (1, 2, 3, 4)],
    ),
}

BASE_PRODUCT_IMAGE_FILE: dict[str, str] = {
    "cccccccc-cccc-4ccc-8ccc-ccccccccc001": "audio_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc002": "audio_2_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc003": "accessories_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc004": "accessories_1_v2.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc005": "accessories_1_v3.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc006": "hoodies_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc007": "hoodies_1_v4.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc008": "tshirts_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc009": "tshirts_2_v2.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc010": "workspace_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc011": "hoodies_2_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc012": "mugs_2_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc013": "mugs_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc014": "workspace_1_v2.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc015": "workspace_2_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc016": "books_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc017": "notebooks_1_v1.jpg",
    "cccccccc-cccc-4ccc-8ccc-ccccccccc018": "notebooks_2_v1.jpg",
}


def detect_container(patterns: list[str]) -> str | None:
    res = subprocess.run(
        ["docker", "ps", "--format", "{{.Names}}"],
        capture_output=True,
        text=True,
        check=True,
    )
    names = [line.strip() for line in res.stdout.splitlines() if line.strip()]
    for pattern in patterns:
        for name in names:
            if pattern in name:
                return name
    return None


def psql_exec(pg_container: str, pg_user: str, pg_db: str, sql: str, fetch: bool = False) -> str:
    cmd = [
        "docker", "exec", "-i", pg_container,
        "psql", "-U", pg_user, "-d", pg_db,
        "-v", "ON_ERROR_STOP=1",
    ]
    if fetch:
        cmd.extend(["-t", "-A"])
    res = subprocess.run(
        cmd,
        input=sql.encode("utf-8"),
        capture_output=True,
    )
    if res.returncode != 0:
        err = res.stderr.decode("utf-8", errors="replace")
        raise RuntimeError(f"psql failed (code {res.returncode}):\n{err}")
    return res.stdout.decode("utf-8", errors="replace")


def http_json(method: str, url: str, body: dict | bytes | None = None, headers: dict[str, str] | None = None) -> tuple[int, dict | None]:
    hdrs = dict(headers or {})
    data: bytes | None = None
    if isinstance(body, dict):
        data = json.dumps(body).encode("utf-8")
        hdrs.setdefault("Content-Type", "application/json")
    elif isinstance(body, (bytes, bytearray)):
        data = bytes(body)
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    with urllib.request.urlopen(req, timeout=30) as resp:
        raw = resp.read()
        return resp.status, (json.loads(raw.decode("utf-8")) if raw else None)


def build_users_and_categories_sql(sellers: int, buyers: int) -> str:
    extra_sellers = max(0, sellers - 2)
    extra_buyers = max(0, buyers - 2)
    return f"""
-- Базовые демо-аккаунты (фиксированные UUID)
INSERT INTO auth.users (id, email, password_hash, role, department)
VALUES
    ('11111111-1111-4111-8111-111111111101', 'seller.tech@tmarket.local', '{DEMO_PASSWORD_HASH}', 'SELLER'::auth.user_role, NULL),
    ('11111111-1111-4111-8111-111111111102', 'seller.craft@tmarket.local', '{DEMO_PASSWORD_HASH}', 'SELLER'::auth.user_role, NULL),
    ('22222222-2222-4222-8222-222222222201', 'buyer.ivan@tmarket.local', '{DEMO_PASSWORD_HASH}', 'BUYER'::auth.user_role, NULL),
    ('22222222-2222-4222-8222-222222222202', 'buyer.maria@tmarket.local', '{DEMO_PASSWORD_HASH}', 'BUYER'::auth.user_role, NULL),
    ('33333333-3333-4333-8333-333333333301', 'admin@tmarket.local', '{DEMO_PASSWORD_HASH}', 'ADMIN'::auth.user_role, 'Администрация')
ON CONFLICT DO NOTHING;

INSERT INTO auth.seller_profiles (id, user_id, company_name, inn, description)
VALUES
    ('41111111-1111-4111-8111-111111111101', '11111111-1111-4111-8111-111111111101', 'ООО «ТехноМерч»', '7701234567', 'Корпоративный мерч, гаджеты и аксессуары для работы и дома.'),
    ('41111111-1111-4111-8111-111111111102', '11111111-1111-4111-8111-111111111102', 'ИП Соколова А.В.', '770234567890', 'Бизнес-литература, канцелярия, пледы и товары для рабочего места.')
ON CONFLICT DO NOTHING;

INSERT INTO auth.buyer_profiles (id, user_id, full_name, phone)
VALUES
    ('42222222-2222-4222-8222-222222222201', '22222222-2222-4222-8222-222222222201', 'Иван Петров', '+79991112233'),
    ('42222222-2222-4222-8222-222222222202', '22222222-2222-4222-8222-222222222202', 'Мария Смирнова', '+79994445566')
ON CONFLICT DO NOTHING;

-- Дополнительные продавцы для HighLoad ({extra_sellers} шт.)
INSERT INTO auth.users (id, email, password_hash, role, department)
SELECT
    md5('seed-seller-user-' || s)::uuid,
    'seller.' || s || '@tmarket.local',
    '{DEMO_PASSWORD_HASH}',
    'SELLER'::auth.user_role,
    NULL
FROM generate_series(3, {2 + extra_sellers}) AS s
ON CONFLICT DO NOTHING;

INSERT INTO auth.seller_profiles (id, user_id, company_name, inn, description)
SELECT
    md5('seed-seller-profile-' || s)::uuid,
    md5('seed-seller-user-' || s)::uuid,
    (ARRAY['ООО «Т-Стор»', 'ИП Волков Д.А.', 'ООО «ЦифраМаркет»', 'ООО «ГикЛайн»', 'ИП Новикова Е.С.', 'ООО «ОфисПлюс»', 'ООО «СмартДевайс»', 'ИП Морозов К.В.'])[1 + ((s - 1) % 8)] || ' №' || s,
    lpad((7703000000::bigint + s)::text, 10, '0'),
    'Партнёрский магазин маркетплейса №' || s || ': электроника, мерч, книги и товары для офиса.'
FROM generate_series(3, {2 + extra_sellers}) AS s
ON CONFLICT DO NOTHING;

-- Дополнительные покупатели для HighLoad ({extra_buyers} шт.)
INSERT INTO auth.users (id, email, password_hash, role, department)
SELECT
    md5('seed-buyer-user-' || b)::uuid,
    'buyer.' || b || '@tmarket.local',
    '{DEMO_PASSWORD_HASH}',
    'BUYER'::auth.user_role,
    NULL
FROM generate_series(3, {2 + extra_buyers}) AS b
ON CONFLICT DO NOTHING;

INSERT INTO auth.buyer_profiles (id, user_id, full_name, phone)
SELECT
    md5('seed-buyer-profile-' || b)::uuid,
    md5('seed-buyer-user-' || b)::uuid,
    (ARRAY['Алексей', 'Дмитрий', 'Елена', 'Ольга', 'Сергей', 'Анна', 'Максим', 'Наталья'])[1 + ((b - 1) % 8)]
        || ' ' ||
        (ARRAY['Козлов', 'Смирнов', 'Волкова', 'Морозова', 'Соколов', 'Лебедева', 'Попов', 'Фёдорова'])[1 + (((b - 1) / 8) % 8)]
        || ' #' || b,
    '+7999' || lpad((1000000 + b)::text, 7, '0')
FROM generate_series(3, {2 + extra_buyers}) AS b
ON CONFLICT DO NOTHING;

-- Категории каталога (13 шт.)
INSERT INTO catalog.categories (id, parent_id, name, slug, sort_order, is_active)
VALUES
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa001', NULL, 'Электроника', 'electronics', 1, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa002', NULL, 'Одежда и мерч', 'merch', 2, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa003', NULL, 'Дом и офис', 'home-office', 3, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa004', NULL, 'Книги и канцелярия', 'books-stationery', 4, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa099', NULL, 'Архивная категория', 'archived-category', 99, false)
ON CONFLICT DO NOTHING;

INSERT INTO catalog.categories (id, parent_id, name, slug, sort_order, is_active)
VALUES
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa001', 'Наушники и аудио', 'audio', 1, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa001', 'Аксессуары и зарядки', 'accessories', 2, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa002', 'Худи и свитшоты', 'hoodies', 1, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa002', 'Футболки и кепки', 'tshirts-caps', 2, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa003', 'Кружки и термосы', 'mugs-thermoses', 1, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa003', 'Уют и рабочее место', 'workspace', 2, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb007', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa004', 'IT и менеджмент', 'it-books', 1, true),
    ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb008', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa004', 'Блокноты и ручки', 'notebooks', 2, true)
ON CONFLICT DO NOTHING;
"""


def build_base_products_sql() -> str:
    return """
-- Базовые 18 демо-товаров (включая HIDDEN, ARCHIVED и товар в неактивной категории)
INSERT INTO catalog.products (id, seller_id, category_id, title, description, price, status)
VALUES
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc001', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001', 'Беспроводные наушники T-Sound Pro', 'Полноразмерные наушники с активным шумоподавлением (ANC), до 35 часов работы от одного заряда и подключением по Bluetooth 5.3.', 8500, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc002', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001', 'Портативная колонка Mini Beat', 'Компактная Bluetooth-колонка с защитой от влаги IPX5 и чистым звуком для поездок и отдыха.', 3200, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc003', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002', 'Пауэрбанк 20000 мАч USB-C PD', 'Внешний аккумулятор с быстрой зарядкой 65 Вт, подходит для зарядки ноутбука и смартфона одновременно.', 4100, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc004', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002', 'Беспроводная зарядная станция 3-в-1', 'Складная магнитная подставка для одновременной зарядки смартфона, часов и наушников на рабочем столе.', 3600, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc005', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002', 'USB-C хаб 7-в-1 с HDMI 4K', 'Алюминиевый адаптер для ноутбука: HDMI 4K, 3 порта USB 3.0, картридер SD/microSD и сквозная зарядка PD 100 Вт.', 2700, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc006', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003', 'Фирменное худи T-Market Oversize', 'Плотный футер без начёса (380 г/м²), 100% хлопок, свободный крой и вышивка на груди. Цвет графит.', 4500, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc007', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003', 'Свитшот базовый бежевый', 'Мягкий свитшот унисекс из органического хлопка с минималистичным логотипом на рукаве.', 3800, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc008', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004', 'Футболка «Deploy on Friday»', 'Классическая чёрная футболка из плотного хлопка 220 г/м² с устойчивым шелкографическим принтом.', 1600, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc009', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004', 'Кепка хлопковая тёмно-синяя', 'Шестиклинка из плотного твила с металлической застёжкой и объёмной вышивкой.', 1100, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc010', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001', 'Механическая клавиатура Compact 75%', 'Беспроводная механическая клавиатура с тихими линейными свитчами и горячей заменой клавиш (черновик).', 12500, 'HIDDEN'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc011', '11111111-1111-4111-8111-111111111101', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003', 'Зимняя куртка-анорак (прошлая коллекция)', 'Лимитированная коллекция прошлого сезона, снята с витрины.', 9900, 'ARCHIVED'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc012', '11111111-1111-4111-8111-111111111102', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005', 'Термокружка вакуумная 450 мл', 'Нержавеющая сталь с матовым покрытием, держит тепло до 8 часов, крышка с защитой от проливания.', 1450, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc013', '11111111-1111-4111-8111-111111111102', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005', 'Керамическая кружка с пробковым дном', 'Уютная матовая кружка объёмом 350 мл для кофе и чая на рабочем столе.', 850, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc014', '11111111-1111-4111-8111-111111111102', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006', 'Фетровый коврик на стол 90x40 см', 'Большой настольный коврик из износостойкого войлока для клавиатуры, мыши и ноутбука.', 1200, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc015', '11111111-1111-4111-8111-111111111102', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006', 'Плед мягкий с рукавами', 'Тёплый флисовый плед для комфортной работы из дома в прохладную погоду.', 2400, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc016', '11111111-1111-4111-8111-111111111102', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb007', 'Книга «Designing Data-Intensive Applications»', 'Классическое руководство Мартина Клеппмана по проектированию высоконагруженных распределённых систем.', 2900, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc017', '11111111-1111-4111-8111-111111111102', 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb008', 'Блокнот в точку A5 + металлическая ручка', 'Плотная кремовая бумага 120 г/м², твёрдая обложка, закладка-ляссе и роллер в комплекте.', 650, 'ACTIVE'),
    ('cccccccc-cccc-4ccc-8ccc-ccccccccc018', '11111111-1111-4111-8111-111111111102', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa099', 'Тестовый товар в неактивной категории', 'Товар привязан к неактивной категории (is_active = false) для проверки скрытия с витрины.', 500, 'ACTIVE')
ON CONFLICT DO NOTHING;
"""


def build_bulk_products_chunk_sql(start_n: int, end_n: int, sellers: int, media_map: dict[str, str]) -> str:
    # Собираем SQL-массивы медиа по категориям (по 8 разных фото на категорию)
    cat_media_cases = []
    for cat_id, (_, files) in SUBCATEGORY_IMAGES.items():
        mids = [media_map[f"seed_{f}"] for f in files if f"seed_{f}" in media_map]
        if mids:
            arr_sql = "ARRAY[" + ", ".join(f"'{m}'::uuid" for m in mids) + "]"
            cat_media_cases.append(
                f"WHEN '{cat_id}'::uuid THEN ({arr_sql})[1 + (((n - 1) / 64) % {len(mids)})]"
            )
    attach_images_sql = ""
    if cat_media_cases:
        attach_images_sql = f"""
INSERT INTO catalog.product_images (product_id, media_id, sort_order)
SELECT
    p.id,
    CASE p.category_id
        {' '.join(cat_media_cases)}
        ELSE NULL
    END AS media_id,
    0
FROM (
    SELECT
        md5('seed-highload-product-' || n)::uuid AS id,
        (ARRAY[
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb007',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb008'
        ])[1 + ((n - 1) % 8)]::uuid AS category_id,
        n
    FROM generate_series({start_n}, {end_n}) AS n
) p
ON CONFLICT DO NOTHING;
"""

    return f"""
WITH rows AS (
    SELECT
        n,
        md5('seed-highload-product-' || n)::uuid AS id,
        CASE
            WHEN ((n - 1) % {sellers}) = 0 THEN '11111111-1111-4111-8111-111111111101'::uuid
            WHEN ((n - 1) % {sellers}) = 1 THEN '11111111-1111-4111-8111-111111111102'::uuid
            ELSE md5('seed-seller-user-' || (1 + ((n - 1) % {sellers})))::uuid
        END AS seller_id,
        1 + ((n - 1) % 8) AS cat_idx,
        1 + (((n - 1) / 8) % 8) AS noun_idx,
        1 + (((n - 1) / 64) % 6) AS brand_idx,
        1 + (((n - 1) / 384) % 6) AS spec_idx
    FROM generate_series({start_n}, {end_n}) AS n
),
prepared AS (
    SELECT
        n,
        id,
        seller_id,
        (ARRAY[
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb007',
            'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb008'
        ])[cat_idx]::uuid AS category_id,
        CASE cat_idx
            WHEN 1 THEN (ARRAY['Беспроводные наушники', 'Игровые наушники', 'Портативная колонка', 'Студийные наушники', 'Микрофон конденсаторный', 'Саундбар настольный', 'Умная колонка', 'Наушники с ANC'])[noun_idx]
            WHEN 2 THEN (ARRAY['Пауэрбанк 20000 мАч', 'Игровая консоль', 'Консольные диски', 'Консольный геймпад', 'USB-C хаб 7-в-1', 'Кабель HDMI 2.1', 'Зарядный блок GaN', 'Держатель для телефона'])[noun_idx]
            WHEN 3 THEN (ARRAY['Худи оверсайз', 'Зимняя куртка', 'Демисезонная куртка', 'Свитшот базовый', 'Куртка-анорак', 'Зип-худи утеплённое', 'Ветровка мембранная', 'Бомбер плотный'])[noun_idx]
            WHEN 4 THEN (ARRAY['Футболка хлопковая', 'Рюкзак городской', 'Кепка твиловая', 'Шоппер плотный', 'Лонгслив базовый', 'Рюкзак для ноутбука', 'Панама летняя', 'Поясная сумка'])[noun_idx]
            WHEN 5 THEN (ARRAY['Керамическая кружка', 'Термокружка вакуумная', 'Термос стальной', 'Фарфоровая кружка', 'Бутылка спортивная', 'Чайник заварочный', 'Френч-пресс стеклянный', 'Кружка-хамелеон'])[noun_idx]
            WHEN 6 THEN (ARRAY['Механическая клавиатура', 'Беспроводная мышь', 'Настольная лампа LED', 'Коврик на стол', 'Кронштейн для монитора', 'Подставка под ноутбук', 'Веб-камера FullHD', 'Плед с рукавами'])[noun_idx]
            WHEN 7 THEN (ARRAY['Книга по архитектуре ПО', 'Учебник по алгоритмам', 'Справочник PostgreSQL', 'Книга по Kubernetes', 'Пособие System Design', 'Гайд по Kotlin', 'Книга по HighLoad', 'Учебник TypeScript'])[noun_idx]
            ELSE        (ARRAY['Блокнот в точку', 'Блок для записей', 'Ежедневник датированный', 'Скетчбук для маркеров', 'Металлическая ручка', 'Планер на неделю', 'Набор стикеров', 'Блокнот в клетку'])[noun_idx]
        END AS noun,
        (ARRAY['T-Market', 'ProLine', 'Nordic', 'UrbanTech', 'CraftLab', 'BaseSeries'])[brand_idx] AS brand,
        CASE cat_idx
            WHEN 1 THEN (ARRAY['Bluetooth 5.3', 'Hi-Res', '20 Вт', 'IPX7', 'USB-C', 'Studio'])[spec_idx]
            WHEN 2 THEN (ARRAY['65 Вт', '100 Вт', 'PlayStation 5', 'Xbox Series', '4K 60 Гц', 'MagSafe'])[spec_idx]
            WHEN 3 THEN (ARRAY['графит', 'чёрная', 'бежевый', 'тёмно-синяя', 'хаки', 'оверсайз'])[spec_idx]
            WHEN 4 THEN (ARRAY['220 г/м²', '20 л', 'чёрная', 'тёмно-синий', '15.6"', 'хлопок 100%'])[spec_idx]
            WHEN 5 THEN (ARRAY['350 мл', '450 мл', '750 мл', 'с пробковым дном', 'нержавеющая сталь', 'матовая'])[spec_idx]
            WHEN 6 THEN (ARRAY['75% Hot-Swap', '90x40 см', '4000K', 'алюминий', 'Bluetooth', 'тихая'])[spec_idx]
            WHEN 7 THEN (ARRAY['твёрдый переплёт', '640 стр.', 'издание 2026', 'практикум', 'с кейсами', 'на русском'])[spec_idx]
            ELSE        (ARRAY['A5 120 г/м²', 'A4 крафт', '0.5 мм', 'твёрдая обложка', '500 листов', 'кремовая бумага'])[spec_idx]
        END AS spec,
        CASE cat_idx
            WHEN 1 THEN 'Чистое звучание, низкая задержка и длительная автономность для работы, музыки и звонков.'
            WHEN 2 THEN 'Надёжная электроника и аксессуары с защитой от перегрева и поддержкой быстрой зарядки.'
            WHEN 3 THEN 'Износостойкая ткань, аккуратный крой и комфорт в любую погоду.'
            WHEN 4 THEN 'Фирменный мерч и городские аксессуары из натуральных и прочных материалов.'
            WHEN 5 THEN 'Удобная посуда для кофе, чая и прохладительных напитков в офисе и дороге.'
            WHEN 6 THEN 'Эргономичные решения для продуктивной работы за компьютером дома и в офисе.'
            WHEN 7 THEN 'Проверенные методики, схемы проектирования и практические разборы для инженеров.'
            ELSE        'Плотная бумага, аккуратная полиграфия и удобный формат для заметок и планирования.'
        END AS base_desc,
        (300 + ((n * 173) % 19700))::bigint AS price,
        CURRENT_TIMESTAMP - ((n % 43200) || ' minutes')::interval AS ts
    FROM rows
)
INSERT INTO catalog.products (id, seller_id, category_id, title, description, price, status, created_at, updated_at)
SELECT
    id,
    seller_id,
    category_id,
    noun || ' ' || brand || ' ' || spec || ' #' || n,
    base_desc || ' Артикул HL-' || n || ', серия ' || brand || ' (' || spec || ').',
    price,
    'ACTIVE',
    ts,
    ts
FROM prepared
ON CONFLICT DO NOTHING;

{attach_images_sql}
"""


def upload_seed_images(pg_container: str, pg_user: str, pg_db: str, auth_url: str, media_url: str) -> dict[str, str]:
    rows_raw = psql_exec(
        pg_container,
        pg_user,
        pg_db,
        """
        SELECT file_name || '=' || id::text
        FROM media.media_files
        WHERE owner_id = '11111111-1111-4111-8111-111111111101'
          AND status = 'CONFIRMED'
          AND file_name LIKE 'seed_%';
        """,
        fetch=True,
    )
    existing: dict[str, str] = {}
    for line in rows_raw.splitlines():
        if "=" in line:
            fname, mid = line.strip().split("=", 1)
            existing[fname] = mid

    missing = [f for f in sorted(IMAGES_DIR.glob("*.jpg")) if f"seed_{f.name}" not in existing]
    if not missing:
        print(f"[media] Все {len(existing)} тестовых изображений уже загружены в MinIO и media.media_files.")
        return existing

    _, auth_resp = http_json(
        "POST",
        f"{auth_url.rstrip('/')}/api/v1/auth/login",
        {"email": "seller.tech@tmarket.local", "password": DEMO_PASSWORD_PLAIN},
    )
    token = auth_resp["accessToken"]
    headers = {"Authorization": f"Bearer {token}"}

    for img_path in missing:
        img_bytes = img_path.read_bytes()
        seed_name = f"seed_{img_path.name}"
        _, up = http_json(
            "POST",
            f"{media_url.rstrip('/')}/api/v1/media/upload",
            {
                "fileName": seed_name,
                "contentType": "image/jpeg",
                "sizeBytes": len(img_bytes),
            },
            headers,
        )
        media_id = up["mediaId"]
        upload_url = up["uploadUrl"]
        st, _ = http_json("PUT", upload_url, img_bytes, {"Content-Type": "image/jpeg"})
        if st not in (200, 201, 204):
            raise RuntimeError(f"MinIO PUT failed for {seed_name}: status {st}")
        http_json("POST", f"{media_url.rstrip('/')}/api/v1/media/{media_id}/confirm", headers=headers)
        existing[seed_name] = media_id

    print(f"[media] Загружено новых изображений: {len(missing)}, всего доступно: {len(existing)}.")
    return existing


def attach_base_product_images(pg_container: str, pg_user: str, pg_db: str, media_map: dict[str, str]) -> None:
    values = []
    for prod_id, img_file in BASE_PRODUCT_IMAGE_FILE.items():
        media_id = media_map.get(f"seed_{img_file}")
        if media_id:
            values.append(f"('{prod_id}'::uuid, '{media_id}'::uuid, 0)")
    if not values:
        return
    sql = (
        "INSERT INTO catalog.product_images (product_id, media_id, sort_order) VALUES\n"
        + ",\n".join(values)
        + "\nON CONFLICT DO NOTHING;"
    )
    psql_exec(pg_container, pg_user, pg_db, sql)


def reindex_elasticsearch(
    pg_container: str,
    pg_user: str,
    pg_db: str,
    es_url: str | None,
    es_container: str | None,
    catalog_url: str | None,
    reset: bool = False,
    batch_size: int = 2000,
) -> int:
    def es_request(method: str, path: str, payload: bytes | None = None, content_type: str | None = None) -> tuple[int, str]:
        if es_url:
            hdrs = {"Content-Type": content_type} if content_type else {}
            req = urllib.request.Request(f"{es_url.rstrip('/')}{path}", data=payload, headers=hdrs, method=method)
            try:
                with urllib.request.urlopen(req, timeout=60) as resp:
                    return resp.status, resp.read().decode("utf-8", errors="replace")
            except urllib.error.HTTPError as e:
                return e.code, e.read().decode("utf-8", errors="replace")
        if es_container:
            cmd = ["docker", "exec", "-i", es_container, "curl", "-sS", "-w", "\n%{http_code}", "-X", method]
            if content_type:
                cmd.extend(["-H", f"Content-Type: {content_type}"])
            if payload is not None:
                cmd.extend(["--data-binary", "@-"])
            cmd.append(f"http://127.0.0.1:9200{path}")
            res = subprocess.run(cmd, input=payload, capture_output=True)
            out = res.stdout.decode("utf-8", errors="replace")
            if res.returncode != 0:
                raise RuntimeError(f"curl inside {es_container} failed: {res.stderr.decode('utf-8', errors='replace')}")
            body, _, code = out.rpartition("\n")
            return int(code.strip()), body
        raise RuntimeError("Не указан ни --es-url, ни ES-контейнер для индексации")

    status, _ = es_request("GET", "/products")
    if status == 404:
        if catalog_url:
            try:
                http_json("GET", f"{catalog_url.rstrip('/')}/api/v1/catalog/products?size=1")
            except Exception:
                pass
        status, _ = es_request("GET", "/products")
        if status == 404:
            raise RuntimeError("Индекс 'products' не найден в Elasticsearch. Сначала запустите сервис catalog, чтобы он создал индекс с маппингом.")

    if reset:
        print("[es] Очищаю старые документы в индексе 'products' (--reset)...")
        code, body = es_request(
            "POST",
            "/products/_delete_by_query?conflicts=proceed&refresh=true",
            b'{"query":{"match_all":{}}}',
            "application/json",
        )
        if code >= 300:
            raise RuntimeError(f"ES _delete_by_query error ({code}): {body[:500]}")

    total_str = psql_exec(pg_container, pg_user, pg_db, "SELECT count(*) FROM catalog.products;", fetch=True).strip()
    total_rows = int(total_str)
    print(f"[es] Начинаю батчевую индексацию {total_rows} товаров в Elasticsearch (batch={batch_size})...")

    indexed = 0
    offset = 0
    # Курсорная пагинация по id быстрее OFFSET при больших объёмах
    last_id = "00000000-0000-0000-0000-000000000000"
    while True:
        sql = f"""
        WITH batch AS (
            SELECT
                p.id,
                p.seller_id,
                p.category_id,
                c.slug AS category_slug,
                (c.is_active AND COALESCE(parent.is_active, true)) AS category_active,
                p.status,
                p.title,
                p.description,
                p.price,
                to_char(p.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS created_at_iso
            FROM catalog.products p
            JOIN catalog.categories c ON c.id = p.category_id
            LEFT JOIN catalog.categories parent ON parent.id = c.parent_id
            WHERE p.id > '{last_id}'::uuid
            ORDER BY p.id
            LIMIT {batch_size}
        )
        SELECT
            id::text,
            json_build_object(
                '_class', 'catalog.infrastructure.search.ProductDocument',
                'id', id::text,
                'productId', id::text,
                'sellerId', seller_id::text,
                'categoryId', category_id::text,
                'categorySlug', category_slug,
                'categoryActive', category_active,
                'status', status,
                'title', title,
                'description', description,
                'price', price,
                'createdAt', created_at_iso
            )::text
        FROM batch;
        """
        raw = psql_exec(pg_container, pg_user, pg_db, sql, fetch=True)
        lines = [ln for ln in raw.splitlines() if ln.strip()]
        if not lines:
            break

        ndjson_parts: list[str] = []
        for ln in lines:
            doc_id, doc_json = ln.split("|", 1)
            last_id = doc_id
            ndjson_parts.append(json.dumps({"index": {"_index": "products", "_id": doc_id}}))
            ndjson_parts.append(doc_json)
        ndjson_payload = ("\n".join(ndjson_parts) + "\n").encode("utf-8")

        code, resp_body = es_request("POST", "/_bulk", ndjson_payload, "application/x-ndjson")
        if code >= 300:
            raise RuntimeError(f"ES _bulk error ({code}): {resp_body[:500]}")
        parsed = json.loads(resp_body)
        if parsed.get("errors"):
            raise RuntimeError(f"ES _bulk item errors: {resp_body[:500]}")

        indexed += len(lines)
        offset += len(lines)
        if indexed % 10000 == 0 or indexed == total_rows:
            print(f"[es] Проиндексировано {indexed}/{total_rows}...")

    es_request("POST", "/products/_refresh")
    return indexed


def main() -> int:
    parser = argparse.ArgumentParser(description="HighLoad-сидер данных для Т-Маркета")
    parser.add_argument("--products", type=int, default=200000, help="Итоговое число товаров (по умолчанию 200000)")
    parser.add_argument("--sellers", type=int, default=20, help="Количество продавцов (минимум 2)")
    parser.add_argument("--buyers", type=int, default=100, help="Количество покупателей (минимум 2)")
    parser.add_argument("--pg-container", default=None, help="Имя Docker-контейнера PostgreSQL (автопоиск по умолчанию)")
    parser.add_argument("--pg-user", default="marketplace", help="Пользователь PostgreSQL")
    parser.add_argument("--pg-db", default="marketplace", help="База данных PostgreSQL")
    parser.add_argument("--es-container", default=None, help="Имя Docker-контейнера Elasticsearch (если не задан --es-url)")
    parser.add_argument("--es-url", default=None, help="URL Elasticsearch, например http://127.0.0.1:9200")
    parser.add_argument("--auth-url", default="http://127.0.0.1:8080", help="URL Auth сервиса")
    parser.add_argument("--media-url", default="http://127.0.0.1:8082", help="URL Media сервиса")
    parser.add_argument("--catalog-url", default="http://127.0.0.1:8083", help="URL Catalog сервиса")
    parser.add_argument("--skip-images", action="store_true", help="Не загружать изображения через Media API")
    parser.add_argument("--skip-es", action="store_true", help="Не индексировать в Elasticsearch напрямую")
    parser.add_argument("--reset", action="store_true", help="Очистить таблицы auth и catalog перед заливкой (media остаётся)")
    parser.add_argument("--batch-size", type=int, default=25000, help="Размер SQL-бача при генерации товаров")
    args = parser.parse_args()

    if args.sellers < 2 or args.buyers < 2:
        parser.error("--sellers и --buyers должны быть >= 2")

    started = time.time()
    pg_container = args.pg_container or detect_container(["marketplace-backend--db", "marketplace_postgres", "postgres"])
    if not pg_container:
        print("Не найден запущенный контейнер PostgreSQL. Укажите --pg-container.", file=sys.stderr)
        return 1

    es_url = args.es_url
    es_container = args.es_container
    if not args.skip_es and not es_url and not es_container:
        try:
            http_json("GET", "http://127.0.0.1:9200/_cluster/health")
            es_url = "http://127.0.0.1:9200"
        except Exception:
            es_container = detect_container(["elasticsearch"])

    print(f"[pg] Контейнер: {pg_container} (db={args.pg_db}, user={args.pg_user})")

    if args.reset:
        print("[pg] Очищаю таблицы catalog и auth (--reset)...")
        psql_exec(
            pg_container,
            args.pg_user,
            args.pg_db,
            "TRUNCATE TABLE catalog.product_images, catalog.products, catalog.categories, "
            "auth.buyer_profiles, auth.seller_profiles, auth.users CASCADE;",
        )

    print(f"[pg] Заливаю пользователей (sellers={args.sellers}, buyers={args.buyers}, admin=1) и категории...")
    psql_exec(pg_container, args.pg_user, args.pg_db, build_users_and_categories_sql(args.sellers, args.buyers))

    media_map: dict[str, str] = {}
    if not args.skip_images:
        try:
            media_map = upload_seed_images(pg_container, args.pg_user, args.pg_db, args.auth_url, args.media_url)
        except Exception as ex:
            print(f"[media] Предупреждение: не удалось загрузить картинки через Media API ({ex}). Продолжаю без них.", file=sys.stderr)

    print("[pg] Заливаю 18 базовых демо-товаров...")
    psql_exec(pg_container, args.pg_user, args.pg_db, build_base_products_sql())
    if media_map:
        attach_base_product_images(pg_container, args.pg_user, args.pg_db, media_map)

    extra_count = max(0, args.products - 18)
    if extra_count > 0:
        print(f"[pg] Генерирую {extra_count} HighLoad-товаров чанками по {args.batch_size}...")
        start_n = 1
        while start_n <= extra_count:
            end_n = min(extra_count, start_n + args.batch_size - 1)
            sql = build_bulk_products_chunk_sql(start_n, end_n, args.sellers, media_map)
            psql_exec(pg_container, args.pg_user, args.pg_db, sql)
            print(f"[pg] Товары {start_n}..{end_n} готовы.")
            start_n = end_n + 1

    counts = psql_exec(
        pg_container,
        args.pg_user,
        args.pg_db,
        """
        SELECT
            (SELECT count(*) FROM auth.users) AS users_cnt,
            (SELECT count(*) FROM catalog.categories) AS cats_cnt,
            (SELECT count(*) FROM catalog.products) AS prods_cnt,
            (SELECT count(*) FROM catalog.product_images) AS imgs_cnt;
        """,
        fetch=True,
    ).strip()
    print(f"[pg] Итого в БД (users|categories|products|product_images): {counts}")

    if not args.skip_es:
        reindex_elasticsearch(pg_container, args.pg_user, args.pg_db, es_url, es_container, args.catalog_url, reset=args.reset)

    elapsed = time.time() - started
    print(f"Готово за {elapsed:.1f} сек.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
