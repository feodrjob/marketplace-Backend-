package catalog.infrastructure.search

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.ProductListingQuery
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.util.UUID

class ElasticsearchProductSearchRepositoryTest : ElasticsearchUnitTestConfiguration() {

    @Autowired
    private lateinit var searchRepository: ElasticsearchProductSearchRepository

    private val booksId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val autoId = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val hiddenCategoryId = UUID.fromString("00000000-0000-0000-0000-000000000003")
    private val sellerA = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val sellerB = UUID.fromString("00000000-0000-0000-0000-000000000011")

    @Test
    @DisplayName("US-2.2 ES: русская морфология, вес title > description, опечатки и сокрытие неактивных")
    fun searchesWithRussianMorphologyTypoAndVisibility() {
        val bookTitle = doc("00000000-0000-0000-0000-000000000101", "Новая книга", "учебник", 30L, booksId, "books", true, sellerA)
        val bookDesc = doc("00000000-0000-0000-0000-000000000102", "Фильтр", "сборник книг", 10L, autoId, "auto", true, sellerA)
        val hidden = doc("00000000-0000-0000-0000-000000000103", "Черновик книга", "книга", 5L, booksId, "books", true, sellerA, ProductStatus.HIDDEN)
        val closedCat = doc("00000000-0000-0000-0000-000000000104", "Секретная книга", "книга", 5L, hiddenCategoryId, "closed", false, sellerA)

        indexRepository.saveAll(listOf(bookTitle, bookDesc, hidden, closedCat))

        val found = searchRepository.search(ProductListingQuery.parse(text = "книги"))
        assertEquals(listOf(UUID.fromString(bookTitle.id), UUID.fromString(bookDesc.id)), found.productIds)
        assertEquals(2, found.total)

        val typo = searchRepository.search(ProductListingQuery.parse(text = "кнгиа"))
        assertEquals(UUID.fromString(bookTitle.id), typo.productIds.first())
        assertTrue(UUID.fromString(hidden.id) !in typo.productIds)
        assertTrue(UUID.fromString(closedCat.id) !in typo.productIds)

        val animals = doc("00000000-0000-0000-0000-000000000105", "Большая книга", "энциклопедия диких животных", 40L, booksId, "books", true, sellerA)
        indexRepository.save(animals)

        val withStopWord = searchRepository.search(ProductListingQuery.parse(text = "книги о животных"))
        assertEquals(listOf(UUID.fromString(animals.id)), withStopWord.productIds)
    }

