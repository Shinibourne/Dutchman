package com.shinibourne.dutchman.desktop

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.shinibourne.dutchman.data.debrid.DebridSession
import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.ui.BackKey
import com.shinibourne.dutchman.ui.navigation.Screen
import com.shinibourne.dutchman.ui.navigation.titlePages
import kotlinx.coroutines.launch
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent

/** Escape and the mouse's back button. */
internal class BackPress {
    var goBack: () -> Boolean = { false }

    /** Whatever is open on the page closes first, then the page. False on Home, which stays. */
    fun press(): Boolean = BackKey.press() || goBack()

    /** Compose only knows the back button by its Windows number, so this listens below it. */
    private val mouse = AWTEventListener { event ->
        if (event is MouseEvent && event.id == MouseEvent.MOUSE_PRESSED && event.button > MouseEvent.BUTTON3) {
            AppLog.i("Mouse", "button ${event.button}")
            if (event.button == if (onWindows) WINDOWS_BACK else LINUX_BACK) press()
        }
    }

    fun listen() = Toolkit.getDefaultToolkit().addAWTEventListener(mouse, AWTEvent.MOUSE_EVENT_MASK)

    private companion object {
        const val WINDOWS_BACK = 4

        /** Java counts two more for sideways scrolling. */
        const val LINUX_BACK = 6
    }
}

@Composable
internal fun PcApp(back: BackPress) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val notices = remember { SnackbarHostState() }
    DisposableEffect(nav) {
        back.goBack = { nav.previousBackStackEntry != null && nav.popBackStack() }
        onDispose { back.goBack = { false } }
    }
    LaunchedEffect(Unit) { DebridSession.notices.collect { notices.showSnackbar(it) } }
    fun notYet() {
        scope.launch { notices.showSnackbar("Playing comes in the next test version") }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(Modifier.fillMaxSize()) {
            NavHost(
                navController = nav,
                startDestination = Screen.Home.route,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None }
            ) {
                titlePages(
                    nav,
                    onPlay = { _, _ -> notYet() },
                    onResume = { _, _, _ -> notYet() },
                    closeSources = { false },
                    sourcesRequest = { null },
                    onSourcesRequestHandled = {}
                )
            }
            SnackbarHost(notices, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}
