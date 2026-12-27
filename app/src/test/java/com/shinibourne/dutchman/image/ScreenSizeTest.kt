package com.shinibourne.dutchman.image

import com.shinibourne.dutchman.ui.ScreenSize
import com.shinibourne.dutchman.ui.image.ImageUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSizeTest {
    @Test fun phonesStaySmallEitherWayUp() {
        assertFalse(ScreenSize.isBig(360, 760))
        assertFalse(ScreenSize.isBig(412, 915))
        assertFalse(ScreenSize.isBig(915, 412))
    }

    @Test fun tabletsAreBigEitherWayUp() {
        assertTrue(ScreenSize.isBig(1280, 800))
        assertTrue(ScreenSize.isBig(800, 1280))
        assertTrue(ScreenSize.isBig(600, 960))
    }

    @Test fun aNarrowSplitScreenWindowIsSmall() = assertFalse(ScreenSize.isBig(420, 800))

    @Test fun widerSwapsOnlyTmdbBackdrops() {
        assertEquals(ImageUrls.BACKDROP_WIDE + "/a.jpg", ImageUrls.wider(ImageUrls.BACKDROP + "/a.jpg"))
        assertEquals("https://s4.anilist.co/b.jpg", ImageUrls.wider("https://s4.anilist.co/b.jpg"))
        assertEquals(null, ImageUrls.wider(null))
    }
}