    @Test
    @DisplayName("US-2.2 ES: фильтры цены, продавца, категорий (включая !=), сортировка и пагинация")
    fun filtersSortsAndPaginates() {
        val cheap = doc("00000000-0000-0000-0000-000000000201", "Дешёвая книга", null, 10L, booksId, "books", true, sellerA, createdAt = Instant.parse("2026-01-01T00:00:00Z"))
        val expensive = doc("00000000-0000-0000-0000-000000000202", "Дорогая книга", null, 50L, booksId, "books", true, sellerB, createdAt = Instant.parse("2026-01-02T00:00:00Z"))
        val wheel = doc("00000000-0000-0000-0000-000000000203", "Колесо", null, 15L, autoId, "auto", true, sellerA, createdAt = Instant.parse("2026-01-03T00:00:00Z"))

        indexRepository.saveAll(listOf(cheap, expensive, wheel))

        val priced = searchRepository.search(
            ProductListingQuery.parse(
                filters = listOf(ProductFilterClause("price", "10,20", false)),
                sort = "price,asc",
            ),
        )
        assertEquals(listOf(UUID.fromString(cheap.id), UUID.fromString(wheel.id)), priced.productIds)
        assertEquals(2, priced.total)

        val excludedSeller = searchRepository.search(
            ProductListingQuery.parse(
                filters = listOf(ProductFilterClause("sellerId", sellerA.toString(), true)),
            ),
        )
        assertEquals(listOf(UUID.fromString(expensive.id)), excludedSeller.productIds)

        val paged = searchRepository.search(
            ProductListingQuery.parse(
                filters = listOf(ProductFilterClause("category", "books,auto", false)),
                sort = "createdAt,desc",
                page = "1",
                size = "1",
            ),
        )
        assertEquals(listOf(UUID.fromString(expensive.id)), paged.productIds)
        assertEquals(3, paged.total)

        val rated = doc("00000000-0000-0000-0000-000000000204", "Рейтинг", null, 12L, booksId, "books", true, sellerA)
        indexRepository.saveAll(listOf(rated), refresh = true)
        val unpaged = searchRepository.search(
            ProductListingQuery(
                null, 10, 20, emptySet(), emptySet(), emptySet(), setOf("auto"), emptySet(), setOf(autoId),
                catalog.domain.model.ProductSort("rating", false), 0, 10, true,
            ),
        )
        assertTrue(unpaged.productIds.isNotEmpty())
        val ratingAsc = searchRepository.search(
            ProductListingQuery.parse(sort = "rating,asc", size = "10"),
        )
        assertTrue(ratingAsc.total >= 1)
        val excludedSlug = searchRepository.search(
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("category", "auto", true))),
        )
        assertTrue(UUID.fromString(wheel.id) !in excludedSlug.productIds)
        val excludedId = searchRepository.search(
            ProductListingQuery.parse(filters = listOf(ProductFilterClause("categoryId", autoId.toString(), true))),
        )
        assertTrue(UUID.fromString(wheel.id) !in excludedId.productIds)
        indexRepository.saveAll(emptyList())
        indexRepository.refresh()
        indexRepository.deleteById(UUID.fromString(rated.id))
    }

    @Test
    @DisplayName("US-2.2 ES: index_prefixes + match_bool_prefix (MAR-88, приоритет префикса над опечаткой, без середины слова)")
    fun searchesWithIndexPrefixesAndRanking() {
        val catalogItems = listOf(
            "Блок для записей" to "белая бумага 500 листов",
            "Блокнот в точку A5 + металлическая ручка" to "плотная кремовая бумага 120 г/м2",
            "Керамическая кружка с пробковым дном" to "уютная кружка 350 мл для кофе и чая",
            "Термокружка вакуумная 450 мл" to "нержавеющая сталь, держит тепло до 8 часов",
            "Зимняя куртка-анорак" to "утеплённая верхняя одежда",
            "Игровая консоль NextGen 1 ТБ" to "комплект с одним геймпадом",
            "Консольные диски PlayStation 5" to "подборка популярных игр на физических носителях",
            "Чайник электрический 1.7 л" to "подсветка и защита от включения без воды",
            "Новая книга" to "учебник по алгоритмам",
            "Телевизор 4K 55 дюймов" to "матрица QLED и Smart TV",
            "Холодильник двухкамерный" to "система No Frost",
            "Клавиатура механическая" to "тихие линейные свитчи",
            "Игровой монитор 27 дюймов" to "частота обновления 165 Гц",
            "Мониторный кронштейн настольный" to "газлифт для экранов до 32 дюймов",
            "Аккумуляторная отвертка" to "набор бит в кейсе",
            "Рюкзак городской для ноутбука" to "водоотталкивающая ткань",
            "Чемодан ручная кладь" to "корпус из поликарбоната",
            "Пылесос вертикальный беспроводной" to "контейнер для пыли 0.6 л",
            "Кроссовки беговые" to "амортизирующая подошва",
            "Беспроводные наушники T-Sound Pro" to "активное шумоподавление и Bluetooth 5.3",
            "Беспроводная зарядная станция 3-в-1" to "для смартфона, часов и наушников",
            "Кофемолка жерновая" to "18 степеней помола",
            "Фотоаппарат беззеркальный" to "китовый объектив 16-50 мм",
            "Автомобильный держатель для телефона" to "магнитное крепление на решётку",
            "Смартфон 256 ГБ" to "OLED-экран 120 Гц",
            "Мягкая игрушка Кот" to "плюшевый подарок",
            "Трикотажный свитер" to "шерсть мериноса",
            "Потолочный светильник" to "матовый рассеиватель",
            "USB-C хаб 7-в-1 с HDMI 4K" to "сквозная зарядка PD 100 Вт",
            "ТВ приставка 4K" to "поддержка Wi-Fi 6",
            "Яблоко сушёное 500 г" to "натуральные чипсы без сахара",
            "Молоко кокосовое 400 мл" to "без добавленного сахара",
            "Большая книга" to "энциклопедия диких животных",
        )

        val idByTitle = catalogItems.mapIndexed { index, (title, _) ->
            title to UUID.nameUUIDFromBytes("prefix-item-$index".toByteArray())
        }.toMap()
        val docs = catalogItems.map { (title, desc) ->
            doc(idByTitle.getValue(title).toString(), title, desc, 650L, booksId, "books", true, sellerA)
        }
        val titleById = idByTitle.entries.associate { (t, id) -> id to t }
        indexRepository.saveAll(docs)

        fun assertSearch(
            queryText: String,
            expectedPresent: List<String> = emptyList(),
            expectedOrdered: List<String> = emptyList(),
            expectedAbsent: List<String> = emptyList(),
            expectEmpty: Boolean = false,
        ) {
            val res = searchRepository.search(ProductListingQuery.parse(text = queryText, size = "100"))
            val foundTitles = res.productIds.map { titleById.getValue(it) }
            if (expectEmpty) {
                assertTrue(foundTitles.isEmpty(), "Query '$queryText': expected empty, got $foundTitles")
                return
            }
            for (title in expectedPresent) {
                assertTrue(title in foundTitles, "Query '$queryText': expected '$title' in $foundTitles")
            }
            for (title in expectedAbsent) {
                assertTrue(title !in foundTitles, "Query '$queryText': did NOT expect '$title' in $foundTitles")
            }
            if (expectedOrdered.size >= 2) {
                val indices = expectedOrdered.map { title ->
                    val idx = foundTitles.indexOf(title)
                    assertTrue(idx >= 0, "Query '$queryText': expected '$title' in $foundTitles")
                    idx
                }
                for (i in 0 until indices.size - 1) {
                    assertTrue(
                        indices[i] < indices[i + 1],
                        "Query '$queryText': expected '${expectedOrdered[i]}' before '${expectedOrdered[i + 1]}', got $foundTitles",
                    )
                }
            }
        }

        // MAR-88 и ключевые кейсы: точное > префикс (Блокнот) > опечатка (Яблоко)
        assertSearch(
            "блок",
            expectedOrdered = listOf("Блок для записей", "Блокнот в точку A5 + металлическая ручка", "Яблоко сушёное 500 г"),
            expectedAbsent = listOf("Молоко кокосовое 400 мл", "Керамическая кружка с пробковым дном"),
        )
        assertSearch("блокнот", expectedPresent = listOf("Блокнот в точку A5 + металлическая ручка"))
        assertSearch("консоль", expectedOrdered = listOf("Игровая консоль NextGen 1 ТБ", "Консольные диски PlayStation 5"))
        assertSearch("консоли", expectedPresent = listOf("Игровая консоль NextGen 1 ТБ", "Консольные диски PlayStation 5"))
        assertSearch("куртка", expectedPresent = listOf("Зимняя куртка-анорак"))
        assertSearch(
            "кружка",
            expectedPresent = listOf("Керамическая кружка с пробковым дном"),
            expectedAbsent = listOf("Термокружка вакуумная 450 мл"),
        )
        assertSearch("термокружка", expectedPresent = listOf("Термокружка вакуумная 450 мл"))

        // Префиксы длиной от 3 символов
        assertSearch("чай", expectedPresent = listOf("Чайник электрический 1.7 л"))
        assertSearch("теле", expectedPresent = listOf("Телевизор 4K 55 дюймов"))
        assertSearch("холод", expectedPresent = listOf("Холодильник двухкамерный"))
        assertSearch("клави", expectedPresent = listOf("Клавиатура механическая"))
        assertSearch("монитор", expectedOrdered = listOf("Игровой монитор 27 дюймов", "Мониторный кронштейн настольный"))
        assertSearch("аккум", expectedPresent = listOf("Аккумуляторная отвертка"))
        assertSearch("рюкз", expectedPresent = listOf("Рюкзак городской для ноутбука"))
        assertSearch("чемод", expectedPresent = listOf("Чемодан ручная кладь"))
        assertSearch("пылес", expectedPresent = listOf("Пылесос вертикальный беспроводной"))
        assertSearch("кросс", expectedPresent = listOf("Кроссовки беговые"))
        assertSearch("беспровод", expectedPresent = listOf("Беспроводные наушники T-Sound Pro", "Беспроводная зарядная станция 3-в-1", "Пылесос вертикальный беспроводной"))
        assertSearch("фото", expectedPresent = listOf("Фотоаппарат беззеркальный"))
        assertSearch("авто", expectedPresent = listOf("Автомобильный держатель для телефона"))
        assertSearch("кофе", expectedOrdered = listOf("Кофемолка жерновая", "Керамическая кружка с пробковым дном"))

        // Опечатки
        assertSearch("кнгиа", expectedPresent = listOf("Новая книга", "Большая книга"))
        assertSearch("наушнкии", expectedPresent = listOf("Беспроводные наушники T-Sound Pro"))
        assertSearch("клаватура", expectedPresent = listOf("Клавиатура механическая"))
        assertSearch("тилевизор", expectedPresent = listOf("Телевизор 4K 55 дюймов"))
        assertSearch("смартфн", expectedPresent = listOf("Смартфон 256 ГБ"))

        // Короткие слова, многословные запросы, стоп-слова и негатив
        assertSearch("кот", expectedPresent = listOf("Мягкая игрушка Кот"), expectedAbsent = listOf("Трикотажный свитер"))
        assertSearch("тв", expectedPresent = listOf("ТВ приставка 4K"), expectedAbsent = listOf("Потолочный светильник"))
        assertSearch("usb", expectedPresent = listOf("USB-C хаб 7-в-1 с HDMI 4K"))
        assertSearch("термокружка сталь", expectedPresent = listOf("Термокружка вакуумная 450 мл"))
        assertSearch("книги о животных", expectedPresent = listOf("Большая книга"))
        assertSearch("абракадабра", expectEmpty = true)
    }

    private fun doc(
        id: String,
        title: String,
        description: String?,
        price: Long,
        categoryId: UUID,
        categorySlug: String,
        categoryActive: Boolean,
        sellerId: UUID,
        status: ProductStatus = ProductStatus.ACTIVE,
        createdAt: Instant = Instant.parse("2026-01-01T00:00:00Z"),
    ): ProductDocument = ProductDocument(
        id = id,
        productId = id,
        sellerId = sellerId.toString(),
        categoryId = categoryId.toString(),
        categorySlug = categorySlug,
        categoryActive = categoryActive,
        status = status.name,
        title = title,
        description = description,
        price = price,
        createdAt = createdAt,
    )
}
