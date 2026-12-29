package com.shinibourne.dutchman

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.ui.AppIcon
import com.shinibourne.dutchman.ui.BackHandler
import com.shinibourne.dutchman.ui.BackKey
import com.shinibourne.dutchman.ui.iconPainter
import com.shinibourne.dutchman.ui.image.PosterImage
import com.shinibourne.dutchman.ui.isBigScreen
import com.shinibourne.dutchman.ui.screens.LicencesScreen
import com.shinibourne.dutchman.ui.theme.BrandFont
import com.shinibourne.dutchman.ui.theme.DutchmanTheme
import org.jetbrains.skia.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared screens really draw on a PC: the fonts and icons are found and nothing Android-only is touched. */
class ScreensDrawTest {
    /** How many pixels are not empty. */
    private fun draw(width: Int, height: Int, content: @Composable () -> Unit): Int {
        val scene = ImageComposeScene(width, height) { DutchmanTheme(content) }
        try {
            scene.render(0)
            val bitmap = Bitmap.makeFromImage(scene.render(1_000_000_000))
            return (0 until height).sumOf { y -> (0 until width).count { x -> bitmap.getColor(x, y) != 0 } }
        } finally {
            scene.close()
        }
    }

    @Test fun everyIconDraws() {
        for (icon in AppIcon.entries) {
            assertTrue(icon.name, draw(48, 48) { Icon(iconPainter(icon), null, Modifier.size(48.dp), Color.White) } > 100)
        }
    }

    @Test fun everyFontDraws() {
        assertTrue(draw(400, 200) {
            Column {
                Text("Dutchman", color = Color.White, fontFamily = BrandFont)
                Text("Captain's quarters", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("Crew favourites", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        } > 500)
    }

    @Test fun aTitleWithoutAPosterDraws() {
        assertTrue(draw(108, 160) { PosterImage(null, "The Black Pearl") } > 10_000)
    }

    @Test fun aWholeScreenDraws() {
        assertTrue(draw(1280, 800) { LicencesScreen(onBack = {}) } > 1_000_000)
    }

    @Test fun theWindowDecidesTheLayout() {
        var big = false
        draw(1280, 800) { big = isBigScreen() }
        assertTrue(big)
        draw(400, 800) { big = isBigScreen() }
        assertFalse(big)
    }

    @Test fun backGoesToTheNewestHandlerOnScreen() {
        val pressed = mutableListOf<String>()
        val scene = ImageComposeScene(10, 10) {
            BackHandler { pressed += "page" }
            BackHandler { pressed += "sheet" }
            BackHandler(enabled = false) { pressed += "off" }
        }
        scene.render()
        assertTrue(BackKey.press())
        scene.close()
        assertEquals(listOf("sheet"), pressed)
        assertFalse(BackKey.press())
    }
}
