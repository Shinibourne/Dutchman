package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.data.about.Licences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PcLicencesTest {
    @Test fun everyLicenceHasItsText() {
        for (licence in Licences.pc) assertNotNull(licence.asset, javaClass.classLoader.getResource("licenses/${licence.asset}"))
        assertEquals(Licences.pc.size, Licences.pc.map { it.name }.toSet().size)
    }
}
