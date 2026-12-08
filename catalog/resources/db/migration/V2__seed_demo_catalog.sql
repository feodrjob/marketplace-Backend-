-- Демо-данные для сервиса catalog (схема catalog).
-- Скрипт идемпотентен: повторный запуск безопасен благодаря ON CONFLICT DO NOTHING.
-- Цены указаны в целых бонусах (BIGINT > 0).
-- seller_id соответствуют пользователям из auth V2__seed_demo_users.sql.


-- Корневые категории витрины
INSERT INTO catalog.categories (id, parent_id, name, slug, sort_order, is_active)
VALUES
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa001', NULL, 'Электроника', 'electronics', 1, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa002', NULL, 'Одежда и мерч', 'merch', 2, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa003', NULL, 'Дом и офис', 'home-office', 3, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa004', NULL, 'Книги и канцелярия', 'books-stationery', 4, true),
    ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa099', NULL, 'Архивная категория', 'archived-category', 99, false)
ON CONFLICT DO NOTHING;

-- Подкатегории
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

-- Товары (18 позиций: 15 ACTIVE, 2 HIDDEN, 1 ARCHIVED; 1 в неактивной категории)
INSERT INTO catalog.products (id, seller_id, category_id, title, description, price, status)
VALUES
    -- ООО «ТехноМерч» (11111111-1111-4111-8111-111111111101)
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc001',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001',
        'Беспроводные наушники T-Sound Pro',
        'Полноразмерные наушники с активным шумоподавлением (ANC), до 35 часов работы от одного заряда и подключением по Bluetooth 5.3.',
        8500,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc002',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001',
        'Портативная колонка Mini Beat',
        'Компактная Bluetooth-колонка с защитой от влаги IPX5 и чистым звуком для поездок и отдыха.',
        3200,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc003',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002',
        'Пауэрбанк 20000 мАч USB-C PD',
        'Внешний аккумулятор с быстрой зарядкой 65 Вт, подходит для зарядки ноутбука и смартфона одновременно.',
        4100,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc004',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002',
        'Беспроводная зарядная станция 3-в-1',
        'Складная магнитная подставка для одновременной зарядки смартфона, часов и наушников на рабочем столе.',
        3600,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc005',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb002',
        'USB-C хаб 7-в-1 с HDMI 4K',
        'Алюминиевый адаптер для ноутбука: HDMI 4K, 3 порта USB 3.0, картридер SD/microSD и сквозная зарядка PD 100 Вт.',
        2700,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc006',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003',
        'Фирменное худи T-Market Oversize',
        'Плотный футер без начёса (380 г/м²), 100% хлопок, свободный крой и вышивка на груди. Цвет графит.',
        4500,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc007',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003',
        'Свитшот базовый бежевый',
        'Мягкий свитшот унисекс из органического хлопка с минималистичным логотипом на рукаве.',
        3800,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc008',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004',
        'Футболка «Deploy on Friday»',
        'Классическая чёрная футболка из плотного хлопка 220 г/м² с устойчивым шелкографическим принтом.',
        1600,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc009',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb004',
        'Кепка хлопковая тёмно-синяя',
        'Шестиклинка из плотного твила с металлической застёжкой и объёмной вышивкой.',
        1100,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc010',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb001',
        'Механическая клавиатура Compact 75%',
        'Беспроводная механическая клавиатура с тихими линейными свитчами и горячей заменой клавиш (черновик).',
        12500,
        'HIDDEN'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc011',
        '11111111-1111-4111-8111-111111111101',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb003',
        'Зимняя куртка-анорак (прошлая коллекция)',
        'Лимитированная коллекция прошлого сезона, снята с витрины.',
        9900,
        'ARCHIVED'
    ),

    -- ИП Соколова А.В. (11111111-1111-4111-8111-111111111102)
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc012',
        '11111111-1111-4111-8111-111111111102',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005',
        'Термокружка вакуумная 450 мл',
        'Нержавеющая сталь с матовым покрытием, держит тепло до 8 часов, крышка с защитой от проливания.',
        1450,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc013',
        '11111111-1111-4111-8111-111111111102',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb005',
        'Керамическая кружка с пробковым дном',
        'Уютная матовая кружка объёмом 350 мл для кофе и чая на рабочем столе.',
        850,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc014',
        '11111111-1111-4111-8111-111111111102',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006',
        'Фетровый коврик на стол 90x40 см',
        'Большой настольный коврик из износостойкого войлока для клавиатуры, мыши и ноутбука.',
        1200,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc015',
        '11111111-1111-4111-8111-111111111102',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb006',
        'Плед мягкий с рукавами',
        'Тёплый флисовый плед для комфортной работы из дома в прохладную погоду.',
        2400,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc016',
        '11111111-1111-4111-8111-111111111102',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb007',
        'Книга «Designing Data-Intensive Applications»',
        'Классическое руководство Мартина Клеппмана по проектированию высоконагруженных распределённых систем.',
        2900,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc017',
        '11111111-1111-4111-8111-111111111102',
        'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb008',
        'Блокнот в точку A5 + металлическая ручка',
        'Плотная кремовая бумага 120 г/м², твёрдая обложка, закладка-ляссе и роллер в комплекте.',
        650,
        'ACTIVE'
    ),
    (
        'cccccccc-cccc-4ccc-8ccc-ccccccccc018',
        '11111111-1111-4111-8111-111111111102',
        'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaa099',
        'Тестовый товар в неактивной категории',
        'Товар привязан к неактивной категории (is_active = false) для проверки скрытия с витрины.',
        500,
        'ACTIVE'
    )
ON CONFLICT DO NOTHING;

