package com.shinibourne.dutchman.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold

/** Runs [action] on a right click, which then does nothing else: a click would open the tile. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.onRightClick(action: (() -> Unit)?): Modifier =
    if (action == null) this
    else onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
        if (event.button == PointerButton.Secondary) {
            event.changes.forEach { it.consume() }
            action()
        }
    }

/** A cross on the poster's corner while the mouse is over [tile]. */
@Composable
fun BoxScope.MouseRemove(tile: InteractionSource, label: String, onRemove: () -> Unit) {
    val hovered by tile.collectIsHoveredAsState()
    if (!hovered) return
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(6.dp)
            .size(32.dp)
            .clip(CircleShape)
            .background(Background.copy(alpha = 0.85f))
            .clickable(onClick = onRemove),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.Close, contentDescription = label, tint = Gold, modifier = Modifier.size(18.dp))
    }
}
