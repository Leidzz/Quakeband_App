package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.quickband.ui.theme.*

data class TryAgainScreenState(
    val errorMessage: String = "Enter the six-character code for the watch assigned to your account. If it still doesn’t match, contact your administrator.",
)

/** Batch 3: the pair code did not match. */
@Composable
fun TryAgainScreen(
    state: TryAgainScreenState = TryAgainScreenState(),
    onTryAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QbPage(scroll = false, gap = 0.dp, footer = { QbFooter { QbButton("Try again", onTryAgain) } }) {
        QbResult("Code did not match", state.errorMessage, rememberVectorPainter(Icons.Filled.Close), QbRedBg, QbRedText, emptyList())
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun TryAgainScreenPreview() {
    QuickBandTheme { TryAgainScreen(onTryAgain = {}) }
}
