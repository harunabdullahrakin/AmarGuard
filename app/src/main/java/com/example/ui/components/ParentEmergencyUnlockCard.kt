package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.data.GuardDecisionEngine
import com.example.data.GuardSettingsState
import com.example.data.ParentEmergencyEmailSender
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun ParentEmergencyUnlockCard(
    settings: GuardSettingsState,
    nowMs: Long,
    isSendingEmail: Boolean,
    onSaveParentEmail: (email: String, lockImmediately: Boolean) -> Unit,
    onLockParentEmail: () -> Unit,
    onSendEmergencyCode: () -> Unit,
    onVerifyEmergencyCode: (code: String, onCleared: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var emailInput by remember { mutableStateOf("") }
    var lockOnSave by remember { mutableStateOf(true) }
    var codeInput by remember { mutableStateOf("") }

    val hasEmail = settings.hasParentEmergencyEmail
    val isRestrictedNow = !GuardDecisionEngine.canDisableShield(settings, nowMs)
    val canEditEmail = !hasEmail || (!settings.parentEmergencyEmailLocked && !isRestrictedNow)
    val hasPendingCode = settings.hasPendingEmergencyCode(nowMs)
    val maskedEmail = remember(settings.parentEmergencyEmail) {
        ParentEmergencyEmailSender.maskEmail(settings.parentEmergencyEmail)
    }
    val emailConfigured = remember { ParentEmergencyEmailSender.isEmailDeliveryConfigured() }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("parent_emergency_unlock_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasEmail) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MarkEmailRead,
                        contentDescription = "Parent emergency email unlock",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Parent Emergency Unlock",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sends a one-time 6-digit code to your parent's email for genuine emergencies.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    label = when {
                        !hasEmail -> "NOT SET"
                        settings.parentEmergencyEmailLocked || isRestrictedNow -> "HIDDEN"
                        else -> "READY"
                    },
                    active = hasEmail
                )
            }

            if (hasEmail) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Guardian Email (Masked)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = maskedEmail,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (!settings.parentEmergencyEmailLocked && !isRestrictedNow) {
                            OutlinedButton(
                                onClick = onLockParentEmail,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("lock_parent_email_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Lock guardian email",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Lock")
                            }
                        } else {
                            StatusPill(label = "TAMPER-LOCKED", active = true)
                        }
                    }
                }
            }

            if (canEditEmail) {
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it },
                    label = { Text(if (hasEmail) "Replace parent email" else "Parent / guardian email") },
                    placeholder = { Text("parent@example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("parent_email_input")
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = lockOnSave,
                        onCheckedChange = { lockOnSave = it },
                        modifier = Modifier.testTag("parent_email_lock_checkbox")
                    )
                    Text(
                        text = "Hide & lock email after saving (anti-urge)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = {
                        val trimmed = emailInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onSaveParentEmail(trimmed, lockOnSave)
                            emailInput = ""
                        }
                    },
                    enabled = ParentEmergencyEmailSender.isValidEmail(emailInput),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_parent_email_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Save parent email",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (hasEmail) "Update Parent Email" else "Save Parent Email")
                }
            }

            if (hasEmail) {
                if (!emailConfigured) {
                    Text(
                        text = "Note: Add AMARGUARD_RESEND_API_KEY or AMARGUARD_EMAIL_WEBHOOK_URL in AI Studio Secrets to enable live email delivery.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                OutlinedButton(
                    onClick = onSendEmergencyCode,
                    enabled = !isSendingEmail,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("send_parent_emergency_code_button")
                ) {
                    if (isSendingEmail) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sending code to parent...")
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Send,
                            contentDescription = "Send emergency unlock code",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (hasPendingCode) "Resend 6-Digit Code to Parent" else "Send Emergency Unlock Code to Parent")
                    }
                }

                if (hasPendingCode) {
                    Text(
                        text = "Code active • expires in ${GuardDecisionEngine.formatRemainingTime(settings.emergencyUnlockExpiresAtMs, nowMs)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it.filter(Char::isDigit).take(6) },
                            label = { Text("6-digit code from parent") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("parent_emergency_code_input")
                        )
                        Button(
                            onClick = {
                                onVerifyEmergencyCode(codeInput) {
                                    codeInput = ""
                                }
                            },
                            enabled = codeInput.length == 6,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("verify_parent_emergency_code_button")
                        ) {
                            Text("Unlock")
                        }
                    }
                }
            }
        }
    }
}
