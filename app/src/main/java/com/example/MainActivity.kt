package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auth.authStateFlow
import com.example.auth.signOutFromGoogle
import com.example.data.AppUpdateChecker
import com.example.data.CloudDocIds
import com.example.data.CloudSyncRepository
import com.example.data.CloudUiState
import com.example.service.GuardPermissionHelper
import com.example.service.GuardWidgetUpdater
import com.example.ui.CloudAccountInfo
import com.example.ui.CloudSyncViewModel
import com.example.ui.GuardViewModel
import com.example.ui.components.FrictionChallengeDialog
import com.example.ui.screens.AppLockGateScreen
import com.example.ui.screens.AppLockLoadingVeil
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BlocklistScreen
import com.example.ui.screens.CalmScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DevicesSyncScreen
import com.example.ui.screens.HardeningScreen
import com.example.ui.screens.PermissionGateScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StatsScreen
import com.example.ui.screens.TermsConsentScreen
import com.example.ui.theme.SelfGuardTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import java.util.UUID

private const val ROUTE_SHIELD = "shield"
private const val ROUTE_BLOCKLIST = "blocklist"
private const val ROUTE_CALM = "calm"
private const val ROUTE_STATS = "stats"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_ADVANCED = "advanced_settings"
private const val ROUTE_DEVICES = "devices_sync"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val DESTINATIONS = listOf(
    NavDestinationItem(ROUTE_SHIELD, "Shield", Icons.Filled.Shield, Icons.Outlined.Shield),
    NavDestinationItem(ROUTE_BLOCKLIST, "Blocklist", Icons.Filled.Block, Icons.Outlined.Block),
    NavDestinationItem(ROUTE_CALM, "Calm", Icons.Filled.SelfImprovement, Icons.Outlined.SelfImprovement),
    NavDestinationItem(ROUTE_STATS, "My Stats", Icons.Filled.BarChart, Icons.Outlined.BarChart)
)

