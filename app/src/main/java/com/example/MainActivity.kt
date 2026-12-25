package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.model.ExportMode
import com.example.core.model.ReferenceMode
import com.example.ui.NexoraViewModel
import com.example.ui.navigation.Routes
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AnalysisScreen
import com.example.ui.screens.AudioTrackSelectionScreen
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.FineTuneScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ReferenceSelectionScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.SyncResultsScreen
import com.example.ui.theme.NexoraAudioSyncTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as NexoraApplication
        setContent {
            val vm: NexoraViewModel = viewModel(
                factory = NexoraViewModel.Factory(app, app.container),
            )
            val prefs by vm.preferences.collectAsStateWithLifecycle()
            NexoraAudioSyncTheme(themeMode = prefs.themeMode) {
                NexoraAppRoot(viewModel = vm)
            }
        }
    }
}

private data class TopNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val topNavItems = listOf(
    TopNavItem(Routes.HOME, "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    TopNavItem(Routes.HISTORY, "History", Icons.Rounded.History, Icons.Outlined.History),
    TopNavItem(Routes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
    TopNavItem(Routes.ABOUT, "About", Icons.Rounded.Info, Icons.Outlined.Info),
)

@Composable
private fun NexoraAppRoot(viewModel: NexoraViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.SPLASH

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // SAF OpenDocument launchers (zero broad storage permissions)
    val refPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onReferenceFilePicked(uri)
    }

    val targetPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onTargetFilePicked(uri)
    }

    val saveAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(uiState.audioExportFormat.mimeType),
    ) { uri ->
        if (uri != null) viewModel.startExport(uri)
    }

    val saveVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
    ) { uri ->
        if (uri != null) viewModel.startExport(uri)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Proceed with analysis regardless of notification grant
        navController.navigate(Routes.ANALYSIS)
        viewModel.startAnalysis(
            onCompleted = {
                navController.navigate(Routes.RESULTS) {
                    popUpTo(Routes.ANALYSIS) { inclusive = true }
                }
            },
        )
    }

    fun launchAnalysisFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            navController.navigate(Routes.ANALYSIS)
            viewModel.startAnalysis(
                onCompleted = {
                    navController.navigate(Routes.RESULTS) {
                        popUpTo(Routes.ANALYSIS) { inclusive = true }
                    }
                },
            )
        }
    }

    val showTopLevelNav = currentRoute in topNavItems.map { it.route }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (showTopLevelNav && !useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        topNavItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(item.route) {
                                        popUpTo(Routes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("nav_${item.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showTopLevelNav && useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        topNavItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(item.route) {
                                        popUpTo(Routes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("rail_${item.route}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.SPLASH,
                    ) {
                        composable(Routes.SPLASH) {
                            SplashScreen(
                                onFinished = {
                                    navController.navigate(Routes.HOME) {
                                        popUpTo(Routes.SPLASH) { inclusive = true }
                                    }
                                },
                            )
                        }

                        composable(Routes.HOME) {
                            HomeScreen(
                                uiState = uiState,
                                recentHistory = history,
                                onSelectModeAndOpen = { mode ->
                                    viewModel.setReferenceMode(mode)
                                    navController.navigate(Routes.REFERENCE_SELECT)
                                },
                                onPickTargetAudio = {
                                    targetPickerLauncher.launch(arrayOf("audio/*", "*/*"))
                                },
                                onOpenTrackSelection = {
                                    navController.navigate(Routes.TRACK_SELECT)
                                },
                                onAnalyzeClicked = { launchAnalysisFlow() },
                                onOpenHistoryResult = { item ->
                                    viewModel.openHistoryResult(item)
                                    navController.navigate(Routes.RESULTS)
                                },
                                onOpenAllHistory = {
                                    navController.navigate(Routes.HISTORY) {
                                        popUpTo(Routes.HOME) { saveState = true }
                                        launchSingleTop = true
                                    }
                                },
                                onOpenSettings = {
                                    navController.navigate(Routes.SETTINGS) {
                                        popUpTo(Routes.HOME) { saveState = true }
                                        launchSingleTop = true
                                    }
                                },
                                onOpenAbout = {
                                    navController.navigate(Routes.ABOUT)
                                },
                            )
                        }

                        composable(Routes.REFERENCE_SELECT) {
                            ReferenceSelectionScreen(
                                uiState = uiState,
                                onSwitchMode = { mode -> viewModel.setReferenceMode(mode) },
                                onPickReferenceFile = {
                                    val mimes = if (uiState.referenceMode == ReferenceMode.VIDEO) {
                                        arrayOf("video/*", "application/x-matroska", "*/*")
                                    } else {
                                        arrayOf("audio/*", "*/*")
                                    }
                                    refPickerLauncher.launch(mimes)
                                },
                                onContinueToTracks = {
                                    if (uiState.referenceMode == ReferenceMode.VIDEO || (uiState.referenceMedia?.audioTracks?.size ?: 0) > 1) {
                                        navController.navigate(Routes.TRACK_SELECT)
                                    } else {
                                        navController.popBackStack(Routes.HOME, inclusive = false)
                                    }
                                },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.TRACK_SELECT) {
                            AudioTrackSelectionScreen(
                                uiState = uiState,
                                onSelectTrack = { viewModel.selectReferenceTrack(it) },
                                onConfirm = {
                                    navController.popBackStack(Routes.HOME, inclusive = false)
                                },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.ANALYSIS) {
                            AnalysisScreen(
                                uiState = uiState,
                                onCancel = { viewModel.cancelAnalysis() },
                                onRetry = { launchAnalysisFlow() },
                                onBackToHome = {
                                    navController.popBackStack(Routes.HOME, inclusive = false)
                                },
                            )
                        }

                        composable(Routes.RESULTS) {
                            SyncResultsScreen(
                                result = uiState.currentResult,
                                fineTuneDelayMs = uiState.fineTuneDelayMs,
                                onOpenFineTune = { navController.navigate(Routes.FINE_TUNE) },
                                onOpenExport = { navController.navigate(Routes.EXPORT) },
                                onReAnalyze = {
                                    navController.popBackStack(Routes.HOME, inclusive = false)
                                },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.FINE_TUNE) {
                            FineTuneScreen(
                                uiState = uiState,
                                onSetDelayMs = { viewModel.setFineTuneDelay(it) },
                                onNudgeDelayMs = { viewModel.nudgeFineTuneDelay(it) },
                                onResetDelay = { viewModel.resetFineTuneDelay() },
                                onSetMixMode = { viewModel.setPreviewMixMode(it) },
                                onSetAfterMode = { viewModel.setPreviewAfterMode(it) },
                                onTogglePreview = { viewModel.togglePreviewPlayback() },
                                onOpenExport = {
                                    viewModel.stopPreview()
                                    navController.navigate(Routes.EXPORT)
                                },
                                onBack = {
                                    viewModel.stopPreview()
                                    navController.popBackStack()
                                },
                            )
                        }

                        composable(Routes.EXPORT) {
                            ExportScreen(
                                uiState = uiState,
                                suggestedFileName = viewModel.suggestedExportFileName(),
                                onSetExportMode = { viewModel.setExportMode(it) },
                                onSetAudioFormat = { viewModel.setAudioExportFormat(it) },
                                onSetIncludeOriginalAudio = { viewModel.setIncludeOriginalAudioInMux(it) },
                                onSetLanguageCode = { viewModel.setOutputLanguageCode(it) },
                                onLaunchSavePicker = {
                                    val fileName = viewModel.suggestedExportFileName()
                                    if (uiState.exportMode == ExportMode.MUX_INTO_VIDEO) {
                                        saveVideoLauncher.launch(fileName)
                                    } else {
                                        saveAudioLauncher.launch(fileName)
                                    }
                                },
                                onCancelExport = { viewModel.cancelExport() },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.HISTORY) {
                            HistoryScreen(
                                history = history,
                                onOpenResult = { item ->
                                    viewModel.openHistoryResult(item)
                                    navController.navigate(Routes.RESULTS)
                                },
                                onDeleteItem = { viewModel.deleteHistoryItem(it) },
                                onClearAll = { viewModel.clearAllHistory() },
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                uiState = uiState,
                                preferences = preferences,
                                onSetThemeMode = { viewModel.setThemeMode(it) },
                                onSetPreset = { viewModel.setAnalysisPreset(it) },
                                onSetSearchWindowSec = { viewModel.setMaxSearchWindowSec(it) },
                                onClearCache = { viewModel.clearTempCache() },
                            )
                        }

                        composable(Routes.ABOUT) {
                            AboutScreen(onBack = null)
                        }
                    }
                }
            }
        }
    }
}
