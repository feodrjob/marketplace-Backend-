package auth.DAO.repositoryImpl

import auth.domain.repository.*
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Repository
class SellerDirectoryImpl(private val jdbc: JdbcTemplate) : SellerDirectory {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun search(query: String, page: Int, size: Int): SellerOptionPage {
        val predicate = """FROM auth.users u JOIN auth.seller_profiles s ON s.user_id=u.id
            WHERE u.role='SELLER' AND (position(lower(?) in lower(s.company_name))>0 OR position(lower(?) in lower(u.email))>0)"""
        val total = jdbc.queryForObject("SELECT count(*) $predicate", Long::class.java, query, query) ?: 0L
        val items = jdbc.query(
            "SELECT u.id,s.company_name,u.email $predicate ORDER BY lower(s.company_name),u.id LIMIT ? OFFSET ?",
            { row, _ -> SellerOption(row.getObject("id", UUID::class.java), row.getString("company_name"), row.getString("email")) },
            query, query, size, page.toLong() * size,
        )
        return SellerOptionPage(items, page, size, total)
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun searchPublic(query: String, page: Int, size: Int): PublicSellerPage {
        val predicate = """FROM auth.users u JOIN auth.seller_profiles s ON s.user_id=u.id
            WHERE u.role='SELLER'
              AND position(lower(?) in lower(s.company_name))>0
              AND NOT EXISTS (
                  SELECT 1 FROM auth.user_restrictions r
                  WHERE r.user_id = u.id
                    AND r.type = 'LOGIN'
                    AND (r.expires_at IS NULL OR r.expires_at > CURRENT_TIMESTAMP)
              )"""
        val total = jdbc.queryForObject("SELECT count(*) $predicate", Long::class.java, query) ?: 0L
        val items = jdbc.query(
            "SELECT u.id,s.company_name,s.description $predicate ORDER BY lower(s.company_name),u.id LIMIT ? OFFSET ?",
            { row, _ ->
                PublicSellerOption(
                    row.getObject("id", UUID::class.java),
                    row.getString("company_name"),
                    row.getString("description"),
                )
            },
            query, size, page.toLong() * size,
        )
        return PublicSellerPage(items, page, size, total)
    }
}
