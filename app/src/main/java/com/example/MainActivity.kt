package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
import com.example.data.AiRepository
import com.example.data.BpRepository
import com.example.data.GUEST_USER_ID
import com.example.data.LocalBpStore
import com.example.firebase.SafeFirebaseProvider
import com.example.firebase.configureAppCheck
import com.example.firebase.safeAuthStateFlow
import com.example.firebase.signOutUser
import com.example.ui.screens.AnalysisScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CameraScanScreen
import com.example.ui.screens.CoachAndStudioScreen
import com.example.ui.screens.TrackerScreen
import com.example.ui.theme.RatDragonBpTheme
import com.example.viewmodel.BpViewModel

const val ROUTE_TRACKER = "tracker"
const val ROUTE_CAMERA = "camera"
const val ROUTE_ANALYSIS = "analysis"
const val ROUTE_COACH = "coach"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val AppDestinations = listOf(
    NavDestinationItem(ROUTE_TRACKER, "기록", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    NavDestinationItem(ROUTE_CAMERA, "카메라", Icons.Filled.CameraAlt, Icons.Outlined.CameraAlt),
    NavDestinationItem(ROUTE_ANALYSIS, "분석", Icons.Filled.Analytics, Icons.Outlined.Analytics),
    NavDestinationItem(ROUTE_COACH, "AI 코치", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Firebase가 활성화된 환경에서만 App Check를 안전하게 구성 (미설정 시 무시)
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            RatDragonBpTheme(darkTheme = false) {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    val localStore = remember(context) { LocalBpStore(context) }
    val auth = remember(context) { SafeFirebaseProvider.getAuthOrNull(context) }
    val authFlow = remember(auth) { safeAuthStateFlow(auth) }
    val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = auth?.currentUser)
    var guestModeActive by remember { mutableStateOf(localStore.isGuestModeEnabled()) }

    val user = currentUser
    when {
        user != null -> {
            LaunchedEffect(user.uid) {
                if (guestModeActive) {
                    localStore.setGuestModeEnabled(false)
                    guestModeActive = false
                }
            }
            key(user.uid) {
                MainAppShell(
                    currentUserId = user.uid,
                    isGuestMode = false,
                    onExitSession = {}
                )
            }
        }

        guestModeActive -> {
            key(GUEST_USER_ID) {
                MainAppShell(
                    currentUserId = GUEST_USER_ID,
                    isGuestMode = true,
                    onExitSession = {
                        localStore.setGuestModeEnabled(false)
                        guestModeActive = false
                    }
                )
            }
        }

        else -> {
            AuthScreen(
                onAuthSuccess = {},
                onGuestStart = {
                    localStore.setGuestModeEnabled(true)
                    guestModeActive = true
                }
            )
        }
    }
}

@Composable
private fun MainAppShell(
    currentUserId: String,
    isGuestMode: Boolean,
    onExitSession: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val viewModel: BpViewModel = viewModel(
        key = "${currentUserId}_$isGuestMode",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = if (isGuestMode) null else SafeFirebaseProvider.getFirestoreOrNull(app)
                val auth = if (isGuestMode) null else SafeFirebaseProvider.getAuthOrNull(app)
                val effectiveGuestMode = isGuestMode || db == null || auth == null
                val localStore = LocalBpStore(app)
                BpViewModel(
                    bpRepository = BpRepository(
                        db = db,
                        localStore = localStore,
                        isGuestMode = effectiveGuestMode,
                        auth = auth
                    ),
                    aiRepository = AiRepository(),
                    currentUserId = currentUserId,
                    isGuestMode = effectiveGuestMode
                )
            }
        }
    )

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_TRACKER

    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        AppDestinations.forEach { dest ->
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
                if (useNavRail) {
                    NavigationRail {
                        AppDestinations.forEach { dest ->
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

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_TRACKER
                    ) {
                        composable(ROUTE_TRACKER) {
                            TrackerScreen(
                                viewModel = viewModel,
                                onNavigateToCamera = { navigateToTab(ROUTE_CAMERA) },
                                onSignOutClick = {
                                    if (viewModel.isGuestMode) {
                                        onExitSession()
                                    } else {
                                        signOutUser(context, scope)
                                    }
                                }
                            )
                        }
                        composable(ROUTE_CAMERA) {
                            CameraScanScreen(
                                viewModel = viewModel,
                                onNavigateToTracker = { navigateToTab(ROUTE_TRACKER) }
                            )
                        }
                        composable(ROUTE_ANALYSIS) {
                            AnalysisScreen(viewModel = viewModel)
                        }
                        composable(ROUTE_COACH) {
                            CoachAndStudioScreen(viewModel = viewModel)
                        }
                    }
                }
            }
        }
    }
}
