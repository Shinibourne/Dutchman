package com.shinibourne.dutchman.settings

import com.shinibourne.dutchman.data.about.Licences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LicencesTest {
    @Test fun everyLicenceHasItsText() {
        // Unit tests run with the module as the working directory.
        for (licence in Licences.all) {
            assertTrue(licence.asset, File("src/main/assets/licenses/${licence.asset}").length() > 0)
        }
    }

    @Test fun namesAreUnique() {
        // The list uses them as keys: a duplicate crashes the screen.
        assertEquals(Licences.all.size, Licences.all.map { it.name }.toSet().size)
    }

    @Test fun everyTextIsUsed() {
        val used = Licences.all.map { it.asset }.toSet()
        assertEquals(emptyList<String>(), File("src/main/assets/licenses").list()!!.filter { it !in used })
    }
}
