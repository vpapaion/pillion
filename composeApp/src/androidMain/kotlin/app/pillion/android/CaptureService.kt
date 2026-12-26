package app.pillion.android

import app.pillion.core.tr
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.Service
import android.util.Log
import app.pillion.core.DashMargins
import app.pillion.core.DashMarginColor
import app.pillion.core.DashDpi
import kotlinx.coroutines.delay
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import app.pillion.core.DashResolution
import app.pillion.core.MirrorEngine
import app.pillion.core.MirrorFocus
import app.pillion.core.ScreenSource
import app.pillion.core.MirrorState
import app.pillion.core.MirrorZoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service that hosts a mirroring session. MediaProjection requires a running
 * foreground service of type mediaProjection, so the engine lives here for its lifetime.
 * Single responsibility: own the Android service lifecycle and surface the engine's state.
 */
class CaptureService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: MirrorEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var dashEnabled = false
    // Kept so a re-granted screen capture (after Android stops sharing on lock) can be rebuilt.
    private var sessionQuality = 40
    private var sessionZoom = MirrorZoom.DEFAULT_PERCENT
    private var sessionFocus = MirrorFocus.fromName(null)
    private var sessionLocationType = 0
    private var screenOffSource: ScreenOffGoogleMapsScreenSource? = null
    private var dashModeSource: DashModeScreenSource? = null
    private var screenReceiver: BroadcastReceiver? = null
    @Volatile private var dashPromotedAtMs = 0L
    @Volatile private var dashSawLockedKeyguard = false
    @Volatile private var promotionGeneration = 0L
    private var dashTarget: String? = null
    @Volatile private var stopping = false
    private var unlockReceiver: BroadcastReceiver? = null
    private var dimLock: PowerManager.WakeLock? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DiagnosticLog.attach(this)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESUME_PROJECTION) {
            resumeProjection()
            if (engine == null) stopSelf() // the session ended while the dialog was open
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_POCKET) {
            val source = screenOffSource
            if (engine == null) stopSelf()
            else if (source != null && !source.captureLost()) PocketScreen.show(this) { source.showsBlackApp() }
            return START_NOT_STICKY
        }
        if (engine != null) return START_NOT_STICKY
        acquireWakeLock()
        _state.value = MirrorState.Connecting

        val quality = intent?.getIntExtra(EXTRA_QUALITY, 40) ?: 40
        val maxFps = intent?.getIntExtra(EXTRA_MAX_FPS, 15) ?: 15
        val zoomPercent = MirrorZoom.clamp(
            intent?.getIntExtra(EXTRA_MIRROR_ZOOM, MirrorZoom.DEFAULT_PERCENT)
                ?: MirrorZoom.DEFAULT_PERCENT,
        )
        val mirrorFocus = MirrorFocus.fromName(intent?.getStringExtra(EXTRA_MIRROR_FOCUS))
        val dashResolution = dashResolutionFrom(intent)
        dashEnabled = intent?.getBooleanExtra(EXTRA_DASH_ENABLED, false) ?: false
        val screenOffDirectionsEnabled =
            intent?.getBooleanExtra(EXTRA_SCREEN_OFF_DIRECTIONS_ENABLED, false) ?: false
        if (intent?.getBooleanExtra(EXTRA_MAP_ONLY, false) == true) {
            try {
                startForegroundTyped(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } catch (e: RuntimeException) {
                runCatching { startForegroundTyped(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
                fail(tr("Check Bluetooth and location permissions.", "Έλεγξε τις άδειες Bluetooth και τοποθεσίας."))
                return START_NOT_STICKY
            }
            runEngine(ScreenOffGoogleMapsScreenSource(this, null, maxOf(quality, 65)), maxFps, retryInitialConnection = true)
            return START_NOT_STICKY
        }
        if (dashEnabled) {
            MirrorViewportState.initialize(this, zoomPercent, mirrorFocus)
            val component = packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
                ?.component?.flattenToString()
            startDashSession(maxOf(quality, 65), maxFps, dashResolution, component,
                DashDpi.DEFAULT, DashMargins(0, 0), DashMarginColor.Black)
            return START_NOT_STICKY
        }
        startSession(
            quality,
            maxFps,
            zoomPercent,
            mirrorFocus,
            screenOffDirectionsEnabled,
        )
        return START_NOT_STICKY
    }

    // Standard mirror and standalone OSM navigation never start the dash helper.
    private fun startSession(
        quality: Int,
        maxFps: Int,
        zoomPercent: Int,
        mirrorFocus: MirrorFocus,
        screenOffDirectionsEnabled: Boolean,
    ) {
        // A screen-capture grant is single-use. If it's missing or stale (e.g. cleared when the app
        // crashed + restarted), starting a mediaProjection foreground service throws SecurityException
        // — which would HARD-CRASH the app. So validate first, and on a stale grant fall back to a
        // non-projection foreground type + a clean "re-grant" message instead of crashing.
        val data = resultData
        if (resultCode == 0 || data == null) {
            runCatching { startForegroundTyped(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            fail(tr("Screen capture not granted — tap Start again", "Δεν δόθηκε άδεια καταγραφής. Πάτησε ξανά «Έναρξη προβολής».")); return
        }
        // Keep location active across lock on Android 14+: while-in-use location is only legal
        // if the foreground service has location type and was launched from a visible activity.
        // Location remains optional and never blocks the Bluetooth/navigation-only fallback.
        val hasLocation = screenOffDirectionsEnabled &&
            (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
        val locationType = if (hasLocation) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        sessionLocationType = locationType
        sessionQuality = quality
        sessionZoom = zoomPercent
        sessionFocus = mirrorFocus
        val captureStarted = runCatching {
            startForegroundTyped(MIRROR_TYPES or locationType)
        }.recoverCatching { error ->
            if (!hasLocation) throw error
            sessionLocationType = 0
            DiagnosticLog.w(TAG, "location foreground type unavailable; continuing without GPS map", error)
            startForegroundTyped(MIRROR_TYPES)
        }.isSuccess
        if (!captureStarted) {
            DiagnosticLog.e(TAG, "media projection FGS rejected — stale capture grant")
            resultCode = 0; resultData = null
            runCatching { startForegroundTyped(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            fail(tr("Screen capture expired — tap Start again", "Η άδεια καταγραφής έληξε. Πάτησε ξανά «Έναρξη προβολής».")); return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { mpm.getMediaProjection(resultCode, data) }.getOrNull() ?: run {
            fail(tr("screen capture denied", "Δεν επιτράπηκε η καταγραφή οθόνης")); return
        }
        // The grant is single-use; clear it so a later restart can't reuse a dead token (→ crash).
        resultCode = 0; resultData = null
        // Create the mirror display NOW, while the projection token is fresh.
        val mirror = MediaProjectionScreenSource(this, projection, quality, zoomPercent, mirrorFocus)
        runCatching { mirror.start() }

        // Plain mirroring needs the same recovery: it used to freeze on the last picture after a lock.
        val source = ScreenOffGoogleMapsScreenSource(
            context = this,
            initialMirror = mirror,
            quality = maxOf(quality, 65),
            mapWhenLocked = screenOffDirectionsEnabled,
        )
        screenOffSource = source
        source.onMirrorLost = { onCaptureLost() }
        registerUnlockReceiver()
        acquireDimLock()
        runEngine(source, maxFps, retryInitialConnection = true)
    }

    private fun startDashSession(quality: Int, fps: Int, resolution: DashResolution, component: String?, dpi: Int, margins: DashMargins, marginColor: DashMarginColor) {
        try {
            startForegroundTyped(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (t: Throwable) {
            fail(tr("VD foreground service unavailable", "Η υπηρεσία ανεξάρτητης οθόνης δεν είναι διαθέσιμη"))
            return
        }
        if (component.isNullOrBlank()) {
            fail(tr("Install Google Maps or disable Dedicated dash display", "Εγκατάστησε το Google Maps ή απενεργοποίησε την ανεξάρτητη οθόνη"))
            return
        }
        val source = DashStreamScreenSource(this, dpi, margins, marginColor)
        val modeSource = DashModeScreenSource(source)
        dashModeSource = modeSource
        dashTarget = component
        registerDashScreenReceiver()
        runEngine(modeSource, fps, retryInitialConnection = true)
        scope.launch(Dispatchers.IO) {
            runCatching { DashHelper.ensureRunning(this@CaptureService, quality, resolution, preferExisting = true) }
                .onSuccess {
                    if (!stopping && dashEnabled) {
                        DashHelper.startWatchdog(this@CaptureService, quality, resolution)
                        // If Start happens while already locked, no SCREEN_OFF edge will arrive.
                        val power = getSystemService(PowerManager::class.java)
                        if (power?.isInteractive == false && dashPromotedAtMs == 0L) promoteDash("already asleep at Start")
                    }
                }
                .onFailure {
                    if (!stopping) {
                        // Do not end a working Bluetooth session over this: show Pillion's own map.
                        DiagnosticLog.e(TAG, "dash helper unavailable; showing the GPS map instead", it)
                        useMapInsteadOfHelper(modeSource, quality)
                    }
                }
        }
    }


    private fun useMapInsteadOfHelper(target: DashModeScreenSource, quality: Int) = main.post {
        if (stopping) return@post
        // Allowed while Pillion is visible; without it the map still draws, but not with the phone locked.
        runCatching {
            startForegroundTyped(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        }.onFailure { DiagnosticLog.w(TAG, "GPS map fallback: no location while locked", it) }
        target.useFallback(ScreenOffGoogleMapsScreenSource(this, null, quality))
        updateNotification(tr("App-on-dash needs setup again. Showing the GPS map.",
            "Η ανεξάρτητη οθόνη χρειάζεται ξανά ρύθμιση. Εμφανίζεται ο χάρτης GPS."))
    }

    /**
     * v40's phone power/keyguard state machine.  A real POWER press during an
     * active promotion must DEMOTE and wake the system, not power down the VD.
     * The 2.5-second settle guard ignores synthetic screen edges from the helper.
     */
    private fun registerDashScreenReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action ?: return
                scope.launch(Dispatchers.IO) {
                    if (stopping || !dashEnabled) return@launch
                    when (action) {
                        Intent.ACTION_SCREEN_OFF -> {
                            val promoted = dashPromotedAtMs
                            if (promoted == 0L) promoteDash("SCREEN_OFF")
                            else if (System.currentTimeMillis() - promoted >= PROMOTE_GRACE_MS) {
                                demoteDash("POWER during PROMOTE")
                            } else {
                                Log.d(TAG, "dash: ignoring synthetic SCREEN_OFF during settle")
                            }
                        }
                        Intent.ACTION_SCREEN_ON -> {
                            val promoted = dashPromotedAtMs
                            if (promoted != 0L) {
                                val age = System.currentTimeMillis() - promoted
                                if (age >= PROMOTE_GRACE_MS) demoteDash("SCREEN_ON")
                                else {
                                    // Wake generated by the promotion itself. Wait for lock
                                    // state to settle before taking action.
                                    val generation = promotionGeneration
                                    delay(PROMOTE_GRACE_MS - age + 150L)
                                    if (generation == promotionGeneration && dashPromotedAtMs != 0L &&
                                        dashSawLockedKeyguard && !isKeyguardLockedNow()) demoteDash("unlock settled")
                                }
                            }
                        }
                        Intent.ACTION_USER_PRESENT -> demoteDash("USER_PRESENT", force = true)
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU)
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
        screenReceiver = receiver
    }

    private fun isKeyguardLockedNow(): Boolean {
        val manager = getSystemService(KeyguardManager::class.java) ?: return false
        return manager.isKeyguardLocked || manager.isDeviceLocked
    }

    @Synchronized
    private fun promoteDash(reason: String) {
        if (stopping || dashPromotedAtMs != 0L || !dashEnabled) return
        val component = dashTarget ?: return
        val at = System.currentTimeMillis()
        dashPromotedAtMs = at
        val generation = ++promotionGeneration
        dashSawLockedKeyguard = isKeyguardLockedNow()
        dashModeSource?.promote(component)
        scope.launch(Dispatchers.IO) {
            delay(250L)
            if (generation == promotionGeneration && isKeyguardLockedNow()) dashSawLockedKeyguard = true
        }
        scope.launch(Dispatchers.IO) {
            delay(PROMOTE_GRACE_MS + 150L)
            if (generation != promotionGeneration || stopping) return@launch
            val interactive = getSystemService(PowerManager::class.java)?.isInteractive
            if (interactive == false) demoteDash("post-promote sleep recovery")
        }
    }

    @Synchronized
    private fun demoteDash(reason: String, force: Boolean = false) {
        if (stopping || (!force && dashPromotedAtMs == 0L)) return
        dashPromotedAtMs = 0L
        promotionGeneration++
        dashSawLockedKeyguard = false
        dashModeSource?.demote()
    }


    private fun runEngine(screen: ScreenSource, maxFps: Int, retryInitialConnection: Boolean = false) {
        val decorated = TracerScreenSource(this, screen)
        val mirror = MirrorEngine(RfcommByteChannel(), decorated, maxFps,
            retryInitialConnection = retryInitialConnection)
        engine = mirror
        scope.launch {
            mirror.state.collect { state ->
                _state.value = state
                when (state) {
                    is MirrorState.Streaming -> updateNotification(tr("Streaming to the dash", "Μετάδοση στο καντράν"))
                    MirrorState.Connecting -> updateNotification(tr("Connecting to dash…", "Σύνδεση με το καντράν…"))
                    MirrorState.Reconnecting -> updateNotification(tr("Waiting for the bike…", "Αναμονή για τη μηχανή…"))
                    is MirrorState.Error -> { updateNotification(state.message); stopSelf() }
                    else -> {}
                }
            }
        }
        mirror.start(scope)
    }

    private fun dashResolutionFrom(intent: Intent?): DashResolution {
        val width = intent?.getIntExtra(EXTRA_DASH_WIDTH, DashResolution.DEFAULT.width)
            ?: DashResolution.DEFAULT.width
        val height = intent?.getIntExtra(EXTRA_DASH_HEIGHT, DashResolution.DEFAULT.height)
            ?: DashResolution.DEFAULT.height
        return DashResolution.values().firstOrNull { it.width == width && it.height == height }
            ?: DashResolution.DEFAULT
    }

    private fun fail(message: String) {
        _state.value = MirrorState.Error(message)
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        screenOffSource = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        unlockReceiver?.let { runCatching { unregisterReceiver(it) } }
        PocketScreen.hide(this)
        _captureLost.value = false
        runCatching { getSystemService(NotificationManager::class.java).cancel(RESUME_NOTIF_ID) }
        if (dashEnabled) DashHelper.stopWatchdog()
        engine?.stop()
        scope.cancel()
        releaseWakeLock()
        if (_state.value !is MirrorState.Error) _state.value = MirrorState.Idle
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Keep the CPU running so the Bluetooth stream survives screen dimming / Doze during a ride. */
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pillion:mirror").apply {
            setReferenceCounted(false)
            acquire(MAX_SESSION_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        releaseDimLock()
    }

    /**
     * The screen timeout locks the phone, and locking ends the share. Hold the screen on (dimmed)
     * while an app is being shared; the power button still turns it off.
     */
    @Suppress("DEPRECATION") // still honoured, and the only option without a visible window
    private fun acquireDimLock() {
        if (dimLock?.isHeld == true) return
        dimLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "pillion:screen").apply {
                setReferenceCounted(false)
                acquire(MAX_SESSION_MS)
            }
    }

    private fun releaseDimLock() {
        dimLock?.let { if (it.isHeld) it.release() }
        dimLock = null
    }

    /** Follows lock/unlock for mirror sessions, independently of whether frames are being sent. */
    private fun registerUnlockReceiver() {
        if (unlockReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> PocketScreen.hide(this@CaptureService)
                    // Give Android a moment to finish unlocking before asking.
                    Intent.ACTION_USER_PRESENT -> main.postDelayed({
                        if (!stopping && screenOffSource?.captureLost() == true) onCaptureLost()
                    }, 400L)
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
        unlockReceiver = receiver
    }

    /**
     * The share is gone. Asking on the lock screen is useless (Android revokes such a grant and the
     * dialog hides behind the keyguard), so wait for the unlock; it asks again at every unlock until
     * the app is back. Skipped while Pillion's own route is on the dash.
     */
    private fun onCaptureLost() = main.post {
        if (stopping || screenOffSource?.captureLost() != true) return@post
        PocketScreen.hide(this)
        releaseDimLock()
        _captureLost.value = true
        if (isKeyguardLockedNow() || screenOffSource?.showsRoute() == true) return@post
        if (claimPrompt()) promptForScreenCapture()
    }

    /** Foreground with the right service type: mediaProjection for mirror, connectedDevice for dash. */
    private fun startForegroundTyped(type: Int) {
        val notification = buildNotification(tr("Connecting to dash…", "Σύνδεση με το καντράν…"))
        lastNotification = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, type)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    /**
     * Android 15 QPR1+ ends screen sharing when the phone locks, and a capture grant is single-use,
     * so the shared app can't come back on its own. Ask the rider for a new grant right after
     * unlock: open the consent dialog directly when the OS allows it (e.g. Xiaomi "display pop-up
     * windows while running in background"), and always post a heads-up notification as a backup.
     */
    private fun promptForScreenCapture() {
        DiagnosticLog.w(TAG, "screen capture ended by the system (lock) — asking to share again")
        val open = Intent(this, ProjectionResumeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { startActivity(open) }
            .onFailure { DiagnosticLog.d(TAG, "re-grant: direct launch not allowed (${it.javaClass.simpleName})") }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(RESUME_CHANNEL_ID, tr("Resume dash mirroring", "Συνέχιση προβολής στο καντράν"), NotificationManager.IMPORTANCE_HIGH),
            )
            val pending = PendingIntent.getActivity(
                this, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = Notification.Builder(this, RESUME_CHANNEL_ID)
                .setContentTitle(tr("Show your app on the dash again", "Επιστροφή της εφαρμογής στο καντράν"))
                .setContentText(tr("Android stopped screen sharing when the phone locked. Tap to share again.", "Το Android σταμάτησε την κοινή χρήση όταν κλειδώθηκε το κινητό. Πάτησε για συνέχεια."))
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .build()
            runCatching { nm.notify(RESUME_NOTIF_ID, n) }
        }
    }

    /** Attaches a re-granted screen capture to the running session (no Bluetooth reconnect). */
    private fun resumeProjection() {
        val data = resultData
        val source = screenOffSource
        if (resultCode == 0 || data == null || source == null) {
            DiagnosticLog.w(TAG, "re-grant: nothing to resume (grant=${data != null}, session=${source != null})")
            return
        }
        // Android 14+: a new consent must be paired with (re)entering the mediaProjection FGS type.
        val ok = runCatching {
            startForegroundTyped(MIRROR_TYPES or sessionLocationType)
        }.recoverCatching {
            startForegroundTyped(MIRROR_TYPES)
        }.isSuccess
        if (!ok) {
            DiagnosticLog.e(TAG, "re-grant: mediaProjection foreground type rejected")
            resultCode = 0; resultData = null
            return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { mpm.getMediaProjection(resultCode, data) }.getOrNull()
        resultCode = 0; resultData = null
        if (projection == null) {
            DiagnosticLog.e(TAG, "re-grant: getMediaProjection returned null")
            return
        }
        val mirror = MediaProjectionScreenSource(this, projection, sessionQuality, sessionZoom, sessionFocus)
        if (runCatching { mirror.start() }.isFailure) {
            DiagnosticLog.e(TAG, "re-grant: new capture failed to start")
            return
        }
        source.replaceMirror(mirror)
        _captureLost.value = false
        acquireDimLock()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { getSystemService(NotificationManager::class.java).cancel(RESUME_NOTIF_ID) }
        }
        updateNotification(tr("Screen sharing resumed", "Η προβολή συνεχίζεται"))
    }

    private fun buildNotification(text: String): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Pillion", NotificationManager.IMPORTANCE_LOW),
            )
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(tr("Pillion — mirroring to dash", "Pillion — προβολή στο καντράν"))
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .apply {
                    if (screenOffSource != null && PocketScreen.supported() && !_captureLost.value) addAction(action(
                        tr("Black screen", "Μαύρη οθόνη"),
                        PendingIntent.getActivity(this@CaptureService, 8,
                            Intent(this@CaptureService, PocketActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                    ))
                    addAction(action(
                        tr("Stop", "Διακοπή"),
                        PendingIntent.getService(this@CaptureService, 9,
                            Intent(this@CaptureService, CaptureService::class.java).setAction(ACTION_STOP),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                    ))
                }
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle(tr("Pillion — mirroring to dash", "Pillion — προβολή στο καντράν"))
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .build()
        }
    }

    private fun action(title: String, intent: PendingIntent) = Notification.Action.Builder(
        android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_view), title, intent,
    ).build()

    private var lastNotification: Any? = null

    private fun updateNotification(text: String) {
        // Re-posting every second made the notification's buttons hard to hit.
        val content = Triple(text, _captureLost.value, app.pillion.core.Language.greek)
        if (content == lastNotification) return
        lastNotification = content
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
        }
    }

    companion object {
        private const val NOTIF_ID = 1
        private const val RESUME_NOTIF_ID = 2
        private const val RESUME_CHANNEL_ID = "pillion-resume"
        const val ACTION_RESUME_PROJECTION = "app.pillion.action.RESUME_PROJECTION"
        private const val CHANNEL_ID = "pillion"
        private const val TAG = "Pillion"
        private const val MAX_SESSION_MS = 16L * 60 * 60 * 1000 // a long touring day
        private const val PROMOTE_GRACE_MS = 2500L

        const val ACTION_STOP = "app.pillion.action.STOP"
        const val ACTION_POCKET = "app.pillion.action.POCKET"
        /** connectedDevice keeps the Bluetooth session legitimate after the share itself has ended. */
        private const val MIRROR_TYPES = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        private const val PROMPT_GAP_MS = 4_000L
        @Volatile private var lastPromptAt = 0L

        /** One dialog at a time: unlock, the frame loop and opening Pillion can all ask at once. */
        fun claimPrompt(): Boolean = synchronized(this) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastPromptAt != 0L && now - lastPromptAt < PROMPT_GAP_MS) return false
            lastPromptAt = now
            true
        }

        /** Restarts the gap, so returning to Pillion after "Cancel" does not ask straight away. */
        fun promptClosed() { lastPromptAt = android.os.SystemClock.elapsedRealtime() }

        private val _captureLost = MutableStateFlow(false)
        /** The session runs but the shared app is gone until screen sharing is granted again. */
        val captureLost: StateFlow<Boolean> = _captureLost.asStateFlow()
        const val EXTRA_MAP_ONLY = "mapOnly"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_MAX_FPS = "maxFps"
        /** When true, the session switches to the dedicated dash display whenever the phone is locked. */
        const val EXTRA_DASH_ENABLED = "dashEnabled"
        const val EXTRA_DASH_WIDTH = "dashWidth"
        const val EXTRA_DASH_HEIGHT = "dashHeight"
        const val EXTRA_MIRROR_ZOOM = "mirrorZoomPercent"
        const val EXTRA_MIRROR_FOCUS = "mirrorFocus"
        const val EXTRA_SCREEN_OFF_DIRECTIONS_ENABLED = "screenOffDirectionsEnabled"

        // Handed over by the Activity after the user grants screen capture.
        @Volatile var resultCode: Int = 0
        @Volatile var resultData: Intent? = null

        private val _state = MutableStateFlow<MirrorState>(MirrorState.Idle)
        val state: StateFlow<MirrorState> = _state.asStateFlow()
    }
}
