package catalog.web.mapper

import catalog.domain.model.ProductFilterClause
import catalog.exception.InvalidCatalogQueryException
import org.springframework.util.MultiValueMap

data class ManagedPageQuery(val page: Int, val size: Int, val filters: List<ProductFilterClause>) {
    companion object {
        fun parse(parameters: MultiValueMap<String, String>): ManagedPageQuery {
            val filters = mutableListOf<ProductFilterClause>()
            parameters.forEach { (name, values) ->
                if (values.size != 1) throw InvalidCatalogQueryException("Duplicate query parameter: $name")
                if (name != "page" && name != "size") {
                    val match = Regex("""f\[([A-Za-z][A-Za-z0-9]*)\]""").matchEntire(name)
                        ?: throw InvalidCatalogQueryException("Unknown query parameter: $name")
                    filters.add(ProductFilterClause(match.groupValues[1], values.single(), false))
                }
            }
            val page = number(parameters, "page", 0)
            val size = number(parameters, "size", 20)
            if (page < 0 || size !in 1..100) throw InvalidCatalogQueryException("Invalid page or size")
            return ManagedPageQuery(page, size, filters)
        }
        private fun number(p: MultiValueMap<String, String>, name: String, default: Int): Int =
            if (!p.containsKey(name)) default else p.getFirst(name)?.toIntOrNull()
                ?: throw InvalidCatalogQueryException("Invalid $name")
    }
}
