package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import com.example.quickband.data.user.ReporterProfileRepository
import com.example.quickband.ui.theme.*

/**
 * "Before you report" for civilians without a watch. No account. Continue needs a name and a
 * valid number (saved to users/{uid}, anonymous) so rescuers can call back; "Skip, report
 * anonymously" sends neither, so giving them stays optional.
 */
@Composable
fun ReporterDetailsScreen(
    onContinue: (name: String, contact: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    errorMessage: String = "",
) {
    var name by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var tried by rememberSaveable { mutableStateOf(false) }   // warnings for empty fields show after Continue
    val contactInvalid = contact.isNotBlank() && !ReporterProfileRepository.isValidContact(contact.trim())
    val nameError = if (tried && name.isBlank()) "Enter your name." else ""
    val contactError = when {
        contactInvalid -> "Use 7 to 20 digits, for example 0917 123 4567."
        tried && contact.isBlank() -> "Enter your contact number, for example 0917 123 4567."
        else -> ""
    }

    QbPage(
        top = { QbTopBar("Before you report", onBack) },
        footer = {
            QbFooter {
                QbButton("Continue", {
                    tried = true
                    if (name.isNotBlank() && contact.isNotBlank() && !contactInvalid) onContinue(name, contact)
                }, loading = loading)
                QbButton("Skip, report anonymously", { onContinue("", "") }, kind = QbButtonKind.Ghost,
                    icon = rememberVectorPainter(Icons.Filled.Person), enabled = !loading)
            }
        },
    ) {
        QbPara("No account needed. Add your name and number so rescuers can call you back, or skip to report anonymously.")
        QbField("Your name", name, { name = it.take(ReporterProfileRepository.MAX_NAME) },
            KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            enabled = !loading, error = nameError, placeholder = "e.g. Ana Reyes")
        QbField("Contact number", contact,
            { value -> contact = value.filter { it.isDigit() || it in "+ -" }.take(ReporterProfileRepository.MAX_CONTACT) },
            KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done), enabled = !loading,
            error = contactError, placeholder = "e.g. 0917 123 4567")
        QbNote("Reports you send are saved on this phone, so you can follow their status in My reports.")
        if (errorMessage.isNotBlank()) {
            Text(errorMessage, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = QbRedText)
        }
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun ReporterDetailsPreview() {
    QuickBandTheme { ReporterDetailsScreen(onContinue = { _, _ -> }, onBack = {}) }
}
