package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

data class WelcomeScreenState(
    val appName: String = "QuakeBand",
    val tagline: String = "DETECT · LOCATE · RESCUE",
)

/** Batch 3: Welcome, as in the mockup (logo tile, two buttons, call strip). */
@Composable
fun WelcomeScreen(
    state: WelcomeScreenState,
    onContinueAsCivilian: () -> Unit,
    onResponderLogin: () -> Unit,
    onCall911: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QbPage(scroll = false, gap = 0.dp) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.align(Alignment.CenterHorizontally).size(104.dp).background(Color.White, RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center) { QbLogoMark(70.dp, QbRed) }
        Spacer(Modifier.height(16.dp))
        Text(state.appName, Modifier.fillMaxWidth().semantics { heading() }, color = QbInk, fontSize = 34.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(state.tagline, Modifier.fillMaxWidth(), color = QbRedText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))
        QbButton("Continue as civilian", onContinueAsCivilian)
        Spacer(Modifier.height(10.dp))
        QbButton("Responder login", onResponderLogin, kind = QbButtonKind.Ghost, icon = painterResource(R.drawable.ic_responder_shield))
        Spacer(Modifier.height(16.dp))
        QbSosStrip("Immediate life threat?", onCall911)
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun WelcomeScreenPreview() {
    QuickBandTheme { WelcomeScreen(WelcomeScreenState(), {}, {}, {}) }
}
