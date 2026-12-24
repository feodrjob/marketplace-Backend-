package catalog.infrastructure.search

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductListingQuery
import catalog.domain.model.ProductSearchResult
import catalog.domain.repository.ProductSearchRepository
import co.elastic.clients.elasticsearch._types.FieldValue
import co.elastic.clients.elasticsearch._types.ScriptSortType
import co.elastic.clients.elasticsearch._types.SortOptions
import co.elastic.clients.elasticsearch._types.SortOrder
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery
import co.elastic.clients.elasticsearch._types.query_dsl.Query
import co.elastic.clients.elasticsearch._types.query_dsl.ZeroTermsQuery
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.elasticsearch.client.elc.NativeQuery
import org.springframework.data.elasticsearch.core.ElasticsearchOperations
import org.springframework.stereotype.Repository
import java.util.UUID

/**
 * Инфраструктурный репозиторий поиска, фильтрации, сортировки и пагинации товаров в Elasticsearch (US-2.2).
 */
@Repository
class ElasticsearchProductSearchRepository(
    private val elasticsearchOperations: ElasticsearchOperations,
) : ProductSearchRepository {

    override fun search(query: ProductListingQuery): ProductSearchResult {
        val esQuery = buildBoolQuery(query)
        val pageable = if (query.unpaged) {
            PageRequest.of(0, MAX_UNPAGED_SIZE)
        } else {
            PageRequest.of(query.page, query.size)
        }

        val nativeQueryBuilder = NativeQuery.builder()
            .withQuery(esQuery)
            .withPageable(pageable)
            .withTrackTotalHits(true)
        if (query.sort?.field == "rating") {
            val dir = if (query.sort.ascending) SortOrder.Asc else SortOrder.Desc
            nativeQueryBuilder.withSort(
                SortOptions.of { s ->
                    s.script { sc ->
                        sc.type(ScriptSortType.Number)
                            .order(dir)
                            .script { scr ->
                                scr.source { src -> src.scriptString(RATING_SORT_SCRIPT) }
                            }
                    }
                },
                SortOptions.of { s ->
                    s.field { f -> f.field("productId").order(SortOrder.Asc) }
                },
            )
        } else {
            nativeQueryBuilder.withSort(buildSort(query))
        }
        val nativeQuery = nativeQueryBuilder.build()

        val hits = elasticsearchOperations.search(nativeQuery, ProductDocument::class.java)
        val ids = hits.searchHits.map { UUID.fromString(it.content.id) }
        return ProductSearchResult(
            productIds = ids,
            total = hits.totalHits.toInt(),
        )
    }

    private fun buildBoolQuery(query: ProductListingQuery): Query {
        val bool = BoolQuery.Builder()

        // Витрина показывает только ACTIVE товары в активной ветке категорий
        bool.filter(termQuery("status", ProductStatus.ACTIVE.name))
        bool.filter(Query.of { q -> q.term { t -> t.field("categoryActive").value(true) } })

        // Полнотекстовый поиск: каждое слово обязательно; приоритет: точное title > префикс title > опечатки title > description
        val text = query.text
        if (!text.isNullOrBlank()) {
            val words = text.trim().split(WHITESPACE_REGEX).filter { it.isNotBlank() }
            val allowZeroTerms = words.size > 1
            for (word in words) {
                bool.must(buildWordQuery(word, allowZeroTerms))
            }
        }

        // Диапазон цены
        if (query.priceMin != null || query.priceMax != null) {
            bool.filter(
                Query.of { q ->
                    q.range { r ->
                        r.number { n ->
                            n.field("price")
                            query.priceMin?.let { n.gte(it.toDouble()) }
                            query.priceMax?.let { n.lte(it.toDouble()) }
                            n
                        }
                    }
                },
            )
        }

        // Позитивные фильтры
        if (query.sellerIds.isNotEmpty()) {
            bool.filter(termsQuery("sellerId", query.sellerIds.map { it.toString() }))
        }
        if (query.categorySlugs.isNotEmpty()) {
            bool.filter(termsQuery("categorySlug", query.categorySlugs))
        }
        if (query.categoryIds.isNotEmpty()) {
            bool.filter(termsQuery("categoryId", query.categoryIds.map { it.toString() }))
        }

        // Негативные фильтры f[field]!=
        if (query.excludedSellerIds.isNotEmpty()) {
            bool.mustNot(termsQuery("sellerId", query.excludedSellerIds.map { it.toString() }))
        }
        if (query.excludedCategorySlugs.isNotEmpty()) {
            bool.mustNot(termsQuery("categorySlug", query.excludedCategorySlugs))
        }
        if (query.excludedCategoryIds.isNotEmpty()) {
            bool.mustNot(termsQuery("categoryId", query.excludedCategoryIds.map { it.toString() }))
        }

        return Query.of { q -> q.bool(bool.build()) }
    }

    private fun buildSort(query: ProductListingQuery): Sort {
        val sort = query.sort
        if (sort == null) {
            return if (query.text != null) {
                Sort.by(
                    Sort.Order.desc("_score"),
                    Sort.Order.desc("createdAt"),
                    Sort.Order.asc("productId"),
                )
            } else {
                Sort.by(
                    Sort.Order.desc("createdAt"),
                    Sort.Order.asc("productId"),
                )
            }
        }
        val esField = when (sort.field) {
            "rating" -> "ratingAvg"
            else -> sort.field
        }
        val primary = if (sort.ascending) Sort.Order.asc(esField) else Sort.Order.desc(esField)
        return Sort.by(primary, Sort.Order.asc("productId"))
    }

    private fun buildWordQuery(word: String, allowZeroTerms: Boolean): Query {
        val branches = mutableListOf(
            matchQuery(field = "title", word = word, boost = TITLE_EXACT_BOOST, allowZeroTerms = allowZeroTerms),
            matchQuery(field = "title", word = word, boost = TITLE_FUZZY_BOOST, fuzziness = "AUTO"),
            matchQuery(field = "description", word = word, boost = DESCRIPTION_EXACT_BOOST),
            matchQuery(field = "description", word = word, boost = DESCRIPTION_FUZZY_BOOST, fuzziness = "AUTO"),
        )
        if (word.count { it.isLetterOrDigit() } >= MIN_PREFIX_WORD_LENGTH) {
            branches.add(prefixQuery(word))
        }
        return Query.of { q ->
            q.disMax { d ->
                d.queries(branches).tieBreaker(0.0)
            }
        }
    }

    private fun matchQuery(
        field: String,
        word: String,
        boost: Float,
        fuzziness: String? = null,
        allowZeroTerms: Boolean = false,
    ): Query = Query.of { q ->
        q.match { m ->
            m.field(field)
                .query(word)
                .boost(boost)
            if (fuzziness != null) {
                m.fuzziness(fuzziness)
            }
            if (allowZeroTerms) {
                m.zeroTermsQuery(ZeroTermsQuery.All)
            }
            m
        }
    }

    private fun prefixQuery(word: String): Query = Query.of { q ->
        q.constantScore { cs ->
            cs.filter { f ->
                f.matchBoolPrefix { m ->
                    m.field("title").query(word)
                }
            }.boost(TITLE_PREFIX_BOOST)
        }
    }

    private fun termQuery(field: String, value: String): Query =
        Query.of { q -> q.term { t -> t.field(field).value(value) } }

    private fun termsQuery(field: String, values: Collection<String>): Query =
        Query.of { q ->
            q.terms { t ->
                t.field(field).terms { tv -> tv.value(values.map { FieldValue.of(it) }) }
            }
        }

    private companion object {
        const val MAX_UNPAGED_SIZE = 10_000
        const val MIN_PREFIX_WORD_LENGTH = 3
        const val TITLE_EXACT_BOOST = 30.0f
        const val TITLE_PREFIX_BOOST = 10.0f
        const val TITLE_FUZZY_BOOST = 3.0f
        const val DESCRIPTION_EXACT_BOOST = 0.5f
        const val DESCRIPTION_FUZZY_BOOST = 0.2f
        const val RATING_SORT_SCRIPT =
            "doc['reviewsCount'].size() > 0 && doc['reviewsCount'].value > 0 && doc['ratingAvg'].size() > 0 ? doc['ratingAvg'].value : 2.5"
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
