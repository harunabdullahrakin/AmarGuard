package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.AppLockCrypto
import com.example.data.AppLockType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLockSetupDialog(
    hasExistingLock: Boolean,
    initialType: AppLockType,
    initialLockOnBackground: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        type: AppLockType,
        newSecret: String,
        currentSecret: String?,
        lockOnBackground: Boolean,
        onError: (String) -> Unit
    ) -> Unit
) {
    var selectedType by remember {
        mutableStateOf(
            if (initialType == AppLockType.PASSWORD) AppLockType.PASSWORD else AppLockType.PIN_4
        )
    }
    var currentSecret by remember { mutableStateOf("") }
    var newSecret by remember { mutableStateOf("") }
    var confirmSecret by remember { mutableStateOf("") }
    var lockOnBackground by remember { mutableStateOf(initialLockOnBackground) }
    var showSecrets by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val visual = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation()
    val keyboardType = if (selectedType == AppLockType.PIN_4) KeyboardType.NumberPassword else KeyboardType.Password

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "App Lock Setup",
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(if (hasExistingLock) "Change App Lock" else "Set SelfGuard Lock")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Lock Type",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(AppLockType.PIN_4, AppLockType.PASSWORD).forEach { mode ->
                        FilterChip(
                            selected = selectedType == mode,
                            onClick = {
                                if (selectedType != mode) {
                                    selectedType = mode
                                    newSecret = ""
                                    confirmSecret = ""
                                    errorMessage = null
                                }
                            },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("applock_mode_${mode.name.lowercase()}")
                        )
                    }
                }

                if (hasExistingLock) {
                    OutlinedTextField(
                        value = currentSecret,
                        onValueChange = {
                            errorMessage = null
                            currentSecret = it
                        },
                        label = { Text("Current PIN or Password") },
                        singleLine = true,
                        visualTransformation = visual,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (initialType == AppLockType.PIN_4) KeyboardType.NumberPassword else KeyboardType.Password
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("applock_current_secret_input")
                    )
                }

                OutlinedTextField(
                    value = newSecret,
                    onValueChange = { raw ->
                        errorMessage = null
                        newSecret = if (selectedType == AppLockType.PIN_4) {
                            raw.filter(Char::isDigit).take(4)
                        } else {
                            raw.take(64)
                        }
                    },
                    label = {
                        Text(
                            if (selectedType == AppLockType.PIN_4) "New 4-Digit PIN"
                            else "New Password (min 4 chars)"
                        )
                    },
                    singleLine = true,
                    visualTransformation = visual,
                    trailingIcon = {
                        IconButton(onClick = { showSecrets = !showSecrets }) {
                            Icon(
                                imageVector = if (showSecrets) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showSecrets) "Hide" else "Show"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("applock_new_secret_input")
                )

                OutlinedTextField(
                    value = confirmSecret,
                    onValueChange = { raw ->
                        errorMessage = null
                        confirmSecret = if (selectedType == AppLockType.PIN_4) {
                            raw.filter(Char::isDigit).take(4)
                        } else {
                            raw.take(64)
                        }
                    },
                    label = {
                        Text(if (selectedType == AppLockType.PIN_4) "Confirm PIN" else "Confirm Password")
                    },
                    singleLine = true,
                    visualTransformation = visual,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("applock_confirm_secret_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Lock when leaving app",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(
                        checked = lockOnBackground,
                        onCheckedChange = { lockOnBackground = it },
                        modifier = Modifier.testTag("applock_dialog_bg_switch")
                    )
                }

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("applock_setup_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (hasExistingLock && currentSecret.isEmpty()) {
                        errorMessage = "Enter your current PIN or password."
                        return@Button
                    }
                    val validationErr = AppLockCrypto.validateCredential(selectedType, newSecret)
                    if (validationErr != null) {
                        errorMessage = validationErr
                        return@Button
                    }
                    if (newSecret != confirmSecret) {
                        errorMessage = "Entries do not match."
                        return@Button
                    }
                    onSave(
                        selectedType,
                        newSecret,
                        if (hasExistingLock) currentSecret else null,
                        lockOnBackground
                    ) { repoErr ->
                        errorMessage = repoErr
                    }
                },
                modifier = Modifier.testTag("applock_setup_save_button")
            ) {
                Text("Save Lock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AppLockDisableDialog(
    lockType: AppLockType,
    onDismiss: () -> Unit,
    onConfirmDisable: (currentSecret: String, onError: (String) -> Unit) -> Unit
) {
    var currentSecret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn Off App Lock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter your current ${lockType.label} to remove SelfGuard's launch lock.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = currentSecret,
                    onValueChange = { raw ->
                        errorMessage = null
                        currentSecret = if (lockType == AppLockType.PIN_4) {
                            raw.filter(Char::isDigit).take(4)
                        } else {
                            raw
                        }
                    },
                    label = { Text("Current ${lockType.label}") },
                    singleLine = true,
                    visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showSecret = !showSecret }) {
                            Icon(
                                imageVector = if (showSecret) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showSecret) "Hide" else "Show"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (lockType == AppLockType.PIN_4) KeyboardType.NumberPassword else KeyboardType.Password
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("applock_disable_secret_input")
                )
                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (currentSecret.isEmpty()) {
                        errorMessage = "Enter your current ${lockType.label}."
                        return@Button
                    }
                    onConfirmDisable(currentSecret) { err ->
                        errorMessage = err
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("applock_disable_confirm_button")
            ) {
                Text("Turn Off")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
