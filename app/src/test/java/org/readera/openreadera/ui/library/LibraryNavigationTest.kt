package org.readera.openreadera.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryNavigationTest {
    @Test fun everySectionHasExactlyOneTabGroup() {
        val sections = LibraryDestination.entries.flatMap { it.sections }
        assertEquals(LibrarySection.entries.size, sections.size)
        assertEquals(LibrarySection.entries.toSet(), sections.toSet())
        LibraryDestination.entries.forEach { group ->
            group.sections.forEach { assertEquals(group, libraryDestination(it)) }
        }
    }
}
