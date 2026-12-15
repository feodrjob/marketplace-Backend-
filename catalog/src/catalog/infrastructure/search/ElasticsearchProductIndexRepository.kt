package catalog.infrastructure.search

import org.springframework.data.elasticsearch.core.ElasticsearchOperations
import org.springframework.data.elasticsearch.core.document.Document
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder
import org.springframework.stereotype.Repository
import java.util.UUID

/**
 * Инфраструктурный репозиторий записи и управления индексом товаров в Elasticsearch.
 */
@Repository
class ElasticsearchProductIndexRepository(
    private val elasticsearchOperations: ElasticsearchOperations,
) {
    private val indexCoordinates = IndexCoordinates.of(ProductDocument.INDEX_NAME)

    fun ensureIndexExists() {
        val indexOps = elasticsearchOperations.indexOps(ProductDocument::class.java)
        if (!indexOps.exists()) {
            indexOps.create()
            indexOps.putMapping(buildProductMapping(indexOps.createMapping()))
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun buildProductMapping(mapping: Document): Document {
        val properties = (mapping["properties"] as? Map<String, Any>)?.toMutableMap() ?: return mapping
        val titleMapping = (properties["title"] as? Map<String, Any>)?.toMutableMap() ?: return mapping
        titleMapping["index_prefixes"] = mapOf(
            "min_chars" to MIN_INDEX_PREFIX_CHARS,
            "max_chars" to MAX_INDEX_PREFIX_CHARS,
        )
        properties["title"] = titleMapping
        val updated = Document.create()
        updated.putAll(mapping)
        updated["properties"] = properties
        return updated
    }

    fun save(document: ProductDocument) {
        ensureIndexExists()
        val query = IndexQueryBuilder()
            .withId(document.id)
            .withObject(document)
            .build()
        elasticsearchOperations.index(query, indexCoordinates)
        elasticsearchOperations.indexOps(ProductDocument::class.java).refresh()
    }

    fun saveAll(documents: List<ProductDocument>, refresh: Boolean = true) {
        ensureIndexExists()
        if (documents.isEmpty()) return
        val queries = documents.map { doc ->
            IndexQueryBuilder()
                .withId(doc.id)
                .withObject(doc)
                .build()
        }
        elasticsearchOperations.bulkIndex(queries, indexCoordinates)
        if (refresh) {
            elasticsearchOperations.indexOps(ProductDocument::class.java).refresh()
        }
    }

    fun refresh() {
        val indexOps = elasticsearchOperations.indexOps(ProductDocument::class.java)
        if (indexOps.exists()) {
            indexOps.refresh()
        }
    }

    fun deleteById(productId: UUID) {
        val indexOps = elasticsearchOperations.indexOps(ProductDocument::class.java)
        if (!indexOps.exists()) return
        elasticsearchOperations.delete(productId.toString(), indexCoordinates)
        indexOps.refresh()
    }

    private companion object {
        const val MIN_INDEX_PREFIX_CHARS = 3
        const val MAX_INDEX_PREFIX_CHARS = 10
    }
}
