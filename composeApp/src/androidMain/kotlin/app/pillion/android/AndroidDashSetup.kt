package app.pillion.android

import app.pillion.core.tr
import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.pillion.core.DashSetup
import app.pillion.core.DashStage
import app.pillion.core.DashState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel

/**
 * Android [DashSetup]: the one-time pair/connect via the in-app ADB bootstrap ([PillionAdb]). Casting
 * itself is automatic and lives in [CaptureService] (mirror while unlocked, dash while locked), so
 * this only handles getting the shell connection ready. Single responsibility: the setup handshake.
 */
class AndroidDashSetup(
    context: Context,
    private val requestNotificationPermission: () -> Unit = {},
) : DashSetup {
    private val context = context.applicationContext
    private val settings = AndroidSettingsStore(this.context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DashState())
    override val state: StateFlow<DashState> = _state.asStateFlow()
    @Volatile private var helperPrepared = false
    @Volatile private var settingUp = false

    init {
        scope.launch {
            AdbPairingCoordinator.state.collect { state ->
                if (!settingUp) return@collect
                if (state.stage != DashStage.Connected) _state.value = DashState(state.stage, state.message)
                if (state.stage == DashStage.Connected && !helperPrepared) {
                    helperPrepared = true
                    prepareHelper()
                }
            }
        }
    }

    override fun finishSetup() {
        settingUp = false
        AdbPairingCoordinator.stop(context)
    }

    fun close() {
        if (settingUp) finishSetup()
        scope.cancel()
    }

    override fun startPairingAssistant() {
        settingUp = true
        helperPrepared = false
        requestNotificationPermission()
        AdbPairingCoordinator.start(context)
    }

    override fun openWirelessDebuggingSettings() {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    override fun pair(code: String) {
        AdbPairingCoordinator.pairWithDiscoveredEndpoint(context, code)
    }

    override fun pair(host: String, pairingPort: Int, code: String) {
        AdbPairingCoordinator.pairExplicit(context, AdbPairingEndpoint(host, pairingPort), code)
    }

    override fun connect() {
        settingUp = true
        helperPrepared = false
        AdbPairingCoordinator.connect(context)
    }

    private fun prepareHelper() {
        _state.value = DashState(DashStage.Connecting, tr("Preparing dash display for offline rides...", "Προετοιμασία προβολής χωρίς Wi-Fi…"))
        runCatching {
            DashHelper.ensureRunning(context, 65, settings.dashResolution())
        }.onSuccess {
            _state.value = DashState(
                DashStage.Connected,
                tr("Ready. If the helper stops, reconnect on Wi-Fi.", "Έτοιμο. Αν η υπηρεσία σταματήσει, συνδέσου ξανά με Wi-Fi."),
            )
        }.onFailure { t ->
            helperPrepared = false
            _state.value = DashState(
                DashStage.Error,
                t.message ?: tr("Connected, but dash helper could not be prepared.", "Η σύνδεση έγινε, αλλά η υπηρεσία προβολής δεν είναι έτοιμη."),
            )
        }
    }
}
