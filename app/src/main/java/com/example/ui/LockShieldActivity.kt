package com.example.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine
import com.example.data.ParentEmergencyEmailSender
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SelfGuardTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LockShieldActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Blocked by AmarGuard"
        val subtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: "Stay disciplined until your timer completes."
        val untilMs = intent.getLongExtra(EXTRA_UNTIL_MS, 0L)
        val isLockdown = intent.getBooleanExtra(EXTRA_IS_LOCKDOWN, false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!isLockdown) {
                    navigateToHome()
                }
            }
        })

        setContent {
            val snapshot by SelfGuardApplication.instance.repository.snapshot.collectAsStateWithLifecycle()
            val currentSettings = snapshot.settings
            SelfGuardTheme(
                darkTheme = currentSettings.darkModePreferred,
                themeColor = currentSettings.themeColor
            ) {
                LockShieldScreen(
                    title = title,
                    subtitle = subtitle,
                    untilMs = untilMs,
                    isLockdown = isLockdown,
                    onReturnHome = { navigateToHome() },
                    onLockdownExpired = {
                        SelfGuardApplication.instance.overlayManager.forceClearAll()
                        finish()
                    }
                )
            }
        }
    }

    private fun navigateToHome() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
        finish()
    }

    companion object {
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_UNTIL_MS = "extra_until_ms"
        const val EXTRA_IS_LOCKDOWN = "extra_is_lockdown"
    }
}

@Composable
private fun LockShieldScreen(
    title: String,
    subtitle: String,
    untilMs: Long,
    isLockdown: Boolean,
    onReturnHome: () -> Unit,
    onLockdownExpired: () -> Unit
) {
    val repository = SelfGuardApplication.instance.repository
    val snapshot by repository.snapshot.collectAsStateWithLifecycle()
    val settings = snapshot.settings
    val scope = rememberCoroutineScope()

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showEmergencyPanel by remember { mutableStateOf(false) }
    var isSendingCode by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var emergencyStatus by remember { mutableStateOf<String?>(null) }
    var emergencyError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(untilMs, isLockdown, settings.lockdownUntilMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            if (isLockdown && ((untilMs in 1..nowMs) || settings.lockdownUntilMs <= nowMs)) {
                repository.clearExpiredLockdownIfNeeded()
                onLockdownExpired()
                break
            }
            delay(1000L)
        }
    }

    val effectiveUntil = if (isLockdown && settings.lockdownUntilMs > 0L) settings.lockdownUntilMs else untilMs
    val hasParentEmail = settings.hasParentEmergencyEmail
    val hasPendingCode = settings.hasPendingEmergencyCode(nowMs)

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_selfguard_app_icon),
                        contentDescription = "AmarGuard logo",
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(24.dp)),
                        contentScale = ContentScale.Crop
                    )

                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = GuardDecisionEngine.formatRemainingTime(effectiveUntil, nowMs),
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFamily),
                        fontWeight = FontWeight.Bold,
                        color = if (isLockdown) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )

                    if (!isLockdown) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = onReturnHome,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("lock_shield_home_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text("Return to Safe Home")
                        }
                    } else if (hasParentEmail) {
                        if (!showEmergencyPanel) {
                            OutlinedButton(
                                onClick = { showEmergencyPanel = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("lockdown_open_emergency_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MarkEmailRead,
                                    contentDescription = "Parent emergency unlock",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Parent Emergency Unlock")
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Guardian: ${ParentEmergencyEmailSender.maskEmail(settings.parentEmergencyEmail)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            if (isSendingCode) return@OutlinedButton
                                            isSendingCode = true
                                            emergencyError = null
                                            emergencyStatus = null
                                            scope.launch {
                                                val res = repository.sendParentEmergencyUnlockCode(
                                                    CloudSyncViewModel.resolveAndroidDeviceName()
                                                )
                                                isSendingCode = false
                                                res.onSuccess { masked ->
                                                    emergencyStatus = "6-digit code sent to $masked."
                                                }.onFailure { err ->
                                                    emergencyError = err.message ?: "Failed to email code."
                                                }
                                            }
                                        },
                                        enabled = !isSendingCode,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(46.dp)
                                            .testTag("lockdown_send_emergency_code_button")
                                    ) {
                                        if (isSendingCode) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Sending...")
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Send,
                                                contentDescription = "Send code",
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(if (hasPendingCode) "Resend Code to Parent" else "Email Code to Parent")
                                        }
                                    }

                                    if (hasPendingCode || emergencyStatus != null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = codeInput,
                                                onValueChange = { codeInput = it.filter(Char::isDigit).take(6) },
                                                label = { Text("6-digit code") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("lockdown_emergency_code_input")
                                            )
                                            Button(
                                                onClick = {
                                                    emergencyError = null
                                                    scope.launch {
                                                        val res = repository.verifyParentEmergencyUnlockCode(codeInput)
                                                        res.onSuccess {
                                                            codeInput = ""
                                                            onLockdownExpired()
                                                        }.onFailure { err ->
                                                            emergencyError = err.message ?: "Incorrect code."
                                                        }
                                                    }
                                                },
                                                enabled = codeInput.length == 6,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .height(54.dp)
                                                    .testTag("lockdown_verify_emergency_code_button")
                                            ) {
                                                Text("Unlock")
                                            }
                                        }
                                    }

                                    emergencyStatus?.let { msg ->
                                        Text(
                                            text = msg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    emergencyError?.let { err ->
                                        Text(
                                            text = err,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
