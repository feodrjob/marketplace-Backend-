-- Демо-данные для сервиса auth (схема auth).
-- Скрипт идемпотентен: повторный запуск безопасен благодаря ON CONFLICT DO NOTHING.
-- Пароль для всех тестовых аккаунтов: Demo1234!

BEGIN;

-- Пользователи: 2 продавца, 2 покупателя, 1 администратор
INSERT INTO auth.users (id, email, password_hash, role, department)
VALUES
    (
        '11111111-1111-4111-8111-111111111101',
        'seller.tech@tmarket.local',
        '$2a$10$C05.hqapKwNF4SjSh2ZUweWtOuPnzZgglxyyEg1OGaHZ6KKlGk9x6',
        'SELLER'::auth.user_role,
        NULL
    ),
    (
        '11111111-1111-4111-8111-111111111102',
        'seller.craft@tmarket.local',
        '$2a$10$C05.hqapKwNF4SjSh2ZUweWtOuPnzZgglxyyEg1OGaHZ6KKlGk9x6',
        'SELLER'::auth.user_role,
        NULL
    ),
    (
        '22222222-2222-4222-8222-222222222201',
        'buyer.ivan@tmarket.local',
        '$2a$10$C05.hqapKwNF4SjSh2ZUweWtOuPnzZgglxyyEg1OGaHZ6KKlGk9x6',
        'BUYER'::auth.user_role,
        NULL
    ),
    (
        '22222222-2222-4222-8222-222222222202',
        'buyer.maria@tmarket.local',
        '$2a$10$C05.hqapKwNF4SjSh2ZUweWtOuPnzZgglxyyEg1OGaHZ6KKlGk9x6',
        'BUYER'::auth.user_role,
        NULL
    ),
    (
        '33333333-3333-4333-8333-333333333301',
        'admin@tmarket.local',
        '$2a$10$C05.hqapKwNF4SjSh2ZUweWtOuPnzZgglxyyEg1OGaHZ6KKlGk9x6',
        'ADMIN'::auth.user_role,
        'Администрация'
    )
ON CONFLICT DO NOTHING;

-- Профили продавцов
INSERT INTO auth.seller_profiles (id, user_id, company_name, inn, description)
VALUES
    (
        '41111111-1111-4111-8111-111111111101',
        '11111111-1111-4111-8111-111111111101',
        'ООО «ТехноМерч»',
        '7701234567',
        'Корпоративный мерч, гаджеты и аксессуары для работы и дома.'
    ),
    (
        '41111111-1111-4111-8111-111111111102',
        '11111111-1111-4111-8111-111111111102',
        'ИП Соколова А.В.',
        '770234567890',
        'Бизнес-литература, канцелярия, пледы и товары для рабочего места.'
    )
ON CONFLICT DO NOTHING;

-- Профили покупателей
INSERT INTO auth.buyer_profiles (id, user_id, full_name, phone)
VALUES
    (
        '42222222-2222-4222-8222-222222222201',
        '22222222-2222-4222-8222-222222222201',
        'Иван Петров',
        '+79991112233'
    ),
    (
        '42222222-2222-4222-8222-222222222202',
        '22222222-2222-4222-8222-222222222202',
        'Мария Смирнова',
        '+79994445566'
    )
ON CONFLICT DO NOTHING;

COMMIT;
