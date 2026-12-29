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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.shinibourne.dutchman.data.debrid.DebridSession
import com.shinibourne.dutchman.ui.BackKey
import com.shinibourne.dutchman.ui.navigation.Screen
import com.shinibourne.dutchman.ui.navigation.titlePages
import kotlinx.coroutines.launch

/** Escape and the mouse's back button. */
internal class BackPress {
    var goBack: () -> Boolean = { false }

    /** Whatever is open on the page closes first, then the page. False on Home, which stays. */
    fun press(): Boolean = BackKey.press() || goBack()
}

@OptIn(ExperimentalComposeUiApi::class)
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
        modifier = Modifier.fillMaxSize().onPointerEvent(PointerEventType.Press) {
            if (it.button == PointerButton.Back) back.press()
        },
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
