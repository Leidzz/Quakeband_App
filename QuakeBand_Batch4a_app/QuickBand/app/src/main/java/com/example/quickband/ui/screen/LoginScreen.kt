package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

data class LoginScreenState(
    val identifier: String = "",
    val password: String = "",
    val isPasswordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String = "",
    val infoMessage: String = "",
    val identifierError: String = "",
    val passwordError: String = "",
)

/**
 * Batch 3: watch owner sign-in (step 1 of 3). Uses the account the head responder created.
 * No permission list: the civilian phone never scans for the watch, only the rescuer phone does.
 */
@Composable
fun LoginScreen(
    state: LoginScreenState = LoginScreenState(),
    onIdentifierChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onSignIn: () -> Unit,
    watchOwner: Boolean = true,
    onForgotPassword: () -> Unit,
    onAllowPermission: (Int) -> Unit,
    onCall: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QbPage(
        top = { QbTopBar(if (watchOwner) "Watch owner sign-in" else "Sign in", onBack, if (watchOwner) "Step 1 of 3" else "") },
        footer = { QbFooter { QbButton("Sign in", onSignIn, loading = state.isLoading) } },
    ) {
        QbPara("Use the email and password given by your responder office.")
        QbField("Email address", state.identifier, onIdentifierChange,
            KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            enabled = !state.isLoading, error = state.identifierError, placeholder = "name@email.com")
        QbField("Password", state.password, onPasswordChange,
            KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            enabled = !state.isLoading, error = state.passwordError,
            visual = if (state.isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = {
                IconButton(onTogglePasswordVisibility) {
                    Icon(painterResource(if (state.isPasswordVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        if (state.isPasswordVisible) "Hide password" else "Show password", tint = QbMuted)
                }
            })
        TextButton(onForgotPassword, Modifier.align(Alignment.End).heightIn(min = 44.dp), enabled = !state.isLoading) {
            Text("Forgot password?", color = QbInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        if (state.errorMessage.isNotBlank()) Text(state.errorMessage, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = QbRedText, fontSize = 14.sp)
        if (state.infoMessage.isNotBlank()) Text(state.infoMessage, color = QbOkText, fontSize = 14.sp)
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun LoginPreview() {
    QuickBandTheme {
        LoginScreen(onIdentifierChange = {}, onPasswordChange = {}, onTogglePasswordVisibility = {}, onSignIn = {},
            onForgotPassword = {}, onAllowPermission = {}, onCall = {}, onBack = {})
    }
}
