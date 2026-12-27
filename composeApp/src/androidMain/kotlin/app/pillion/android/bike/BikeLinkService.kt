package app.pillion.android.bike

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import app.pillion.android.DiagnosticLog
import app.pillion.android.PhoneCenter
import app.pillion.android.PhoneItem
import app.pillion.core.AlertKind
import app.pillion.core.Language
import app.pillion.core.bike.BikeEvent
import app.pillion.core.bike.BikeLinkState
import app.pillion.core.bike.BikeTime
import app.pillion.core.bike.CallButton
import app.pillion.core.bike.PairingCode
import app.pillion.core.bike.PhoneState
import app.pillion.core.bike.YccuPackets
import app.pillion.core.tr
import java.util.Calendar
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the phone connected to the bike's native call, message, music and weather screens. Separate
 * from mirroring: either works without the other, and it needs no screen, so it survives locking.
 */
class BikeLinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var phone: PhoneBridge
    private lateinit var store: BikeLinkStore
    private var running = false
    private var requestId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        store = BikeLinkStore(this)
        val foreground = runCatching { goForeground() }
        if (intent?.action == ACTION_STOP) {
            store.enabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        val code = store.code
        if (foreground.isFailure || BikeLinkStore.missing(this).isNotEmpty()) {
            foreground.exceptionOrNull()?.let { DiagnosticLog.w(TAG, "bike link: cannot start", it) }
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            phone = PhoneBridge(this)
            PhoneCenter.initialize(this)
            scope.launch { stayConnected(code) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (!_state.value.failed) _state.value = BikeLinkState.OFF
        super.onDestroy()
    }

    private suspend fun stayConnected(code: PairingCode?) {
        var lastSeen = SystemClock.elapsedRealtime()
        var silent = 0
        while (scope.isActive) {
            if (!bluetoothOn()) {
                show(BikeLinkState.BLUETOOTH_OFF)
                delay(5_000)
                continue
            }
            show(BikeLinkState.SEARCHING)
            val bike = findBike(code?.ccuId)
            if (bike != null) {
                if (!pair(bike)) return giveUp(BikeLinkState.NOT_PAIRED)
                show(BikeLinkState.CONNECTING)
                val gatt = BikeGatt(this, bike)
                try {
                    gatt.open()
                    session(gatt, code)
                    silent = 0
                } catch (e: WrongCodeException) {
                    return giveUp(BikeLinkState.WRONG_CODE)
                } catch (e: UnsupportedBikeException) {
                    return giveUp(BikeLinkState.UNSUPPORTED)
                } catch (e: NoAnswerException) {
                    // Once can be a bad moment (the bike still starting up); twice is an answer.
                    if (++silent >= 2) return giveUp(BikeLinkState.CODE_NEEDED)
                } catch (e: CancellationException) {
                    if (e !is TimeoutCancellationException) throw e
                    DiagnosticLog.w(TAG, "bike link: timed out")
                } catch (e: Exception) {
                    DiagnosticLog.w(TAG, "bike link: ${e.message}")
                } finally {
                    gatt.close()
                }
                lastSeen = SystemClock.elapsedRealtime()
            }
            val away = SystemClock.elapsedRealtime() - lastSeen
            if (away > GIVE_UP_MS) {
                DiagnosticLog.d(TAG, "bike link: bike not seen for a while; stopping to save battery")
                stopSelf()
                return
            }
            show(BikeLinkState.SEARCHING)
            delay(if (away < 5 * 60_000L) 3_000L else 25_000L)
        }
    }

    /** Ends the attempt with a reason: repeating it would only be refused, or ask the rider, again. */
    private fun giveUp(reason: BikeLinkState) {
        DiagnosticLog.w(TAG, "bike link: stopped ($reason)")
        show(reason)
        store.enabled = false
        stopSelf()
    }

    /** Uses the existing pairing; otherwise Android and the bike both show a number to confirm. */
    @SuppressLint("MissingPermission")
    private suspend fun pair(bike: BluetoothDevice): Boolean {
        if (bike.bondState == BluetoothDevice.BOND_BONDED) return true
        DiagnosticLog.d(TAG, "bike link: not paired over this address yet; asking")
        show(BikeLinkState.PAIRING)
        if (bike.bondState == BluetoothDevice.BOND_NONE && !bike.createBond()) return false
        return withTimeoutOrNull(PAIRING_MS) {
            delay(1_500)
            while (bike.bondState == BluetoothDevice.BOND_BONDING) delay(500)
            bike.bondState == BluetoothDevice.BOND_BONDED
        } ?: false
    }

    private fun bluetoothOn() = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    private suspend fun findBike(ccuId: String?): BluetoothDevice? {
        val paired = store.pairedBike()
        val pairedName = store.pairedBikeName()
        val scanner = getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return null
        var callback: ScanCallback? = null
        val seen = try {
            withTimeoutOrNull(SCAN_MS) {
                suspendCancellableCoroutine<BluetoothDevice?> { found ->
                    val listener = object : ScanCallback() {
                        override fun onScanResult(type: Int, result: ScanResult) {
                            val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                            // With a paired bike or a known ID, a stranger's bike alongside never matches.
                            val match = when {
                                paired != null && result.device.address == paired.address -> true
                                ccuId != null -> PairingCode.idFromDeviceName(name) == ccuId
                                pairedName != null -> name == pairedName
                                else -> false
                            }
                            if (match && found.isActive) found.resume(result.device)
                        }

                        override fun onScanFailed(errorCode: Int) {
                            DiagnosticLog.w(TAG, "bike link: scan failed ($errorCode)")
                            if (found.isActive) found.resume(null)
                        }
                    }
                    callback = listener
                    scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(), listener)
                }
            }
        } catch (e: SecurityException) {
            null
        } finally {
            callback?.let { runCatching { scanner.stopScan(it) } }
        }
        DiagnosticLog.d(TAG, "bike link: scan ${if (seen != null) "found the bike" else "found nothing"}, paired=${paired != null}")
        // A bike that is already paired may not announce itself; try its known address directly.
        return seen ?: paired
    }

    private class WrongCodeException : Exception()
    private class NoAnswerException : Exception()

    /** Runs until the connection drops. */
    private suspend fun session(gatt: BikeGatt, code: PairingCode?) = coroutineScope {
        val accepted = CompletableDeferred<Boolean>()
        val listening = launch {
            try {
                val logged = HashSet<Int>()
                for (data in gatt.incoming) {
                    val command = YccuPackets.command(data)
                    if (logged.add(command)) DiagnosticLog.d(TAG, "bike link: received 0x${command.toString(16)} (${data.size} bytes)")
                    val event = YccuPackets.parse(data) ?: continue
                    // Without a code, the bike asking this phone for something is the sign it was accepted.
                    if (code == null) accepted.complete(true)
                    if (event is BikeEvent.Authenticated) accepted.complete(event.accepted)
                    else launch { attempt { answer(gatt, event) } }
                }
            } finally {
                accepted.completeExceptionally(java.io.IOException("connection ended"))
            }
        }
        if (code != null) {
            gatt.sendLong(YccuPackets.authenticate(code.ccuId, code.passkey))
            if (!withTimeout(8_000) { accepted.await() }) throw WrongCodeException()
            gatt.send(YccuPackets.identify(nextId()))
        } else {
            val answered = try {
                gatt.send(YccuPackets.identify(nextId()))
                withTimeoutOrNull(ANSWER_MS) { accepted.await() }
            } catch (e: java.io.IOException) {
                DiagnosticLog.w(TAG, "bike link: closed before answering: ${e.message}")
                null
            }
            if (answered != true) throw NoAnswerException()
        }
        show(BikeLinkState.CONNECTED)
        DiagnosticLog.d(TAG, "bike link: connected")
        val feeding = launch { feed(gatt) }
        listening.join() // ends when the connection does
        feeding.cancel()
        DiagnosticLog.d(TAG, "bike link: disconnected")
    }

    /** One refused message must not end the connection; a dead link closes [BikeGatt.incoming] anyway. */
    private suspend fun attempt(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            DiagnosticLog.w(TAG, "bike link: message timed out")
        } catch (e: Exception) {
            DiagnosticLog.w(TAG, "bike link: message failed: ${e.message}")
        }
    }

    private suspend fun answer(gatt: BikeGatt, event: BikeEvent) {
        when (event) {
            is BikeEvent.Authenticated -> Unit
            BikeEvent.LanguageWanted -> gatt.send(YccuPackets.language(nextId(), Language.greek))
            BikeEvent.ClockWanted -> {
                val now = System.currentTimeMillis()
                gatt.send(YccuPackets.clock(nextId(), (now + TimeZone.getDefault().getOffset(now)) / 1000))
            }
            BikeEvent.WeatherWanted -> phone.forecast().forEachIndexed { slot, weather ->
                gatt.send(YccuPackets.weather(nextId(), slot, weather))
            }
            BikeEvent.HeadsetWanted -> gatt.send(YccuPackets.headset(true))
            BikeEvent.SignalWanted -> gatt.send(YccuPackets.signal(phone.signalBars()))
            BikeEvent.VolumeControlWanted -> {
                gatt.send(YccuPackets.volumeControllable())
                gatt.send(YccuPackets.volume(phone.volume(media = true), media = true))
            }
            is BikeEvent.Ping -> gatt.send(YccuPackets.pong(event.requestId))
            is BikeEvent.Media -> phone.press(event.button)
            is BikeEvent.Call -> if (!phone.press(event.button)) {
                DiagnosticLog.w(TAG, "bike link: ${event.button} not possible (no permission or no call)")
            } else if (event.button == CallButton.REJECT) rejected = true
            is BikeEvent.Volume -> {
                phone.changeVolume(event.up, event.media)
                gatt.send(YccuPackets.volume(phone.volume(event.media), event.media))
            }
            is BikeEvent.NotificationDismissed -> gatt.send(YccuPackets.removeNotification(nextId(), event.id))
        }
    }

    @Volatile private var rejected = false

    /** Sends whatever changed on the phone, checking twice a second. */
    private suspend fun feed(gatt: BikeGatt) {
        val since = SystemClock.elapsedRealtime()
        val shown = HashMap<String, Pair<Int, PhoneItem>>()
        var nextNotification = 1
        var sentState: PhoneState? = null
        var sentTrack: String? = null
        var trackSentAt = 0L
        var phase = CallPhase.IDLE
        var caller = ""
        var kinds: Pair<Boolean, Boolean>? = null
        while (true) {
            val options = PhoneCenter.settings.value
            val wanted = options.calls to options.messages
            if (wanted != kinds) {
                kinds = wanted
                attempt { gatt.send(YccuPackets.alertKinds(options.calls, options.messages)) }
            }

            val now = if (options.calls) phone.callPhase() else CallPhase.IDLE
            val name = if (!options.names) "" else
                PhoneCenter.active.value.firstOrNull { it.alert.kind == AlertKind.CALL }?.alert?.title.orEmpty()
            if (now != phase || (now == CallPhase.RINGING && name.isNotEmpty() && name != caller)) {
                val before = phase
                phase = now
                if (name.isNotEmpty()) caller = name
                val label = caller.ifEmpty { tr("Incoming call", "Εισερχόμενη κλήση") }
                when {
                    now == CallPhase.RINGING -> {
                        rejected = false
                        attempt { gatt.sendLong(YccuPackets.call(label, "", missed = false)) }
                    }
                    now == CallPhase.ACTIVE -> attempt { gatt.send(YccuPackets.callActive(true)) }
                    else -> {
                        attempt { gatt.send(YccuPackets.callActive(false)) }
                        if (before == CallPhase.RINGING && !rejected) {
                            attempt { gatt.sendLong(YccuPackets.call(label, "", missed = true)) }
                        }
                        caller = ""
                    }
                }
            }

            val state = phone.state(phase)
            if (state != sentState) {
                sentState = state
                attempt { gatt.send(YccuPackets.phoneState(state)) }
            }

            val track = phone.track()
            val identity = "${track.title}|${track.artist}|${track.album}|${track.playing}|${track.durationSeconds}"
            val time = SystemClock.elapsedRealtime()
            if (identity != sentTrack || (track.playing && time - trackSentAt > MUSIC_REFRESH_MS)) {
                sentTrack = identity
                trackSentAt = time
                attempt { gatt.sendLong(YccuPackets.music(track)) }
            }

            val messages = PhoneCenter.active.value.filter { it.alert.kind == AlertKind.MESSAGE && it.alert.receivedMs >= since }
            for (item in messages) {
                val old = shown[item.key]
                if (old != null && old.second.alert == item.alert && old.second.body == item.body) continue
                val id = old?.first ?: nextNotification++
                shown[item.key] = id to item
                attempt {
                    gatt.send(if (old == null) YccuPackets.addNotification(nextId(), id) else YccuPackets.updateNotification(nextId(), id))
                    gatt.sendLong(YccuPackets.notification(id, clock(),
                        if (options.names && item.alert.title.isNotEmpty()) item.alert.title else tr("New message", "Νέο μήνυμα"),
                        if (options.bodies) item.body else ""))
                }
            }
            val current = messages.mapTo(HashSet()) { it.key }
            for (key in shown.keys - current) {
                val id = shown.remove(key)?.first ?: continue
                attempt { gatt.send(YccuPackets.removeNotification(nextId(), id)) }
            }
            delay(500)
        }
    }

    private fun clock() = Calendar.getInstance().run {
        BikeTime(get(Calendar.YEAR), get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH),
            get(Calendar.HOUR_OF_DAY), get(Calendar.MINUTE), get(Calendar.SECOND))
    }

    @Synchronized private fun nextId(): Int { requestId = requestId % 255 + 1; return requestId }

    private fun show(state: BikeLinkState) {
        if (_state.value == state) return
        _state.value = state
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification()) }
    }

    private fun goForeground() {
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(NOTIFICATION_ID, notification())
    }

    @Suppress("DEPRECATION")
    private fun notification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, tr("Bike link", "Σύνδεση με τη μηχανή"), NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, CHANNEL)
        } else Notification.Builder(this)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return builder
            .setContentTitle(tr("Calls, messages and music", "Κλήσεις, μηνύματα και μουσική"))
            .setContentText(_state.value.label())
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 20, Intent(this, BikeLinkActivity::class.java), flags))
            .addAction(Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                tr("Disconnect", "Αποσύνδεση"),
                PendingIntent.getService(this, 21, Intent(this, BikeLinkService::class.java).setAction(ACTION_STOP), flags),
            ).build())
            .build()
    }

    companion object {
        private const val TAG = "Pillion"
        private const val CHANNEL = "bike-link"
        private const val NOTIFICATION_ID = 5
        private const val SCAN_MS = 12_000L
        private const val PAIRING_MS = 40_000L
        private const val ANSWER_MS = 12_000L
        private const val GIVE_UP_MS = 30L * 60 * 1000
        private const val MUSIC_REFRESH_MS = 10_000L
        const val ACTION_STOP = "app.pillion.action.BIKE_LINK_STOP"

        private val _state = MutableStateFlow(BikeLinkState.OFF)
        internal val state: StateFlow<BikeLinkState> = _state.asStateFlow()

        /** Starts the link if the rider turned it on; safe to call again. Needs a visible activity. */
        fun startIfEnabled(context: Context) {
            if (!BikeLinkStore(context).enabled || BikeLinkStore.missing(context).isNotEmpty()) return
            val intent = Intent(context, BikeLinkService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            }.onFailure { DiagnosticLog.w(TAG, "bike link: start refused", it) }
        }

        internal fun clearResult() { if (_state.value.failed) _state.value = BikeLinkState.OFF }
    }
}
