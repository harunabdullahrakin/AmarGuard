package com.example

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.service.GuardPermissionHelper
import com.example.ui.GuardViewModel
import com.example.ui.components.FrictionChallengeDialog
import com.example.ui.screens.AppLockerScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FiltersScreen
import com.example.ui.screens.HardeningScreen
import com.example.ui.screens.PermissionGateScreen
import com.example.ui.theme.SelfGuardTheme

private const val ROUTE_DASHBOARD = "dashboard"
private const val ROUTE_APPS = "apps"
private const val ROUTE_FILTERS = "filters"
private const val ROUTE_HARDENING = "hardening"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val DESTINATIONS = listOf(
    NavDestinationItem(ROUTE_DASHBOARD, "Shield", Icons.Filled.Shield, Icons.Outlined.Shield),
    NavDestinationItem(ROUTE_APPS, "App Lock", Icons.Filled.Apps, Icons.Outlined.Apps),
    NavDestinationItem(ROUTE_FILTERS, "Shorts & Web", Icons.Filled.FilterAlt, Icons.Outlined.FilterAlt),
    NavDestinationItem(ROUTE_HARDENING, "Hardening", Icons.Filled.Security, Icons.Outlined.Security)
)

class MainActivity : ComponentActivity() {
    private val viewModel: GuardViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            SelfGuardTheme(darkTheme = uiState.settings.darkModePreferred) {
                SelfGuardAppShell(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelfGuardAppShell(viewModel: GuardViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DASHBOARD
    val pendingChallenge = remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val runWithChallengeIfNeeded: (Boolean, String, () -> Unit) -> Unit = { requiresFriction, label, action ->
        if (requiresFriction && uiState.settings.challengeLockEnabled) {
            pendingChallenge.value = label to action
        } else {
            action()
        }
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.setVpnEnabled(true)
        }
        viewModel.refreshPermissions()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
                viewModel.refreshInstalledApps()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val onToggleVpn: (Boolean) -> Unit = { enable ->
        if (enable) {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                viewModel.setVpnEnabled(true)
            }
        } else {
            viewModel.setVpnEnabled(false)
        }
    }

    val onRequestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.refreshPermissions()
        }
    }

