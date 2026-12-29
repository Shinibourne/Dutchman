package com.shinibourne.dutchman.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.shinibourne.dutchman.screens.R
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

// What the shared screens need from the system. The PC has a file with the same functions.

/** The size of the app's window. */
@Composable
fun screenWidthDp(): Int = LocalConfiguration.current.screenWidthDp

@Composable
fun screenHeightDp(): Int = LocalConfiguration.current.screenHeightDp

/** Changes when the device is turned. */
@Composable
fun screenOrientation(): Int = LocalConfiguration.current.orientation

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

@Composable
fun iconPainter(icon: AppIcon): Painter = painterResource(
    when (icon) {
        AppIcon.WHEEL -> R.drawable.ic_ship_wheel
        AppIcon.MOVIES -> R.drawable.ic_nav_movie
        AppIcon.TV -> R.drawable.ic_nav_tv
        AppIcon.ASIA -> R.drawable.ic_nav_public
        AppIcon.EYE -> R.drawable.ic_eye
        AppIcon.EYE_OFF -> R.drawable.ic_eye_off
    }
)

/** Returns what opens "Save as" with a suggested name. */
@Composable
fun rememberFileSaver(mimeType: String, onPicked: (PickedFile) -> Unit): (name: String) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri ->
        if (uri != null) onPicked(UriFile(context.applicationContext, uri))
    }
    return { name -> launcher.launch(name) }
}

/** Returns what opens the file picker, for any kind of file. */
@Composable
fun rememberFileOpener(onPicked: (PickedFile) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPicked(UriFile(context.applicationContext, uri))
    }
    return { launcher.launch(arrayOf("*/*")) }
}

private class UriFile(private val context: Context, private val uri: Uri) : PickedFile {
    override fun read(): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file")

    override fun write(): OutputStream =
        context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the file")
}
