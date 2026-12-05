package com.calculator.feature.vault

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.calculator.R

/**
 * Asks for a definite yes/no before anything destructive happens.
 *
 * The two actions get different wording on purpose: hiding is
 * reversible from inside the vault, dropping a backup is not.
 */
@Composable
internal fun ConfirmVaultActionDialog(
    confirm: VaultConfirm,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hiding = confirm.action == ConfirmAction.Hide
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (hiding) R.string.vault_hide_title else R.string.vault_remove_title))
        },
        text = {
            Column {
                Text(confirm.app.label, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringResource(if (hiding) R.string.vault_hide_message else R.string.vault_remove_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(if (hiding) R.string.vault_hide_confirm else R.string.vault_remove_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.vault_cancel)) }
        },
    )
}

/**
 * Three-step PIN change: prove the old one, type the new one, type it
 * again. One field is on screen at a time so the flow fits a phone
 * without scrolling.
 *
 * @param dialog Current step plus any rejection to show under the field.
 * @param onSubmit Hands the typed value to the ViewModel for the step.
 * @param onDismiss Closes the dialog without changing the stored PIN.
 */
@Composable
internal fun PinChangeDialog(
    dialog: ChangePinDialog,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var entry by remember(dialog.step) { mutableStateOf("") }
    val isLast = dialog.step == PinStep.ConfirmNew
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(stepTitle(dialog.step))) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.vault_pin_length_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = entry,
                    onValueChange = { value -> entry = value.filter(Char::isDigit) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = dialog.error != null,
                )
                dialog.error?.let { error ->
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = stringResource(error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(entry) },
                enabled = entry.isNotEmpty(),
            ) {
                Text(stringResource(if (isLast) R.string.vault_pin_done else R.string.vault_pin_next))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.vault_cancel)) }
        },
    )
}

/** Explains why a restore is blocked and offers the settings screen. */
@Composable
internal fun InstallPermissionDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_install_permission_title)) },
        text = { Text(stringResource(R.string.vault_install_permission_message)) },
        confirmButton = {
            TextButton(onClick = onOpenSettings) {
                Text(stringResource(R.string.vault_install_permission_open))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.vault_cancel)) }
        },
    )
}

private fun stepTitle(step: PinStep): Int =
    when (step) {
        PinStep.VerifyCurrent -> R.string.vault_pin_current
        PinStep.EnterNew -> R.string.vault_pin_new
        PinStep.ConfirmNew -> R.string.vault_pin_confirm_new
    }
