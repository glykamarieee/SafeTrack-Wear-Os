package com.safetrack.watch.app.navigation

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.safetrack.watch.AppContainer
import com.safetrack.watch.app.ui.connect.ConnectScreen
import com.safetrack.watch.app.ui.connect.ConnectViewModel
import com.safetrack.watch.app.ui.connect.ConnectedScreen
import com.safetrack.watch.app.ui.dashboard.DashboardScreen
import com.safetrack.watch.app.ui.dashboard.DashboardViewModel
import com.safetrack.watch.app.ui.dashboard.SafeZoneScreen
import com.safetrack.watch.app.ui.dashboard.StatusScreen
import com.safetrack.watch.app.ui.permissions.Permissions
import com.safetrack.watch.app.ui.permissions.PermissionsScreen
import com.safetrack.watch.app.ui.sos.SosScreen
import com.safetrack.watch.app.ui.tour.WatchTour
import com.safetrack.watch.app.ui.tour.WatchTourPrefs
import com.safetrack.watch.services.MonitoringService
import com.safetrack.watch.services.sos.SyncWorker

private object Routes {
    const val DASHBOARD = "dashboard"
    const val SAFE_ZONE = "safe-zone"
    const val STATUS = "status"
}

/**
 * FIRST LAUNCH -> Device Connection -> Connected -> (permissions) -> Child Dashboard
 * The SOS screens are drawn on top whenever an SOS is active, from any screen.
 */
@Composable
fun SafeTrackRoot(container: AppContainer) {
    val context = LocalContext.current
    val session by container.devices.session.collectAsStateWithLifecycle()
    val justConnected by container.devices.justConnected.collectAsStateWithLifecycle()
    val sosState by container.sosController.state.collectAsStateWithLifecycle()

    // Re-check permissions whenever the app returns to the foreground.
    var permissionCheck by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permissionCheck++ }
    val hasLocation = remember(permissionCheck) { Permissions.hasLocation(context) }
    val hasBackground = remember(permissionCheck) { Permissions.hasBackgroundLocation(context) }
    var backgroundSkipped by rememberSaveable { mutableStateOf(false) }
    // Dashboard tour: after each pairing (and on a watch's first run),
    // replayable from the Status screen.
    var showTour by rememberSaveable { mutableStateOf(!WatchTourPrefs.seen(context)) }

    val paired = session != null
    LaunchedEffect(paired, hasLocation) {
        if (paired) {
            SyncWorker.schedulePeriodic(context)
            if (hasLocation) MonitoringService.start(context)
        } else {
            SyncWorker.cancelAll(context)
        }
    }

    // Travel mode (walking, running, in a vehicle) for the guardian. Watches set
    // up before this was added already have location access, so they never see
    // the permission screen: ask once on the dashboard. Optional; without it
    // the mode comes from GPS speed.
    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            container.location.stop()
            container.location.start()
        }
    }
    LaunchedEffect(paired, hasLocation, showTour) {
        if (paired && hasLocation && !showTour && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !Permissions.hasActivityRecognition(context) && !Permissions.activityAsked(context)
        ) {
            Permissions.markActivityAsked(context)
            activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }

    // SOS auto-dial: asked once, after the activity question, on watches with a mobile line.
    val callLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(paired, hasLocation, showTour) {
        if (paired && hasLocation && !showTour && Permissions.activityAsked(context) &&
            Permissions.needsCallPermission(context) && !Permissions.callAsked(context)
        ) {
            Permissions.markCallAsked(context)
            callLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            // Every new pairing: Connected, then the dashboard tour, even when
            // this watch saw the tour before (e.g. paired to another child).
            justConnected != null -> ConnectedScreen(justConnected.orEmpty()) {
                showTour = true
                container.devices.acknowledgeConnected()
            }

            paired && showTour -> WatchTour(onDone = {
                WatchTourPrefs.markSeen(context)
                showTour = false
            })

            !paired -> {
                val vm: ConnectViewModel = viewModel(
                    factory = viewModelFactory { initializer { ConnectViewModel(container.devices) } },
                )
                ConnectScreen(vm)
            }

            !hasLocation -> PermissionsScreen(
                needsForeground = true,
                onChanged = { permissionCheck++ },
                onSkipBackground = {},
            )

            !hasBackground && !backgroundSkipped -> PermissionsScreen(
                needsForeground = false,
                onChanged = { permissionCheck++ },
                onSkipBackground = { backgroundSkipped = true },
            )

            else -> MainNavigation(
                container = container,
                backgroundLocationGranted = hasBackground,
                // Shows the "allow all the time" screen again.
                onAllowBackgroundLocation = { backgroundSkipped = false },
                onReplayTour = { showTour = true },
            )
        }

        if (paired) {
            SosScreen(
                state = sosState,
                onCancel = container.sosController::cancel,
                onDismiss = container.sosController::dismiss,
                onWithdraw = container.sosController::withdraw,
            )
        }
    }
}

@Composable
private fun MainNavigation(
    container: AppContainer,
    backgroundLocationGranted: Boolean,
    onAllowBackgroundLocation: () -> Unit,
    onReplayTour: () -> Unit,
) {
    val navController = rememberSwipeDismissableNavController()
    val dashboard: DashboardViewModel = viewModel(
        factory = viewModelFactory {
            initializer { DashboardViewModel(container.devices, container.monitoring, container.sosController) }
        },
    )

    SwipeDismissableNavHost(navController = navController, startDestination = Routes.DASHBOARD) {
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                viewModel = dashboard,
                onOpenSafeZone = { navController.navigate(Routes.SAFE_ZONE) },
                onOpenStatus = { navController.navigate(Routes.STATUS) },
                backgroundLocationGranted = backgroundLocationGranted,
                onAllowBackgroundLocation = onAllowBackgroundLocation,
            )
        }
        composable(Routes.SAFE_ZONE) { SafeZoneScreen(dashboard) }
        composable(Routes.STATUS) { StatusScreen(dashboard, onReplayTour = onReplayTour) }
    }
}
