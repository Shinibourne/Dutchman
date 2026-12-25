package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Outline

/** Bookmark glyphs drawn here: Icons.Filled.Bookmark lives in material-icons-extended, which the app doesn't use. */
private object BookmarkIcons {
    private fun builder(name: String) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    )

    private fun androidx.compose.ui.graphics.vector.PathBuilder.shape() {
        moveTo(7f, 3f)
        horizontalLineTo(17f)
        arcTo(2f, 2f, 0f, false, true, 19f, 5f)
        verticalLineTo(21f)
        lineTo(12f, 18f)
        lineTo(5f, 21f)
        verticalLineTo(5f)
        arcTo(2f, 2f, 0f, false, true, 7f, 3f)
        close()
    }

    val Filled: ImageVector by lazy {
        builder("BookmarkFilled").path(fill = SolidColor(Color.Black)) { shape() }.build()
    }

    val Outlined: ImageVector by lazy {
        builder("BookmarkOutlined").path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineJoin = StrokeJoin.Round
        ) { shape() }.build()
    }
}

private fun contentDescription(stashed: Boolean) = if (stashed) "Remove from stash" else "Add to stash"

/** Square button beside the primary button of a detail header: gold filled when stashed, outline when not. */
@Composable
fun BookmarkButton(stashed: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onToggle,
        modifier = modifier.size(48.dp),
        contentPadding = PaddingValues(0.dp),
        border = BorderStroke(1.dp, if (stashed) Gold else Outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Gold)
    ) {
        Icon(
            imageVector = if (stashed) BookmarkIcons.Filled else BookmarkIcons.Outlined,
            contentDescription = contentDescription(stashed),
            tint = Gold
        )
    }
}
