package com.cityofstars.uniapp.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubAppRegistryTest {
    private val entry = SubAppEntry("sample", "Sample", "sample/start")

    @Test
    fun emptyAssemblyHasNoEntries() {
        assertEquals(emptyList<SubAppEntry>(), SubAppRegistry(emptyList(), "home").entries)
    }

    @Test
    fun exposesDeclaredNameAndRouteEvenIfInputChanges() {
        val input = mutableListOf(entry)
        val registry = SubAppRegistry(input, "home")
        input.clear()
        val registered = registry.entries.single { it.id == "sample" }
        assertEquals("Sample", registered.displayName)
        assertEquals("sample/start", registered.entryRoute)
    }

    @Test
    fun duplicateIdIsRejected() {
        assertInvalid(entry, entry.copy(entryRoute = "other"))
    }

    @Test
    fun duplicateRouteIsRejected() {
        assertInvalid(entry, entry.copy(id = "other"))
    }

    @Test
    fun hostRouteIsReserved() {
        assertInvalid(entry.copy(entryRoute = "home"))
    }

    @Test
    fun blankMetadataIsRejected() {
        assertInvalid(entry.copy(id = " "))
        assertInvalid(entry.copy(displayName = ""))
        assertInvalid(entry.copy(entryRoute = ""))
    }

    private fun assertInvalid(vararg entries: SubAppEntry) {
        assertThrows(IllegalArgumentException::class.java) {
            SubAppRegistry(entries.toList(), "home")
        }
    }
}
