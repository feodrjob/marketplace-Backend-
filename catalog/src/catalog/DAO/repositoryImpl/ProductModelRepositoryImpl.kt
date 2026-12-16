package catalog.DAO.repositoryImpl

import catalog.DAO.mapper.ProductEntityMapper
import catalog.domain.model.ProductModel
import catalog.domain.repository.ManagedProductFilter
import catalog.domain.repository.ManagedProductSlice
import catalog.domain.repository.ProductRepository
import catalog.infrastructure.persistence.repository.ProductRepository as JpaProductRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Подключает доменное хранилище товаров к JPA.
 */
@Repository
@Transactional(readOnly = true)
class ProductModelRepositoryImpl(
    private val entities: JpaProductRepository,
    private val mapper: ProductEntityMapper,
    private val namedJdbc: NamedParameterJdbcTemplate,
) : ProductRepository {

    // Загружает все товары из БД.
    override fun findAll(): List<ProductModel> {
        return entities.findAll().map { mapper.toDomain(it) }
    }

    override fun findAllByIds(ids: Collection<UUID>): List<ProductModel> {
        return if (ids.isEmpty()) emptyList() else entities.findAllByIdIn(ids).map { mapper.toDomain(it) }
    }

    override fun findManaged(filter: ManagedProductFilter, page: Int, size: Int): ManagedProductSlice {
        val params = MapSqlParameterSource()
        val clauses = mutableListOf<String>()
        if (filter.sellerIds.isNotEmpty()) {
            clauses.add("seller_id IN (:sellerIds)")
            params.addValue("sellerIds", filter.sellerIds)
        }
        if (filter.categoryIds.isNotEmpty()) {
            clauses.add("category_id IN (:categoryIds)")
            params.addValue("categoryIds", filter.categoryIds)
        }
        if (filter.statuses.isNotEmpty()) {
            clauses.add("status IN (:statuses)")
            params.addValue("statuses", filter.statuses.map { it.name })
        }
        val where = if (clauses.isEmpty()) "" else "WHERE ${clauses.joinToString(" AND ")}"

        val total = namedJdbc.queryForObject(
            "SELECT COUNT(*) FROM catalog.products $where",
            params,
            Long::class.java,
        ) ?: 0L

        if (total == 0L) {
            return ManagedProductSlice(emptyList(), 0L)
        }

        params.addValue("limit", size)
        params.addValue("offset", page.toLong() * size)

        val ids = namedJdbc.query(
            """
            SELECT id
            FROM catalog.products
            $where
            ORDER BY created_at DESC, id ASC
            LIMIT :limit OFFSET :offset
            """.trimIndent(),
            params,
        ) { rs, _ -> rs.getObject("id", UUID::class.java) }

        if (ids.isEmpty()) {
            return ManagedProductSlice(emptyList(), total)
        }

        val byId = entities.findAllByIdIn(ids).map { mapper.toDomain(it) }.associateBy { it.id }
        return ManagedProductSlice(ids.mapNotNull { byId[it] }, total)
    }

    // Загружает товар по идентификатору.
    override fun findById(id: UUID): ProductModel? {
        return entities.findById(id)
            .map { mapper.toDomain(it) }
            .orElse(null)
    }
}