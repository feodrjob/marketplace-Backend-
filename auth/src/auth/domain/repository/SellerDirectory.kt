package auth.domain.repository

import java.util.UUID

data class SellerOption(val sellerId: UUID, val companyName: String, val email: String?)
data class SellerOptionPage(val items: List<SellerOption>, val page: Int, val size: Int, val total: Long)
interface SellerDirectory {
    fun search(query: String, page: Int, size: Int): SellerOptionPage
}
