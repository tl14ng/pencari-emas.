package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.firebase.configureAppCheck
import com.example.core.i18n.LocalStrings
import com.example.core.i18n.stringsFor
import com.example.core.notifications.TradeNotificationHelper
import com.example.core.security.BiometricHelper
import com.example.core.service.ScalpingBotForegroundService
import com.example.core.service.ScalpingRuntimeManager
import com.example.data.ai.StrategyDiscoveryRepository
import com.example.data.model.ThemeMode
import com.example.data.repository.TradingRepository
import com.example.data.repository.UserPreferencesRepository
import com.example.data.repository.UserPrefs
import com.example.ui.auth.AuthScreen
import com.example.ui.screens.BacktestScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.RiskManagementScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StrategyAiScreen
import com.example.ui.theme.AurumScalpTheme
import com.example.ui.viewmodel.TradingViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_STRATEGY = "strategy"
const val ROUTE_BACKTEST = "backtest"
const val ROUTE_LOGS = "logs"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_RISK_MANAGEMENT = "risk_management"

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)
        TradeNotificationHelper.ensureChannels(this)
        enableEdgeToEdge()

        val prefsRepo = UserPreferencesRepository(applicationContext)

        setContent {
            val userPrefsNullable by prefsRepo.prefsFlow.collectAsStateWithLifecycle(initialValue = null)
            val userPrefs = userPrefsNullable ?: UserPrefs()
            val useDark = when (userPrefs.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            LaunchedEffect(useDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
            }

            CompositionLocalProvider(LocalStrings provides stringsFor(userPrefs.language)) {
                AurumScalpTheme(darkTheme = useDark) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        if (userPrefsNullable == null) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            AppRoot(
                                activity = this@MainActivity,
                                prefsRepo = prefsRepo,
                                userPrefs = userPrefs
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRoot(
    activity: FragmentActivity,
    prefsRepo: UserPreferencesRepository,
    userPrefs: UserPrefs
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var terminalUnlocked by rememberSaveable { mutableStateOf(!userPrefs.biometricEnabled) }
    var lastAuthenticatedUid by rememberSaveable { mutableStateOf(currentUser?.uid) }
    val latestUserPrefs by rememberUpdatedState(userPrefs)

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            val nextUser = auth.currentUser
            val nextUid = nextUser?.uid
            val prevUid = lastAuthenticatedUid
            if (prevUid != null && nextUid != prevUid) {
                ScalpingBotForegroundService.stop(activity.applicationContext)
                ScalpingRuntimeManager.stopSession()
                activity.viewModelStore.clear()
            }
            if (nextUid == null) {
                ScalpingBotForegroundService.stop(activity.applicationContext)
                ScalpingRuntimeManager.stopSession()
                terminalUnlocked = !latestUserPrefs.biometricEnabled
                lastAuthenticatedUid = null
            } else {
                if (prevUid == null) {
                    // Fresh sign-in from AuthScreen should enter terminal without immediately re-prompting biometrics
                    terminalUnlocked = true
                }
                lastAuthenticatedUid = nextUid
            }
            currentUser = nextUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(userPrefs.biometricEnabled) {
        if (!userPrefs.biometricEnabled) {
            terminalUnlocked = true
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {
            currentUser = Firebase.auth.currentUser
            terminalUnlocked = true
        })
    } else if (userPrefs.biometricEnabled && !terminalUnlocked) {
        BiometricLockGate(
            activity = activity,
            onUnlocked = { terminalUnlocked = true }
        )
    } else {
        key(user.uid) {
            AuthenticatedTerminal(
                currentUserId = user.uid,
                prefsRepo = prefsRepo
            )
        }
    }
}

@Composable
private fun BiometricLockGate(
    activity: FragmentActivity,
    onUnlocked: () -> Unit
) {
    val strings = LocalStrings.current
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun triggerPrompt() {
        BiometricHelper.authenticate(
            activity = activity,
            title = strings.unlockTerminalTitle,
            subtitle = strings.unlockTerminalSubtitle,
            onSuccess = onUnlocked,
            onError = { errorMsg = it }
        )
    }

    LaunchedEffect(Unit) {
        if (BiometricHelper.canAuthenticate(activity)) {
            triggerPrompt()
        } else {
            onUnlocked()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = strings.unlockTerminalTitle,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dp)
                )
                Text(strings.unlockTerminalTitle, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = strings.unlockTerminalSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = { triggerPrompt() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("biometric_unlock_button")
                ) {
                    Text(strings.unlockBtn)
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedTerminal(
    currentUserId: String,
    prefsRepo: UserPreferencesRepository
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val viewModel: TradingViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                TradingViewModel(
                    appContext = app,
                    repository = TradingRepository(db),
                    prefsRepo = prefsRepo,
                    aiRepo = StrategyDiscoveryRepository(),
                    networkClient = ScalpingRuntimeManager.getOrCreateNetworkClient(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DASHBOARD
    val snackbarHostState = remember { SnackbarHostState() }
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val destinations = remember(strings) {
        listOf(
            NavDestination(ROUTE_DASHBOARD, strings.navDashboard, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard),
            NavDestination(ROUTE_STRATEGY, strings.navStrategy, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
            NavDestination(ROUTE_BACKTEST, strings.navBacktest, Icons.Rounded.Science, Icons.Outlined.Science),
            NavDestination(ROUTE_LOGS, strings.navLogs, Icons.AutoMirrored.Rounded.ReceiptLong, Icons.AutoMirrored.Outlined.ReceiptLong),
            NavDestination(ROUTE_SETTINGS, strings.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings)
        )
    }

    fun navigateTo(route: String) {
        if (currentRoute == ROUTE_RISK_MANAGEMENT) {
            navController.popBackStack(ROUTE_RISK_MANAGEMENT, inclusive = true)
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!isWide) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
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
                if (isWide) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_DASHBOARD,
                        modifier = Modifier.widthIn(max = 1040.dp).fillMaxSize()
                    ) {
                        composable(ROUTE_DASHBOARD) {
                            DashboardScreen(
                                viewModel = viewModel,
                                isWideLayout = isWide,
                                onOpenRiskManagement = {
                                    if (navController.currentBackStackEntry?.destination?.route != ROUTE_RISK_MANAGEMENT) {
                                        navController.navigate(ROUTE_RISK_MANAGEMENT) { launchSingleTop = true }
                                    }
                                }
                            )
                        }
                        composable(ROUTE_STRATEGY) {
                            StrategyAiScreen(viewModel = viewModel)
                        }
                        composable(ROUTE_BACKTEST) {
                            BacktestScreen(viewModel = viewModel)
                        }
                        composable(ROUTE_LOGS) {
                            LogsScreen(viewModel = viewModel)
                        }
                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                viewModel = viewModel,
                                onOpenRiskManagement = {
                                    if (navController.currentBackStackEntry?.destination?.route != ROUTE_RISK_MANAGEMENT) {
                                        navController.navigate(ROUTE_RISK_MANAGEMENT) { launchSingleTop = true }
                                    }
                                }
                            )
                        }
                        composable(ROUTE_RISK_MANAGEMENT) {
                            RiskManagementScreen(
                                viewModel = viewModel,
                                onBack = {
                                    if (navController.currentBackStackEntry?.destination?.route == ROUTE_RISK_MANAGEMENT) {
                                        navController.popBackStack()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
