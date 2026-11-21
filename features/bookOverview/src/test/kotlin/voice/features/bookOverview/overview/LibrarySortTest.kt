package voice.features.bookOverview.overview

import org.junit.Assert.assertEquals
import org.junit.Test
import voice.core.data.*
import voice.features.bookOverview.book

class LibrarySortTest {
    @Test fun `missing authors remain last in either direction`() {
        val known = book(name = "Known", author = "Zadie")
        val missing = book(name = "Missing", author = null)
        listOf(false, true).forEach { descending ->
            val prefs = InterfacePreferences(sort = LibrarySort.AUTHOR, descending = descending)
            assertEquals(listOf(known.id, missing.id), listOf(missing, known).sortedWith(libraryComparator(prefs)).map { it.id })
        }
    }

    @Test fun `publishing date descends newest first and unknown last`() {
        val original = book(name = "Original")
        val old = original.copy(content = original.content.copy(year = 1990, name = "Old"))
        val new = original.copy(content = original.content.copy(year = 2026, name = "New"))
        val unknown = original.copy(content = original.content.copy(year = null, name = "Unknown"))
        assertEquals(
            listOf(
                "New",
                "Old",
                "Unknown",
            ),
            listOf(
                unknown,
                old,
                new,
            ).sortedWith(libraryComparator(InterfacePreferences(sort = LibrarySort.PUBLISHED, descending = true))).map {
                it.content.name
            },
        )
    }
}
