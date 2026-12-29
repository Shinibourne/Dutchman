package com.shinibourne.dutchman.ui

import java.io.InputStream
import java.io.OutputStream

/** A file the viewer chose. Both throw an IOException when it can't be opened; [write] replaces what was in it. */
interface PickedFile {
    fun read(): InputStream
    fun write(): OutputStream
}

/** The app's own icons; the rest come with Material. */
enum class AppIcon { WHEEL, MOVIES, TV, ASIA, EYE, EYE_OFF }
