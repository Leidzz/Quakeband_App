package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

/**
 * Civilian access. Watch owners sign in with the account the office gave them;
 * everyone else reports right away (anonymous, see ReporterDetailsScreen). No Create Account.
 */
@Composable
fun CivilianAccessScreen(
    onWatchOwner: () -> Unit,
    onNoWatch: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    errorMessage: String = "",
) {
    QbPage(top = { QbTopBar("Civilian", onBack) }) {
        QbHeading("Do you have a QuakeBand watch?")
        QbPara("Watches are registered by your responder office. You can report an earthquake emergency either way.")
        if (errorMessage.isNotBlank()) Text(errorMessage, color = QbRedText)
        QbOption("Yes, I have a watch", "Sign in with the account the office gave you",
            painterResource(R.drawable.ic_home_watch), primary = true, onClick = onWatchOwner, enabled = !loading)
        QbOption("No watch", "Report right away, no account needed",
            rememberVectorPainter(Icons.Filled.Person), primary = false, onClick = onNoWatch, enabled = !loading)
        Spacer(Modifier.height(8.dp))
        QbNote("This app is for earthquake emergencies only. For crime or medical emergencies, call 911.")
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun CivilianAccessPreview() {
    QuickBandTheme { CivilianAccessScreen(onWatchOwner = {}, onNoWatch = {}, onBack = {}) }
}
