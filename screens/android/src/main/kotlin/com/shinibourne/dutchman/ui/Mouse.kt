package com.shinibourne.dutchman.ui

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Opens a tile's menu with the right mouse button on a PC. Here a long press does. */
@Suppress("UNUSED_PARAMETER")
fun Modifier.onRightClick(action: (() -> Unit)?): Modifier = this

/** A PC's cross on a poster, while the mouse is over the tile. Nothing here. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun BoxScope.MouseRemove(tile: InteractionSource, label: String, onRemove: () -> Unit) = Unit