class MainActivity : ComponentActivity() {
    private val viewModel: GuardViewModel by viewModels()
    private val requestedWidgetTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedWidgetTab.value = intent?.getStringExtra(GuardWidgetUpdater.EXTRA_OPEN_TAB)
        enableEdgeToEdge()
        setContent {
            val themeState by viewModel.themeState.collectAsStateWithLifecycle()
            SelfGuardTheme(
                darkTheme = themeState.darkModePreferred,
                themeColor = themeState.themeColor
            ) {
                SelfGuardAuthGate(
                    guardViewModel = viewModel,
                    requestedWidgetTab = requestedWidgetTab.value,
                    onConsumeWidgetTab = { requestedWidgetTab.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tab = intent.getStringExtra(GuardWidgetUpdater.EXTRA_OPEN_TAB)
        if (!tab.isNullOrBlank()) {
            requestedWidgetTab.value = tab
        }
    }
}

private fun getOrCreateStableDeviceId(app: SelfGuardApplication): String {
    val prefs = app.getSharedPreferences("selfguard_cloud_device", android.content.Context.MODE_PRIVATE)
    val existing = prefs.getString("device_id", null)
    if (!existing.isNullOrBlank()) return existing
    val created = CloudDocIds.deviceId("android_${Build.MODEL}_${UUID.randomUUID()}")
    prefs.edit().putString("device_id", created).apply()
    return created
}

@Composable
private fun SelfGuardAuthGate(
    guardViewModel: GuardViewModel,
    requestedWidgetTab: String?,
    onConsumeWidgetTab: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences("selfguard_cloud_device", android.content.Context.MODE_PRIVATE)
    }
    val skippedCloudAuth = remember {
        mutableStateOf(prefs.getBoolean("skip_cloud_auth", false))
    }
    val setSkippedCloudAuth: (Boolean) -> Unit = { skip ->
        prefs.edit().putBoolean("skip_cloud_auth", skip).apply()
        skippedCloudAuth.value = skip
    }

    val firebaseAuth = remember { runCatching { Firebase.auth }.getOrNull() }
    val currentUserState = if (firebaseAuth != null) {
        firebaseAuth.authStateFlow()
            .collectAsStateWithLifecycle(initialValue = firebaseAuth.currentUser)
    } else {
        remember { mutableStateOf(null) }
    }
    val user = currentUserState.value

    if (user == null && !skippedCloudAuth.value) {
        AuthScreen(
            onAuthSuccess = { setSkippedCloudAuth(false) },
            onSkipSignIn = { setSkippedCloudAuth(true) }
        )
    } else if (user == null) {
        SelfGuardAppShell(
            viewModel = guardViewModel,
            cloudSyncViewModel = null,
            requestedWidgetTab = requestedWidgetTab,
            onConsumeWidgetTab = onConsumeWidgetTab,
            onRequestCloudSignIn = { setSkippedCloudAuth(false) }
        )
    } else {
        val uid = user.uid
        val accountInfo = remember(uid, user.displayName, user.email, user.photoUrl) {
            CloudAccountInfo(
                userId = uid,
                displayName = user.displayName?.takeIf { it.isNotBlank() } ?: "AmarGuard User",
                email = user.email,
                photoUrl = user.photoUrl?.toString()
            )
        }
        key(uid) {
            val cloudSyncViewModel: CloudSyncViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) as SelfGuardApplication
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        CloudSyncViewModel(
                            cloudRepository = CloudSyncRepository(db),
                            localRepository = app.repository,
                            account = accountInfo,
                            currentDeviceId = getOrCreateStableDeviceId(app),
                            appVersion = BuildConfig.VERSION_NAME,
                            prefs = app.getSharedPreferences("selfguard_cloud_device", android.content.Context.MODE_PRIVATE)
                        )
                    }
                }
            )
            SelfGuardAppShell(
                viewModel = guardViewModel,
                cloudSyncViewModel = cloudSyncViewModel,
                requestedWidgetTab = requestedWidgetTab,
                onConsumeWidgetTab = onConsumeWidgetTab,
                onRequestCloudSignIn = { setSkippedCloudAuth(false) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelfGuardAppShell(
    viewModel: GuardViewModel,
    cloudSyncViewModel: CloudSyncViewModel?,
    requestedWidgetTab: String?,
    onConsumeWidgetTab: () -> Unit,
    onRequestCloudSignIn: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val cloudSyncStatus = if (cloudSyncViewModel != null) {
        cloudSyncViewModel.syncStatus.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_SHIELD
    val pendingChallenge = remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val suppressNextBackgroundLock = remember { mutableStateOf(false) }

    val launchExternalSystemFlow: (() -> Unit) -> Unit = { launcherBlock ->
        suppressNextBackgroundLock.value = true
        launcherBlock()
    }

    LaunchedEffect(uiState.settings.hasAppLock) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        if (uiState.settings.hasAppLock) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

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

    val visualCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startVisualShield(result.resultCode, data)
        }
    }

    DisposableEffect(lifecycleOwner, cloudSyncViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    suppressNextBackgroundLock.value = false
                    viewModel.onAppResumed()
                    cloudSyncViewModel?.onAppResumed()
                }
                Lifecycle.Event.ON_STOP -> {
                    val isConfigChange = (context as? Activity)?.isChangingConfigurations == true
                    if (!isConfigChange && !suppressNextBackgroundLock.value) {
                        viewModel.onAppBackgrounded()
                    }
                }
                else -> Unit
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

    LaunchedEffect(cloudSyncViewModel) {
        cloudSyncViewModel?.syncMessages?.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    if (!uiState.isSettingsLoaded) {
        AppLockLoadingVeil()
        return
    }

    if (uiState.requiresAppLockUnlock) {
        AppLockGateScreen(
            lockType = uiState.settings.appLockType,
            nowMs = uiState.nowMs,
            cooldownUntilMs = uiState.appLockCooldownUntilMs,
            errorMessage = uiState.appLockError,
            onSubmitSecret = { secret -> viewModel.unlockAppSession(secret) },
            onClearError = { viewModel.clearAppLockError() },
            onExitApp = { (context as? Activity)?.moveTaskToBack(true) }
        )
        return
    }

    if (!uiState.settings.termsAccepted) {
        TermsConsentScreen(
            onAcceptTerms = { viewModel.acceptTerms() }
        )
        return
    }

    val onToggleVpn: (Boolean) -> Unit = { enable ->
        if (enable) {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                launchExternalSystemFlow {
                    vpnPermissionLauncher.launch(prepareIntent)
                }
            } else {
                viewModel.setVpnEnabled(true)
            }
        } else {
            viewModel.setVpnEnabled(false)
        }
    }

    val onRequestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            launchExternalSystemFlow {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            viewModel.refreshPermissions()
        }
    }

    val onRequestBatteryUnrestricted: () -> Unit = {
        launchExternalSystemFlow {
            val launched = runCatching {
                context.startActivity(GuardPermissionHelper.buildBatteryOptimizationIntent(context))
            }.isSuccess
            if (!launched) {
                runCatching {
                    context.startActivity(GuardPermissionHelper.buildBatterySettingsFallbackIntent())
                }
            }
        }
    }

    if (!uiState.permissions.allRequiredGranted && !uiState.settings.permissionsSkipped) {
        PermissionGateScreen(
            permissions = uiState.permissions,
            onRequestDeviceAdmin = {
                launchExternalSystemFlow {
                    deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
                }
            },
            onRequestOverlay = {
                launchExternalSystemFlow {
                    context.startActivity(GuardPermissionHelper.buildOverlayPermissionIntent(context))
                }
            },
            onRequestAccessibility = {
                launchExternalSystemFlow {
                    context.startActivity(GuardPermissionHelper.buildAccessibilitySettingsIntent())
                }
            },
            onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
            onRequestVpn = { onToggleVpn(true) },
            onRequestNotifications = onRequestNotifications,
            onSkipPermissions = { viewModel.skipPermissionsOnboarding() }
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

    LaunchedEffect(requestedWidgetTab) {
        if (requestedWidgetTab == GuardWidgetUpdater.TAB_CALM) {
            navigateToTab(ROUTE_CALM)
            onConsumeWidgetTab()
        }
    }

    val isSecondaryRoute = currentRoute == ROUTE_SETTINGS ||
        currentRoute == ROUTE_ADVANCED ||
        currentRoute == ROUTE_DEVICES
    val topBarTitle = when (currentRoute) {
        ROUTE_SETTINGS -> "Settings"
        ROUTE_ADVANCED -> "Advanced Settings"
        ROUTE_DEVICES -> "Multi-Device Sync"
        ROUTE_BLOCKLIST -> "Blocklist"
        ROUTE_CALM -> "Calm Mode"
        ROUTE_STATS -> "My Stats"
        else -> "AmarGuard"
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!isSecondaryRoute) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_selfguard_app_icon),
                                    contentDescription = "AmarGuard logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = topBarTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    navigationIcon = {
                        if (isSecondaryRoute) {
                            IconButton(
                                onClick = { navController.popBackStack() },
                                modifier = Modifier.testTag("top_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                        }
                    },
                    actions = {
                        if (currentRoute != ROUTE_DEVICES) {
                            IconButton(
                                onClick = {
                                    if (cloudSyncViewModel == null) {
                                        onRequestCloudSignIn()
                                    } else {
                                        navController.navigate(ROUTE_DEVICES) {
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("open_devices_sync_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudSync,
                                    contentDescription = if (cloudSyncViewModel == null) "Sign in to Sync" else "Multi-Device Sync",
                                    tint = when {
                                        cloudSyncViewModel == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                        cloudSyncStatus?.errorMessage == null -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.error
                                    }
                                )
                            }
                        }
                        if (currentRoute != ROUTE_SETTINGS) {
                            IconButton(
                                onClick = {
                                    navController.navigate(ROUTE_SETTINGS) {
                                        launchSingleTop = true
                                    }
                                },
                                modifier = Modifier.testTag("open_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Settings"
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail && !isSecondaryRoute) {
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
                if (useRail && !isSecondaryRoute) {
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
                        startDestination = ROUTE_SHIELD,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                    ) {
                        composable(ROUTE_SHIELD) {
                            DashboardScreen(
                                uiState = uiState,
                                onToggleMasterShield = { enable ->
                                    runWithChallengeIfNeeded(!enable, "turn off AmarGuard") {
                                        viewModel.toggleMasterShield(enable)
                                    }
                                },
                                onRequestDeviceAdmin = {
                                    launchExternalSystemFlow {
                                        deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
                                    }
                                },
                                onUpdateSetting = { settingKey, label, transform ->
                                    val before = uiState.settings
                                    val after = transform(before)
                                    val weakened = (!after.antiSettingsView && before.antiSettingsView) ||
                                        (!after.autoBlockNewApps && before.autoBlockNewApps) ||
                                        (!after.autoBlockNewBrowsers && before.autoBlockNewBrowsers)
                                    runWithChallengeIfNeeded(weakened, label) {
                                        viewModel.updateSettings(settingKey, label, transform)
                                    }
                                },
                                onCheckInStreak = { viewModel.checkInToday() },
                                onResetStreak = { viewModel.resetStreak() },
                                onSaveAccountabilityPartner = { name, contact ->
                                    viewModel.updateAccountabilityPartner(name, contact)
                                },
                                onOpenAdvancedSettings = {
                                    navController.navigate(ROUTE_ADVANCED) { launchSingleTop = true }
                                },
                                onConfirmPendingChange = { item -> viewModel.confirmPendingChange(item) },
                                onCancelPendingChange = { id -> viewModel.cancelPendingChange(id) }
                            )
                        }

                        composable(ROUTE_BLOCKLIST) {
                            BlocklistScreen(
                                uiState = uiState,
                                onLockApp = { pkg, name, duration, strict, persist, cooldownMins ->
                                    viewModel.lockApp(pkg, name, duration, strict, persist, cooldownMins)
                                },
                                onUnlockApp = { pkg, name ->
                                    runWithChallengeIfNeeded(true, "unlock $name") {
                                        viewModel.unlockApp(pkg)
                                    }
                                },
                                onUpdateSetting = { settingKey, label, transform ->
                                    val before = uiState.settings
                                    val after = transform(before)
                                    val weakened = (!after.blockYoutubeShorts && before.blockYoutubeShorts) ||
                                        (!after.blockFacebookReels && before.blockFacebookReels) ||
                                        (!after.blockInstagramReels && before.blockInstagramReels) ||
                                        (!after.blockTiktok && before.blockTiktok) ||
                                        (!after.blockSnapchatSpotlight && before.blockSnapchatSpotlight) ||
                                        (!after.blockNudeContent && before.blockNudeContent) ||
                                        (!after.blockSemiNudeContent && before.blockSemiNudeContent)
                                    runWithChallengeIfNeeded(weakened, label) {
                                        viewModel.updateSettings(settingKey, label, transform)
                                    }
                                },
                                onToggleVpn = { enable ->
                                    runWithChallengeIfNeeded(!enable, "turn off DNS & IP Shield") {
                                        onToggleVpn(enable)
                                    }
                                },
                                onSelectDnsProfile = { profile ->
                                    val weakened = profile.ordinal > uiState.settings.dnsFilterProfile.ordinal &&
                                        uiState.settings.vpnFilterEnabled
                                    runWithChallengeIfNeeded(weakened, "switch DNS to ${profile.label}") {
                                        viewModel.setDnsFilterProfile(profile)
                                    }
                                },
                                onToggleVisualShield = { enable ->
                                    if (enable || !uiState.isVisualCaptureRunning) {
                                        val mgr = context.getSystemService(MediaProjectionManager::class.java)
                                        if (mgr != null) {
                                            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                mgr.createScreenCaptureIntent(
                                                    MediaProjectionConfig.createConfigForDefaultDisplay()
                                                )
                                            } else {
                                                mgr.createScreenCaptureIntent()
                                            }
                                            launchExternalSystemFlow {
                                                visualCaptureLauncher.launch(captureIntent)
                                            }
                                        }
                                    } else {
                                        runWithChallengeIfNeeded(true, "turn off Visual Screen Shield") {
                                            viewModel.disableVisualShield()
                                        }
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

                        composable(ROUTE_CALM) {
                            CalmScreen(
                                uiState = uiState,
                                onStartCalmMode = { durationMs, preventExit ->
                                    viewModel.startCalmMode(durationMs, preventExit)
                                },
                                onStopCalmMode = {
                                    runWithChallengeIfNeeded(true, "exit Calm Mode") {
                                        viewModel.stopCalmMode()
                                    }
                                },
                                onTogglePreventExit = { enable ->
                                    runWithChallengeIfNeeded(!enable && uiState.isCalmModeActive, "disable Prevent Exit") {
                                        viewModel.setCalmPreventExit(enable)
                                    }
                                },
                                onToggleAllowedApp = { pkg ->
                                    viewModel.toggleCalmAllowedApp(pkg)
                                },
                                onSetAllowedApps = { pkgs ->
                                    viewModel.setCalmAllowedApps(pkgs)
                                }
                            )
                        }

                        composable(ROUTE_STATS) {
                            StatsScreen(
                                uiState = uiState,
                                onRequestUsageAccess = {
                                    launchExternalSystemFlow {
                                        val launched = runCatching {
                                            context.startActivity(
                                                GuardPermissionHelper.buildUsageAccessSettingsIntent(context)
                                            )
                                        }.isSuccess
                                        if (!launched) {
                                            runCatching {
                                                context.startActivity(
                                                    GuardPermissionHelper.buildUsageAccessFallbackIntent()
                                                )
                                            }
                                        }
                                    }
                                },
                                onApplyRecommendation = { action ->
                                    viewModel.applyRecommendationAction(action)
                                },
                                onOpenCalm = { navigateToTab(ROUTE_CALM) },
                                onOpenBlocklist = { navigateToTab(ROUTE_BLOCKLIST) }
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            val devicesState = if (cloudSyncViewModel != null) {
                                cloudSyncViewModel.devicesState.collectAsStateWithLifecycle().value
                            } else {
                                CloudUiState.Loading
                            }
                            val devicesList = (devicesState as? CloudUiState.Success)?.data.orEmpty()
                            val deviceCount = devicesList.size
                            val currentDevId = cloudSyncStatus?.currentDeviceId.orEmpty()
                            val onlineCount = devicesList.count {
                                it.id == currentDevId || it.isOnline(uiState.nowMs)
                            }
                            SettingsScreen(
                                uiState = uiState,
                                cloudAccount = cloudSyncViewModel?.accountInfo,
                                cloudSyncStatus = cloudSyncStatus,
                                linkedDeviceCount = deviceCount,
                                onlineDeviceCount = onlineCount,
                                onOpenDevicesSync = {
                                    if (cloudSyncViewModel == null) {
                                        onRequestCloudSignIn()
                                    } else {
                                        navController.navigate(ROUTE_DEVICES) { launchSingleTop = true }
                                    }
                                },
                                onToggleDarkMode = { viewModel.toggleTheme() },
                                onSelectThemeColor = { color -> viewModel.setThemeColor(color) },
                                onConfigureAppLock = { type, newSecret, currentSecret, lockOnBg, onFinished ->
                                    viewModel.configureAppLock(type, newSecret, currentSecret, lockOnBg, onFinished)
                                },
                                onDisableAppLock = { currentSecret, onFinished ->
                                    viewModel.disableAppLock(currentSecret, onFinished)
                                },
                                onToggleAppLockOnBackground = { enable ->
                                    runWithChallengeIfNeeded(!enable, "keep unlocked in background") {
                                        viewModel.setAppLockOnBackground(enable)
                                    }
                                },
                                onLockAppNow = { viewModel.lockAppSessionNow() },
                                onSaveParentEmergencyEmail = { email, lockNow ->
                                    viewModel.setParentEmergencyEmail(email, lockNow)
                                },
                                onLockParentEmergencyEmail = { viewModel.lockParentEmergencyEmail() },
                                onSendParentEmergencyCode = { viewModel.sendParentEmergencyUnlockCode() },
                                onVerifyParentEmergencyCode = { code, onCleared ->
                                    viewModel.verifyParentEmergencyUnlockCode(code) { res ->
                                        if (res.isSuccess) onCleared()
                                    }
                                },
                                onRequestAccessibility = {
                                    launchExternalSystemFlow {
                                        context.startActivity(GuardPermissionHelper.buildAccessibilitySettingsIntent())
                                    }
                                },
                                onRequestDeviceAdmin = {
                                    launchExternalSystemFlow {
                                        deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
                                    }
                                },
                                onRequestOverlay = {
                                    launchExternalSystemFlow {
                                        context.startActivity(GuardPermissionHelper.buildOverlayPermissionIntent(context))
                                    }
                                },
                                onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                                onToggleVpn = { enable ->
                                    runWithChallengeIfNeeded(!enable, "turn off DNS & IP Shield") {
                                        onToggleVpn(enable)
                                    }
                                },
                                onRequestNotifications = onRequestNotifications,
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
                                onInstantCooldown = { viewModel.triggerInstantCooldownLockdown() },
                                onOpenAdvancedSettings = {
                                    navController.navigate(ROUTE_ADVANCED) { launchSingleTop = true }
                                },
                                onReopenPermissionsSetup = {
                                    viewModel.resumePermissionsOnboarding()
                                },
                                onWidgetPinFeedback = { msg ->
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                },
                                onUpdateSchedule = { settingKey, label, transform ->
                                    val before = uiState.settings
                                    val after = transform(before)
                                    val weakened = (!after.scheduleEnabled && before.scheduleEnabled) ||
                                        (after.scheduleBlockOnlyDuringWindow && !before.scheduleBlockOnlyDuringWindow)
                                    runWithChallengeIfNeeded(weakened, label) {
                                        viewModel.updateSettings(settingKey, label, transform)
                                    }
                                },
                                appUpdateState = appUpdateState,
                                onCheckForUpdate = { viewModel.checkForAppUpdate(silent = false) },
                                onOpenUpdateDownload = { url ->
                                    if (AppUpdateChecker.isSafeGitHubUrl(url)) {
                                        launchExternalSystemFlow {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            }
                                        }
                                    }
                                }
                            )
                        }

                        composable(ROUTE_DEVICES) {
                            val activeCloudVm = cloudSyncViewModel
                            val activeSyncStatus = cloudSyncStatus
                            if (activeCloudVm == null || activeSyncStatus == null) {
                                AuthScreen(
                                    onAuthSuccess = { navController.popBackStack() },
                                    onSkipSignIn = { navController.popBackStack() }
                                )
                            } else {
                                val devicesState by activeCloudVm.devicesState.collectAsStateWithLifecycle()
                                val cloudLockedAppsState by activeCloudVm.cloudLockedAppsState.collectAsStateWithLifecycle()
                                val cloudEventsState by activeCloudVm.cloudEventsState.collectAsStateWithLifecycle()
                                DevicesSyncScreen(
                                    account = activeCloudVm.accountInfo,
                                    syncStatus = activeSyncStatus,
                                    devicesState = devicesState,
                                    lockedAppsState = cloudLockedAppsState,
                                    eventsState = cloudEventsState,
                                    onSyncNow = { activeCloudVm.syncNow() },
                                    onRefreshPresence = { activeCloudVm.onAppResumed() },
                                    onSignOut = {
                                        signOutFromGoogle(
                                            credentialManager = credentialManager,
                                            scope = coroutineScope,
                                            beforeFirebaseSignOut = {
                                                activeCloudVm.stopSync()
                                            }
                                        )
                                    },
                                    onRemoveDevice = { device ->
                                        activeCloudVm.removeLinkedDevice(device)
                                    },
                                    onLockDesktopApp = { platform, processName, label, durationMs ->
                                        activeCloudVm.lockDesktopApp(platform, processName, label, durationMs)
                                    },
                                    onUnlockDesktopApp = { platform, processName, label ->
                                        runWithChallengeIfNeeded(true, "unlock $label on ${platform.label}") {
                                            activeCloudVm.unlockDesktopApp(platform, processName, label)
                                        }
                                    }
                                )
                            }
                        }

                        composable(ROUTE_ADVANCED) {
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
                                onSaveParentEmergencyEmail = { email, lockNow ->
                                    viewModel.setParentEmergencyEmail(email, lockNow)
                                },
                                onLockParentEmergencyEmail = { viewModel.lockParentEmergencyEmail() },
                                onSendParentEmergencyCode = { viewModel.sendParentEmergencyUnlockCode() },
                                onVerifyParentEmergencyCode = { code, onCleared ->
                                    viewModel.verifyParentEmergencyUnlockCode(code) { res ->
                                        if (res.isSuccess) onCleared()
                                    }
                                },
                                onRequestDeviceAdmin = {
                                    launchExternalSystemFlow {
                                        deviceAdminLauncher.launch(GuardPermissionHelper.buildDeviceAdminIntent(context))
                                    }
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

    if (appUpdateState.shouldPromptUser) {
        val updateInfo = appUpdateState.info
        if (updateInfo != null) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissAppUpdateDialog() },
                title = { Text("Update Available (v${updateInfo.latestVersion})") },
                text = {
                    Text(
                        buildString {
                            append("A newer version of AmarGuard is available (installed: v${updateInfo.currentVersion}).\n\n")
                            if (updateInfo.releaseNotes.isNotBlank()) {
                                append(updateInfo.releaseNotes.take(360))
                                append("\n\n")
                            }
                            append("Tap Download & Install to start the direct APK download in your browser, then tap Open to install.")
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.dismissAppUpdateDialog()
                            if (AppUpdateChecker.isSafeGitHubUrl(updateInfo.apkDownloadUrl)) {
                                launchExternalSystemFlow {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(updateInfo.apkDownloadUrl))
                                        )
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("update_dialog_confirm_button")
                    ) {
                        Text("Download & Install")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.dismissAppUpdateDialog() },
                        modifier = Modifier.testTag("update_dialog_later_button")
                    ) {
                        Text("Later")
                    }
                }
            )
        }
    }
}
