package app.pillion.android.bike

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import app.pillion.android.DiagnosticLog
import app.pillion.core.bike.HandoffReader
import app.pillion.core.bike.PairingCode
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Waits on classic Bluetooth for the bike to dial in. The bike opens this link by itself, sends its ID and
 * code, and keeps it open; closing it from our side could make it drop the phone, so it stays up.
 */
@SuppressLint("MissingPermission") // BikeLinkService checks before starting
internal class BikeListener(
    private val adapter: BluetoothAdapter,
    private val onListening: (Boolean) -> Unit,
    private val onCall: () -> Unit,
    private val onCode: (PairingCode) -> Unit,
) {
    /** What the bike sent in this run. */
    val code = MutableStateFlow<PairingCode?>(null)
    val rings = Channel<Unit>(Channel.CONFLATED)
    @Volatile var connected = false
        private set
    @Volatile private var closed = false
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var socket: BluetoothSocket? = null

    /** Blocks; run it on an I/O thread. */
    fun run() {
        while (!closed) {
            try {
                val door = adapter.listenUsingRfcommWithServiceRecord("Synodos", SERVICE)
                server = door
                if (closed) { door.close(); return }
                DiagnosticLog.d(TAG, "bike link: listening for the bike")
                onListening(true)
                val link = door.accept()
                socket = link
                runCatching { door.close() }
                server = null
                if (closed) { link.close(); return }
                if (!PairingCode.isBikeName(link.remoteDevice?.name ?: "CCU")) {
                    DiagnosticLog.w(TAG, "bike link: another device dialled in; ignored")
                    link.close()
                    continue
                }
                DiagnosticLog.d(TAG, "bike link: the bike dialled in")
                connected = true
                onCall()
                rings.trySend(Unit)
                read(link)
            } catch (e: Exception) {
                if (!closed) DiagnosticLog.w(TAG, "bike link: classic link ended: ${e.message}")
            } finally {
                connected = false
                runCatching { server?.close() }
                runCatching { socket?.close() }
                server = null
                socket = null
                if (!closed) onListening(false)
            }
            if (!closed) runCatching { Thread.sleep(2_000) } // Bluetooth may be off or restarting
        }
    }

    private fun read(link: BluetoothSocket) {
        val reader = HandoffReader()
        val buffer = ByteArray(1024)
        while (!closed) {
            val count = link.inputStream.read(buffer)
            if (count < 0) return
            for (i in 0 until count) {
                val content = reader.add(buffer[i]) ?: continue
                val received = HandoffReader.pairingCode(content)
                DiagnosticLog.d(TAG, "bike link: classic message of ${content.size} bytes, bike's details=${received != null}")
                if (received != null) {
                    onCode(received)
                    code.value = received
                    rings.trySend(Unit)
                }
            }
        }
    }

    fun close() {
        closed = true
        runCatching { server?.close() }
        runCatching { socket?.close() }
    }

    private companion object {
        const val TAG = "Pillion"
        val SERVICE: UUID = UUID.fromString("00008911-0000-1000-8000-00805F9B34FB")
    }
}
