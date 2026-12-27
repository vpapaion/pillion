package app.pillion.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalUriHandler
import app.pillion.core.AppInfo
import app.pillion.core.DashSetup
import app.pillion.core.DashResolution
import app.pillion.core.MirrorController
import app.pillion.core.MirrorFocus
import app.pillion.core.MirrorSettings
import app.pillion.core.MirrorZoom
import app.pillion.core.SettingsStore
import app.pillion.core.ThemeMode
import app.pillion.core.UpdateChecker
import app.pillion.core.UpdateInfo
import app.pillion.core.headunit.HeadUnitProfile
import app.pillion.core.headunit.HeadUnitRegistry

/** The public GitHub repository — shown in-app so anyone can read the source. */
const val REPO_URL = "https://github.com/vpapaion/pillion"

/**
 * App entry point: owns the top-level UI state and routes between bike-selection (first run), Home and
 * Settings. The controller is resolved per selected [HeadUnitProfile] via [controllerFor] (DIP), so the
 * shared UI never knows whether it's driving NaviLite (Bluetooth) or SDL (USB).
 */
@Composable
fun App(
    controllerFor: (HeadUnitProfile) -> MirrorController,
    updateChecker: UpdateChecker? = null,
    settingsStore: SettingsStore? = null,
    dashSetup: DashSetup? = null,
    googleMapsOverlaySupported: Boolean = false,
    onOpenNotificationAccess: () -> Unit = {},
    onExportDiagnosticLog: () -> Unit = {},
    home: HomeExtras = HomeExtras(),
) {
    var themeMode by remember { mutableStateOf(settingsStore?.themeMode() ?: ThemeMode.SYSTEM) }
    PillionTheme(themeMode) {
        var selectedBikeId by remember { mutableStateOf(settingsStore?.selectedBikeId()) }
        var changingBike by remember { mutableStateOf(false) }
        val profile = selectedBikeId?.let { HeadUnitRegistry.byId(it) }

        // First run shows the full onboarding; "Change bike" (from Settings) jumps to the picker.
        if (profile == null) {
            OnboardingScreen(
                profiles = HeadUnitRegistry.all(),
                onSelect = { p -> settingsStore?.setSelectedBikeId(p.id); selectedBikeId = p.id; changingBike = false },
                skipIntro = changingBike,
            )
            return@PillionTheme
        }

        val controller = remember(profile.id) { controllerFor(profile) }
        val state by controller.state.collectAsState()
        var quality by rememberSaveable { mutableStateOf(settingsStore?.imageQuality() ?: 40) }
        var maxFps by rememberSaveable { mutableStateOf(settingsStore?.frameLimit() ?: 15) }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        var showDashOnboarding by rememberSaveable { mutableStateOf(false) }
        var dashEnabled by remember { mutableStateOf(settingsStore?.dashEnabled() ?: false) }
        var dashResolution by remember { mutableStateOf(settingsStore?.dashResolution() ?: DashResolution.DEFAULT) }
        var mirrorZoomPercent by remember {
            mutableStateOf(settingsStore?.mirrorZoomPercent() ?: MirrorZoom.DEFAULT_PERCENT)
        }
        var mirrorFocus by remember {
            mutableStateOf(settingsStore?.mirrorFocus() ?: MirrorFocus.DEFAULT)
        }
        var googleMapsOverlayEnabled by remember {
            mutableStateOf(settingsStore?.googleMapsOverlayEnabled() ?: false)
        }
        var screenOffDirectionsEnabled by remember {
            mutableStateOf(settingsStore?.screenOffDirectionsEnabled() ?: false)
        }
        var showDisclaimer by rememberSaveable { mutableStateOf(settingsStore?.noticeAccepted() != true) }
        var mapFirst by remember { mutableStateOf(settingsStore?.mapFirst() ?: false) }
        var update by remember { mutableStateOf<UpdateInfo?>(null) }
        var updateDismissed by rememberSaveable { mutableStateOf(false) }
        val uriHandler = LocalUriHandler.current

        // Someone who has just set a destination wants the map that shows it.
        LaunchedEffect(home.routeName) { if (home.routeName != null) { mapFirst = true; settingsStore?.setMapFirst(true) } }
        LaunchedEffect(updateChecker) { update = updateChecker?.newerThan(AppInfo.VERSION) }
        BackHandler(enabled = showSettings || showDashOnboarding) {
            if (showDashOnboarding) showDashOnboarding = false else showSettings = false
        }

        if (showDashOnboarding && dashSetup != null) {
            DashOnboarding(
                dash = dashSetup,
                onOptOut = {
                    dashEnabled = false; settingsStore?.setDashEnabled(false); showDashOnboarding = false
                },
                onFinish = {
                    dashEnabled = true; settingsStore?.setDashEnabled(true); showDashOnboarding = false
                },
                onClose = { showDashOnboarding = false },
            )
        } else if (showSettings) {
            SettingsScreen(
                quality = quality,
                onQuality = { quality = it; settingsStore?.setImageQuality(it) },
                maxFps = maxFps,
                onMaxFps = { maxFps = it; settingsStore?.setFrameLimit(it) },
                themeMode = themeMode,
                onThemeMode = { themeMode = it; settingsStore?.setThemeMode(it) },
                dashSupported = dashSetup != null && !profile.requiresUsb,
                dashEnabled = dashEnabled,
                dashResolution = dashResolution,
                onDashResolution = {
                    dashResolution = it
                    settingsStore?.setDashResolution(it)
                },
                mirrorZoomPercent = mirrorZoomPercent,
                onMirrorZoomPercent = {
                    mirrorZoomPercent = MirrorZoom.clamp(it)
                    settingsStore?.setMirrorZoomPercent(mirrorZoomPercent)
                },
                mirrorFocus = mirrorFocus,
                onMirrorFocus = {
                    mirrorFocus = it
                    settingsStore?.setMirrorFocus(it)
                },
                googleMapsOverlaySupported = googleMapsOverlaySupported,
                googleMapsOverlayEnabled = googleMapsOverlayEnabled,
                onGoogleMapsOverlayEnabled = { enabled ->
                    googleMapsOverlayEnabled = enabled
                    settingsStore?.setGoogleMapsOverlayEnabled(enabled)
                    if (enabled) {
                        onOpenNotificationAccess()
                    } else if (screenOffDirectionsEnabled) {
                        screenOffDirectionsEnabled = false
                        settingsStore?.setScreenOffDirectionsEnabled(false)
                    }
                },
                screenOffDirectionsEnabled = screenOffDirectionsEnabled,
                onScreenOffDirectionsEnabled = { enabled ->
                    screenOffDirectionsEnabled = enabled
                    settingsStore?.setScreenOffDirectionsEnabled(enabled)
                    if (enabled) {
                        googleMapsOverlayEnabled = true
                        onOpenNotificationAccess()
                    }
                },
                onOpenNotificationAccess = onOpenNotificationAccess,
                onOpenPermissions = home.onOpenPermissions,
                onExportDiagnosticLog = onExportDiagnosticLog,
                onSetUpDash = { showDashOnboarding = true },
                onDisableDash = { dashEnabled = false; settingsStore?.setDashEnabled(false) },
                bikeName = profile.displayName,
                onChangeBike = { showSettings = false; changingBike = true; selectedBikeId = null },
                update = update,
                onBack = { showSettings = false },
            )
        } else {
            HomeScreen(
                state = state,
                update = update,
                extras = home,
                dedicated = dashEnabled && !profile.requiresUsb,
                mapFirst = mapFirst,
                onMapFirst = { mapFirst = it; settingsStore?.setMapFirst(it) },
                onOpenSettings = { showSettings = true },
                onStart = {
                    controller.start(
                        MirrorSettings(
                            quality = quality,
                            maxFps = maxFps,
                            dashResolution = dashResolution,
                            zoomPercent = mirrorZoomPercent,
                            focus = mirrorFocus,
                        ),
                    )
                },
                onMapOnly = if (profile.requiresUsb || dashEnabled || home.onOpenRoutePlanner == null) null else ({
                    controller.start(MirrorSettings(quality = quality, maxFps = maxFps, mapOnly = true))
                }),
                onStop = controller::stop,
            )
        }

        if (showDisclaimer) {
            ExperimentalDialog(onDismiss = { showDisclaimer = false; settingsStore?.setNoticeAccepted() })
        } else if (update != null && !updateDismissed) {
            UpdateDialog(
                update = update!!,
                onUpdate = { uriHandler.openUri(update!!.url); updateDismissed = true },
                onDismiss = { updateDismissed = true },
            )
        }
    }
}