    if (!uiState.permissions.allRequiredGranted) {
        PermissionGateScreen(
            permissions = uiState.permissions,
            onRequestDeviceAdmin = {
                deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
            },
            onRequestOverlay = {
                context.startActivity(GuardPermissionHelper.buildOverlayPermissionIntent(context))
            },
            onRequestAccessibility = {
                context.startActivity(GuardPermissionHelper.buildAccessibilitySettingsIntent())
            },
            onRequestVpn = { onToggleVpn(true) },
            onRequestNotifications = onRequestNotifications
        )
        return
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = "SelfGuard",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.toggleTheme() },
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.settings.darkModePreferred) {
                                    Icons.Filled.LightMode
                                } else {
                                    Icons.Filled.DarkMode
                                },
                                contentDescription = "Toggle light or dark theme"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_DASHBOARD,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                    ) {
                        composable(ROUTE_DASHBOARD) {
                            DashboardScreen(
                                uiState = uiState,
                                onRequestAccessibility = {
                                    context.startActivity(GuardPermissionHelper.buildAccessibilitySettingsIntent())
                                },
                                onRequestDeviceAdmin = {
                                    deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
                                },
                                onRequestOverlay = {
                                    context.startActivity(GuardPermissionHelper.buildOverlayPermissionIntent(context))
                                },
                                onToggleVpn = onToggleVpn,
                                onRequestNotifications = onRequestNotifications,
                                onEngageUrgeShield = { durationMs -> viewModel.engageUrgeShield(durationMs) },
                                onInstantCooldown = { viewModel.triggerInstantCooldownLockdown() },
                                onUpdateWarningThreshold = { limit ->
                                    val weakened = limit > uiState.settings.warningThreshold
                                    runWithChallengeIfNeeded(weakened, "raise warning limit") {
                                        viewModel.updateSettings("warningThreshold:$limit", "Warning Limit -> $limit") {
                                            it.copy(warningThreshold = limit)
                                        }
                                    }
                                },
                                onUpdateLockdownMinutes = { mins ->
                                    val weakened = mins < uiState.settings.lockdownDurationMinutes
                                    runWithChallengeIfNeeded(weakened, "shorten phone lock") {
                                        viewModel.updateSettings("lockdownDurationMinutes:$mins", "Lockdown -> ${mins}m") {
                                            it.copy(lockdownDurationMinutes = mins)
                                        }
                                    }
                                },
                                onConfirmPendingChange = { item -> viewModel.confirmPendingChange(item) },
                                onCancelPendingChange = { id -> viewModel.cancelPendingChange(id) },
                                onOpenAppLocker = { navigateToTab(ROUTE_APPS) }
                            )
                        }

                        composable(ROUTE_APPS) {
                            AppLockerScreen(
                                uiState = uiState,
                                onLockApp = { pkg, name, duration, strict, persist, cooldownMins ->
                                    viewModel.lockApp(pkg, name, duration, strict, persist, cooldownMins)
                                },
                                onUnlockApp = { pkg, name ->
                                    runWithChallengeIfNeeded(true, "unlock $name") {
                                        viewModel.unlockApp(pkg)
                                    }
                                },
                                onConfirmPendingChange = { item -> viewModel.confirmPendingChange(item) },
                                onCancelPendingChange = { id -> viewModel.cancelPendingChange(id) }
                            )
                        }

                        composable(ROUTE_FILTERS) {
                            FiltersScreen(
                                uiState = uiState,
                                onUpdateSetting = { settingKey, label, transform ->
                                    val before = uiState.settings
                                    val after = transform(before)
                                    val weakened = (!after.blockYoutubeShorts && before.blockYoutubeShorts) ||
                                        (!after.blockFacebookReels && before.blockFacebookReels) ||
                                        (!after.blockInstagramReels && before.blockInstagramReels) ||
                                        (!after.blockTiktok && before.blockTiktok) ||
                                        (!after.blockSnapchatSpotlight && before.blockSnapchatSpotlight)
                                    runWithChallengeIfNeeded(weakened, label) {
                                        viewModel.updateSettings(settingKey, label, transform)
                                    }
                                },
                                onToggleVpn = { enable ->
                                    runWithChallengeIfNeeded(!enable, "turn off DNS & IP Shield") {
                                        onToggleVpn(enable)
                                    }
                                },
                                onAddWebRule = { pattern, type -> viewModel.addWebRule(pattern, type) },
                                onToggleWebRule = { rule ->
                                    runWithChallengeIfNeeded(rule.isEnabled, "disable ${rule.pattern}") {
                                        viewModel.toggleWebRule(rule)
                                    }
                                },
                                onDeleteWebRule = { rule ->
                                    runWithChallengeIfNeeded(rule.isEnabled, "delete ${rule.pattern}") {
                                        viewModel.deleteWebRule(rule)
                                    }
                                },
                                onConfirmPendingChange = { item -> viewModel.confirmPendingChange(item) },
                                onCancelPendingChange = { id -> viewModel.cancelPendingChange(id) }
                            )
                        }

                        composable(ROUTE_HARDENING) {
                            HardeningScreen(
                                uiState = uiState,
                                onUpdateSetting = { settingKey, label, transform ->
                                    val before = uiState.settings
                                    val after = transform(before)
                                    val weakened = (!after.antiSettingsView && before.antiSettingsView) ||
                                        (!after.antiPowerRestart && before.antiPowerRestart) ||
                                        (!after.autoBlockNewApps && before.autoBlockNewApps) ||
                                        (!after.reinstallMemoryLock && before.reinstallMemoryLock) ||
                                        (!after.challengeLockEnabled && before.challengeLockEnabled) ||
                                        (!after.scheduleEnabled && before.scheduleEnabled) ||
                                        (!after.settingChangeCooldownEnabled && before.settingChangeCooldownEnabled) ||
                                        (before.settingChangeCooldownEnabled && after.settingChangeCooldownMinutes < before.settingChangeCooldownMinutes)
                                    runWithChallengeIfNeeded(weakened, label) {
                                        viewModel.updateSettings(settingKey, label, transform)
                                    }
                                },
                                onEngageMasterCommitment = { durationMs ->
                                    viewModel.engageMasterStrictCommitment(durationMs)
                                },
                                onRequestDeviceAdmin = {
                                    deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
                                },
                                onConfirmPendingChange = { item -> viewModel.confirmPendingChange(item) },
                                onCancelPendingChange = { id -> viewModel.cancelPendingChange(id) },
                                onClearLogs = { viewModel.clearLogs() }
                            )
                        }
                    }
                }
            }
        }
    }

    pendingChallenge.value?.let { (label, action) ->
        FrictionChallengeDialog(
            actionLabel = label,
            onDismiss = { pendingChallenge.value = null },
            onVerified = {
                pendingChallenge.value = null
                action()
            }
        )
    }
}
