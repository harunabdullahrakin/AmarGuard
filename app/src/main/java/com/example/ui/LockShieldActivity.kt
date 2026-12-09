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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SelfGuardTheme
import kotlinx.coroutines.delay

class LockShieldActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Blocked by SelfGuard"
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
            val currentSettings = SelfGuardApplication.instance.repository.snapshot.value.settings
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
                    onLockdownExpired = { finish() }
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
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(untilMs, isLockdown) {
        while (true) {
            nowMs = System.currentTimeMillis()
            if (isLockdown && untilMs in 1..nowMs) {
                SelfGuardApplication.instance.repository.clearExpiredLockdownIfNeeded()
                onLockdownExpired()
                break
            }
            delay(1000L)
        }
    }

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
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_selfguard_app_icon),
                        contentDescription = "SelfGuard logo",
                        modifier = Modifier
                            .size(112.dp)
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
                        text = GuardDecisionEngine.formatRemainingTime(untilMs, nowMs),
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
                    }
                }
            }
        }
    }
}
