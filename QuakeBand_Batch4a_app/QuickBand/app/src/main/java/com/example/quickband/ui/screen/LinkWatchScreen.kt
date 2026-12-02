package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.ui.theme.*

data class LinkWatchScreenState(
    val watchCode: String = "",
    val busy: Boolean = false,
)

/** Batch 3: link your watch (step 2 of 3). Six boxes for the pair code shown on the watch. */
@Composable
fun LinkWatchScreen(
    state: LinkWatchScreenState,
    onWatchCodeChange: (String) -> Unit,
    onLinkMyWatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val code = state.watchCode.uppercase()
    QbPage(
        top = { QbTopBar("Link your watch", null, "Step 2 of 3") },
        footer = { QbFooter { QbButton("Link my watch", onLinkMyWatch, enabled = code.length == 6, loading = state.busy) } },
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).size(124.dp, 144.dp)
            .background(Color.Black, RoundedCornerShape(30.dp)).border(2.dp, QbLine2, RoundedCornerShape(30.dp)),
            contentAlignment = Alignment.Center) {
            Column(Modifier.size(96.dp).background(Color(0xFF0B0C0F), RoundedCornerShape(16.dp)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("PAIR CODE", color = QbMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(code.padEnd(6, '•'), color = QbInk, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
            }
        }
        QbHeading("Enter the code on your watch", center = true)
        QbPara("6 characters. Tap the watch screen until you see Pair code.", center = true)
        BasicTextField(
            value = code,
            onValueChange = { value -> onWatchCodeChange(value.uppercase().filter { it.isLetterOrDigit() }.take(6)) },
            enabled = !state.busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Watch pair code, 6 characters" },
            decorationBox = { _ ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0 until 6) {
                        val filled = i < code.length
                        val current = i == code.length
                        Box(Modifier.weight(1f).height(58.dp).background(QbRaise, RoundedCornerShape(10.dp))
                            .border(2.dp, if (filled || current) QbRedText else QbLine2, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center) {
                            Text(code.getOrNull(i)?.toString().orEmpty(), color = QbInk, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
        )
        QbNote("Code not showing? Press the button on your watch.")
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun LinkWatchScreenPreview() {
    QuickBandTheme { LinkWatchScreen(LinkWatchScreenState(watchCode = "0848"), {}, {}) }
}
