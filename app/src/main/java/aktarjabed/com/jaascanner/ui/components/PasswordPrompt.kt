package aktarjabed.com.jaascanner.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import aktarjabed.com.jaascanner.pdf.PdfPasswords

/**
 * Shared password entry for encrypted PDFs. [dialogKey] resets the field when a different file
 * needs a password, so a password typed for one document can never be retried against another.
 */
@Composable
fun PasswordPrompt(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Password required",
    message: String = "This PDF is password-protected. Enter its password to make an unlocked copy.",
    confirmLabel: String = "Unlock",
    busy: Boolean = false,
    error: String? = null,
    dialogKey: Any? = null,
) {
    // Deliberately not rememberSaveable: a password should not outlive the dialog in saved state.
    var password by remember(dialogKey) { mutableStateOf("") }
    var visible by remember(dialogKey) { mutableStateOf(false) }
    var localError by remember(dialogKey) { mutableStateOf<String?>(null) }
    val shownError = localError ?: error

    AlertDialog(
        // A dismiss tap while decryption is running would hide the only sign that work continues.
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column {
                Text(message)
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        localError = null
                    },
                    label = { Text("Password") },
                    singleLine = true,
                    isError = shownError != null,
                    supportingText = shownError?.let { text -> { Text(text) } },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrect = false),
                    trailingIcon = {
                        TextButton(onClick = { visible = !visible }, enabled = !busy) {
                            Text(if (visible) "Hide" else "Show")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val problem = PdfPasswords.validatePassword(password)
                    if (problem != null) localError = problem else onConfirm(password)
                },
                enabled = !busy,
            ) {
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Unlocking...")
                    }
                } else {
                    Text(confirmLabel)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}
