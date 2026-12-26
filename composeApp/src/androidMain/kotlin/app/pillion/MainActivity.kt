package app.pillion

import app.pillion.core.tr
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import app.pillion.android.AndroidMirrorController
import app.pillion.android.AndroidSettingsStore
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

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        // GPS location is optional. Denying it must not block the existing Bluetooth mirror and
        // notification-driven turn card; the standalone live map will show a permission hint.
        if (granted.filterKeys {
                it != Manifest.permission.ACCESS_FINE_LOCATION &&
                    it != Manifest.permission.ACCESS_COARSE_LOCATION
            }.values.all { it }) launchSession()
    }

    /** One permission: the black screen, and opening the share dialog by itself after unlock. */
    private val needsOverlay = mutableStateOf(false)

    /** Opening Pillion is what riders try first when the app is gone from the dash, so make it work. */
    override fun onResume() {
        super.onResume()
        needsOverlay.value = app.pillion.android.PocketScreen.supported() && !app.pillion.android.PocketScreen.allowed(this)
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
        val updateChecker = GitHubUpdateChecker(AppInfo.REPO)
        val dash = if (Build.VERSION.SDK_INT >= 30) app.pillion.android.AndroidDashSetup(this) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) setupPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else null
        dashSetup = dash
        setContent {
            val captureLost by CaptureService.captureLost.collectAsState()
            App(
                controllerFor = ::controllerFor,
                updateChecker = updateChecker,
                settingsStore = settingsStore,
                dashSetup = dash,
                googleMapsOverlaySupported = true,
                onOpenNotificationAccess = ::openNotificationAccessSettings,
                onExportDiagnosticLog = ::exportDiagnosticLog,
                onOpenPhone = { startActivity(Intent(this, app.pillion.android.PhoneActivity::class.java)) },
                onResumeCapture = if (captureLost) ::resumeCapture else null,
                onBlackScreen = if (needsOverlay.value) ({
                    startActivity(Intent(this, app.pillion.android.PocketActivity::class.java))
                }) else null,
                onOpenRoutePlanner = {
                    startActivity(Intent(this, app.pillion.android.nav.RoutePlannerActivity::class.java))
                },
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
        val missing = requiredPermissions().filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) launchSession() else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun launchSession() {
        if (!pendingSdl && pendingSettings.mapOnly) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                android.widget.Toast.makeText(this, tr("Allow location for the GPS map.",
                    "Για τον χάρτη GPS χρειάζεται άδεια τοποθεσίας."), android.widget.Toast.LENGTH_LONG).show()
                return
            }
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

    private fun requiredPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        if (!pendingSdl && (pendingSettings.mapOnly || (!settingsStore.dashEnabled() && settingsStore.screenOffDirectionsEnabled()))) {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun openNotificationAccessSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.onFailure {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    /**
     * Shares the on-device diagnostic log via the normal Android share sheet, for real-bike bug
     * reports where a computer/adb isn't practical (see [DiagnosticLog]).
     */
    private fun exportDiagnosticLog() {
        runCatching {
            val file = DiagnosticLog.logFile(this)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, tr("Pillion diagnostic log (${AppInfo.VERSION})", "Διαγνωστικά Pillion (${AppInfo.VERSION})"))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, tr("Share Pillion diagnostic log", "Κοινοποίηση διαγνωστικών Pillion")))
        }
    }
}
