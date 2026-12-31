package com.shinibourne.dutchman.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Parchment

/** Fills the small floating window where there is no video to show: [text], or a spinner when it is null. */
@Composable
fun PipNotice(text: String?) {
    Box(Modifier.fillMaxSize().background(Background).padding(12.dp), contentAlignment = Alignment.Center) {
        if (text == null) CircularProgressIndicator(color = Parchment)
        else Text(text, color = Parchment, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
    }
}
