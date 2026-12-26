package catalog.domain.service

import catalog.domain.model.CategoryModel
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.UUID

class CategoryVisibilityEdgeTest {
    @Test
    @DisplayName("Цикл, дубликат и пустая категория скрываются")
    fun hidesCyclesDuplicatesAndMissingParents() {
        val id = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val other = UUID.fromString("00000000-0000-0000-0000-000000000002")
        val visibility = CategoryVisibility()
        val cycle = CategoryModel(id, other, "A", "a", 0, true)
        val back = CategoryModel(other, id, "B", "b", 0, true)
        assertTrue(visibility.visible(listOf(cycle, back)).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { visibility.index(listOf(cycle, cycle)) }
        assertFalse(visibility.isVisible(null, emptyMap()))
        assertThrows(IllegalArgumentException::class.java) { CategoryModel(id, id, "Self", "self", 0, true) }
        assertThrows(IllegalArgumentException::class.java) { CategoryModel(id, null, " ", "slug", 0, true) }
        assertThrows(IllegalArgumentException::class.java) { CategoryModel(id, null, "Name", "x".repeat(101), 0, true) }
    }
}
