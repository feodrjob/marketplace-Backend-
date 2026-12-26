package catalog.infrastructure.search

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.elasticsearch.core.ElasticsearchOperations
import org.springframework.data.elasticsearch.core.IndexOperations
import org.springframework.data.elasticsearch.core.document.Document
import java.time.Instant
import java.util.UUID

class ElasticsearchProductIndexRepositoryCoverageTest {
    @Test
    @DisplayName("Индекс пропускает создание, пустую пачку и удаление без индекса")
    fun coversIndexLifecycleBranches() {
        val operations = mock(ElasticsearchOperations::class.java)
        val indexOps = mock(IndexOperations::class.java)
        `when`(operations.indexOps(ProductDocument::class.java)).thenReturn(indexOps)
        val repository = ElasticsearchProductIndexRepository(operations)

        `when`(indexOps.exists()).thenReturn(true)
        repository.ensureIndexExists()
        verify(indexOps, never()).create()

        `when`(indexOps.exists()).thenReturn(false)
        `when`(indexOps.createMapping()).thenReturn(Document.create())
        repository.ensureIndexExists()
        verify(indexOps).create()

        val titleOnly = Document.create()
        titleOnly["properties"] = mapOf("title" to "bad")
        `when`(indexOps.createMapping()).thenReturn(titleOnly)
        repository.ensureIndexExists()

        val mapped = Document.create()
        mapped["properties"] = mapOf("title" to mutableMapOf("type" to "text"))
        `when`(indexOps.createMapping()).thenReturn(mapped)
        repository.ensureIndexExists()

        repository.saveAll(emptyList())
        val document = ProductDocument(
            id = UUID.randomUUID().toString(),
            sellerId = UUID.randomUUID().toString(),
            categoryId = UUID.randomUUID().toString(),
            categorySlug = "books",
            categoryActive = true,
            status = "ACTIVE",
            title = "Book",
            price = 10,
            createdAt = Instant.parse("2026-12-26T00:00:00Z"),
        )
        `when`(indexOps.exists()).thenReturn(true)
        repository.saveAll(listOf(document), refresh = false)
        repository.save(document)
        repository.refresh()
        repository.deleteById(UUID.fromString(document.id))

        `when`(indexOps.exists()).thenReturn(false)
        repository.refresh()
        repository.deleteById(UUID.randomUUID())
    }
}
