package com.shinibourne.dutchman.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** A row that scrolls sideways: by swiping here, with arrows on a PC. */
@Composable
fun SideRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyListScope.() -> Unit
) = LazyRow(
    modifier = modifier,
    state = state,
    contentPadding = contentPadding,
    horizontalArrangement = horizontalArrangement,
    content = content
)

/** The same for a few chips. */
@Composable
fun Modifier.sideScroll(): Modifier = horizontalScroll(rememberScrollState())
