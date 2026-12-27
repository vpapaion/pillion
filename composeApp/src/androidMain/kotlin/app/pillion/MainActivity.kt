package app.pillion

import app.pillion.core.tr
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.pillion.android.Access
import app.pillion.android.AndroidMirrorController
import app.pillion.android.AndroidSettingsStore
import app.pillion.android.AppPermissions
import app.pillion.android.CaptureService
import app.pillion.android.DiagnosticLog
import app.pillion.android.GitHubUpdateChecker
import app.pillion.android.SdlMirrorController
import app.pillion.android.sdl.ProjectionHolder
import app.pillion.android.sdl.SdlService
import app.pillion.core.AppInfo
import app.pillion.core.MirrorController
import app.pillion.core.MirrorSettings
import app.pillion.core.headunit.HeadUnitProfile
import app.pillion.core.headunit.registerBuiltInHeadUnits
import app.pillion.ui.App

/**
 * Owns the Android framework plumbing for a session: runtime permissions, the MediaProjection consent
 * dialog, and starting/stopping the right foreground service for the selected head unit — the NaviLite
 * [CaptureService] (Bluetooth) or the [SdlService] (USB). The Compose UI only sees [MirrorController].
 */
class MainActivity : ComponentActivity() {

    private var pendingSettings = MirrorSettings()
    private var pendingSdl = false // whether the in-flight projection grant is for the SDL/USB path
    private val settingsStore by lazy { AndroidSettingsStore(applicationContext) }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            if (pendingSdl) {
                // SDL path: hand the capture grant to the SDL stack; the session connects on USB attach
                // (or now, if the bike is already plugged in) and mirrors once the dash activates us.
                ProjectionHolder.resultCode = result.resultCode
                ProjectionHolder.resultData = data
                ProjectionHolder.projection = null
                startSdlService()
            } else {
                CaptureService.resultCode = result.resultCode
                CaptureService.resultData = data
                val intent = Intent(this, CaptureService::class.java)
                    .putExtra(CaptureService.EXTRA_QUALITY, pendingSettings.quality)
                    .putExtra(CaptureService.EXTRA_MAX_FPS, pendingSettings.maxFps)
                    .putExtra(CaptureService.EXTRA_DASH_ENABLED, false)
                    .putExtra(
                        CaptureService.EXTRA_SCREEN_OFF_DIRECTIONS_ENABLED,
                        settingsStore.screenOffDirectionsEnabled(),
                    )
                    .putExtra(CaptureService.EXTRA_DASH_WIDTH, pendingSettings.dashResolution.width)
                    .putExtra(CaptureService.EXTRA_DASH_HEIGHT, pendingSettings.dashResolution.height)
                    .putExtra(CaptureService.EXTRA_MIRROR_ZOOM, pendingSettings.zoomPercent)
                    .putExtra(CaptureService.EXTRA_MIRROR_FOCUS, pendingSettings.focus.name)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
                else startService(intent)
            }
        }
    }

    /** What still needs doing in Android's settings; re-read whenever the rider comes back. */
    private val setup = mutableStateOf<List<app.pillion.ui.SetupItem>>(emptyList())

    private val routeName = mutableStateOf<String?>(null)

    private fun missingSetup(): List<app.pillion.ui.SetupItem> {
        val missing = AppPermissions.missing(this)
        if (missing.isEmpty()) return emptyList()
        return listOf(app.pillion.ui.SetupItem(
            tr("Permissions missing: ${missing.size}", "Λείπουν άδειες: ${missing.size}"),
            missing.joinToString(" · ") { it.title }) { AppPermissions.open(this) })
    }

    /** Opening Pillion is what riders try first when the app is gone from the dash, so make it work. */
    override fun onResume() {
        super.onResume()
        setup.value = missingSetup()
        app.pillion.android.nav.RouteNavigationState.restore(applicationContext)
        routeName.value = when (val route = app.pillion.android.nav.RouteNavigationState.status) {
            is app.pillion.android.nav.RouteNavigationState.Status.Active -> route.route.destinationName
            is app.pillion.android.nav.RouteNavigationState.Status.Calculating -> route.destinationName
            else -> null
        }
        app.pillion.android.bike.BikeLinkService.startIfEnabled(this)
        if (CaptureService.captureLost.value && CaptureService.claimPrompt()) resumeCapture()
    }

    private fun resumeCapture() {
        startActivity(Intent(this, app.pillion.android.ProjectionResumeActivity::class.java))
    }

    private var dashSetup: app.pillion.android.AndroidDashSetup? = null

    override fun onDestroy() {
        dashSetup?.close()
        super.onDestroy()
    }

    private val setupPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) app.pillion.android.AdbPairingCoordinator.start(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticLog.attach(applicationContext)
        registerBuiltInHeadUnits()
        if (savedInstanceState == null && !settingsStore.permissionsSeen() && AppPermissions.missing(this).isNotEmpty()) AppPermissions.open(this)
        val updateChecker = GitHubUpdateChecker(AppInfo.REPO)
        val dash = if (Build.VERSION.SDK_INT >= 30) app.pillion.android.AndroidDashSetup(this) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) setupPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else null
        dashSetup = dash
        setContent {
            val captureLost by CaptureService.captureLost.collectAsState()
            val bikeLink by app.pillion.android.bike.BikeLinkService.state.collectAsState()
            App(
                controllerFor = ::controllerFor,
                updateChecker = updateChecker,
                settingsStore = settingsStore,
                dashSetup = dash,
                googleMapsOverlaySupported = true,
                onOpenNotificationAccess = ::openNotificationAccessSettings,
                onExportDiagnosticLog = { DiagnosticLog.share(this) },
                home = app.pillion.ui.HomeExtras(
                    setup = setup.value,
                    onOpenPermissions = { AppPermissions.open(this) },
                    bikeLink = bikeLink,
                    onOpenBikeLink = { startActivity(Intent(this, app.pillion.android.bike.BikeLinkActivity::class.java)) },
                    onOpenPhone = { startActivity(Intent(this, app.pillion.android.PhoneActivity::class.java)) },
                    onOpenRoutePlanner = { startActivity(Intent(this, app.pillion.android.nav.RoutePlannerActivity::class.java)) },
                    routeName = routeName.value,
                    onResumeCapture = if (captureLost) ::resumeCapture else null,
                ),
            )
        }
    }

    /** Resolve the [MirrorController] for the selected head unit (DIP — the UI doesn't know which). */
    private fun controllerFor(profile: HeadUnitProfile): MirrorController =
        if (profile.requiresUsb) {
            SdlMirrorController(
                onStart = { settings -> pendingSdl = true; startMirroring(settings) },
                onStop = ::stopSdl,
            )
        } else {
            AndroidMirrorController(
                onStart = { settings -> pendingSdl = false; startMirroring(settings) },
                onStop = ::stopMirroring,
            )
        }

    private fun startMirroring(settings: MirrorSettings) {
        pendingSettings = settings
        // Everything is asked for in one place; here only what this start cannot do without is checked.
        val needed = if (!pendingSdl && settings.mapOnly) listOf(Access.BLUETOOTH, Access.LOCATION) else listOf(Access.BLUETOOTH)
        if (needed.any { it in AppPermissions.missing(this) }) AppPermissions.open(this) else launchSession()
    }

    private fun launchSession() {
        if (!pendingSdl && pendingSettings.mapOnly) {
            val service = Intent(this, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_MAP_ONLY, true)
                .putExtra(CaptureService.EXTRA_QUALITY, pendingSettings.quality)
                .putExtra(CaptureService.EXTRA_MAX_FPS, pendingSettings.maxFps)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service)
            else startService(service)
            return
        }
        if (!pendingSdl && settingsStore.dashEnabled()) {
            val service = Intent(this, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_DASH_ENABLED, true)
                .putExtra(CaptureService.EXTRA_DASH_WIDTH, pendingSettings.dashResolution.width)
                .putExtra(CaptureService.EXTRA_DASH_HEIGHT, pendingSettings.dashResolution.height)
                .putExtra(CaptureService.EXTRA_QUALITY, pendingSettings.quality)
                .putExtra(CaptureService.EXTRA_MAX_FPS, pendingSettings.maxFps)
                .putExtra(CaptureService.EXTRA_MIRROR_ZOOM, pendingSettings.zoomPercent)
                .putExtra(CaptureService.EXTRA_MIRROR_FOCUS, pendingSettings.focus.name)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service)
            else startService(service)
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun stopMirroring() {
        startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
    }

    private fun startSdlService() {
        val intent = Intent(this, SdlService::class.java)
            .putExtra(SdlService.EXTRA_APP_ID, SdlService.APP_ID_GARMIN)
            .putExtra(SdlService.EXTRA_MIRROR, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
    }

    private fun stopSdl() {
        // ACTION_STOP (not stopService) so the service latches "user stopped" and the receiver won't
        // auto-revive it while the USB cable is still connected.
        startService(Intent(this, SdlService::class.java).setAction(SdlService.ACTION_STOP))
    }

    /** Features that read notifications lead to the permissions page only while that access is missing. */
    private fun openNotificationAccessSettings() {
        if (!AppPermissions.granted(this, Access.LISTENER)) AppPermissions.open(this)
    }
}
