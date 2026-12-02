package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

/** Batch 4: responder sign-in with the ID and PIN from the head responder (mockup "Responder login"). */
@Composable
internal fun ResponderLoginScreen(id: String, pin: String, visible: Boolean, changeId: (String) -> Unit,
    changePin: (String) -> Unit, toggle: () -> Unit, authenticate: () -> Unit, back: () -> Unit, loading: Boolean = false, error: String? = null) {
    QbPage(top = { QbTopBar("Responder login", back) }, footer = { QbFooter { QbButton("Sign in", authenticate, loading = loading) } }) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(72.dp).background(QbRedBg, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_responder_shield), null, Modifier.size(40.dp), tint = QbRedText)
            }
            QbPara("Sign in with the responder ID and PIN given by your head responder.", center = true)
        }
        QbField("Responder ID", id.removePrefix("BFP-"), changeId,
            KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            enabled = !loading, placeholder = "0003", prefix = "BFP-")
        QbField("Security PIN", pin, changePin,
            KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done), enabled = !loading,
            visual = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = {
                IconButton(toggle) {
                    Icon(painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        if (visible) "Hide PIN" else "Show PIN", tint = QbMuted)
                }
            })
        if (!error.isNullOrBlank()) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = QbRedText, fontSize = 14.sp)
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable private fun ResponderLoginPreview() {
    QuickBandTheme { ResponderLoginScreen("BFP-0003", "", false, {}, {}, {}, {}, {}) }
}
