package app.pillion.android.bike

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import app.pillion.android.DiagnosticLog
import app.pillion.core.bike.BikePort
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The bike is reachable but does not offer the known phone service. */
internal class UnsupportedBikeException : IOException("phone service not found")

/**
 * One Bluetooth LE connection to the bike's control unit. Android allows a single GATT operation at a
 * time, so every operation goes through [operation] and suspends until its callback arrives.
 */
@SuppressLint("MissingPermission") // BikeLinkService checks before connecting
@Suppress("DEPRECATION") // the replacements exist only from Android 13
internal class BikeGatt(private val context: Context, private val device: BluetoothDevice) : BluetoothGattCallback(), BikePort {
    /** Messages from the bike. Closed when the connection ends. */
    val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    private val transferStatus = Channel<ByteArray>(Channel.UNLIMITED)
    private val operations = Mutex()
    private val transfers = Mutex()
    @Volatile private var pending: CompletableDeferred<ByteArray>? = null
    @Volatile private var connected: CompletableDeferred<Unit>? = null
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var closed = false
    @Volatile private var mtu = DEFAULT_MTU
    private var transferId = 0

    suspend fun open() {
        val ready = CompletableDeferred<Unit>()
        connected = ready
        gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("connectGatt refused")
        withTimeout(CONNECT_TIMEOUT_MS) { ready.await() }
        // A refused MTU is fine: the link keeps the default and longer messages use more fragments.
        runCatching { operation("mtu") { requestMtu(WANTED_MTU) } }
        operation("services", SERVICES_TIMEOUT_MS) { discoverServices() }
        // Layout only, no contents: this is what tells an unknown model apart in a rider's log.
        gatt?.services?.forEach { service ->
            DiagnosticLog.d(TAG, "bike link: service ${service.uuid} with ${service.characteristics.size} characteristics")
        }
        if (gatt?.getService(SERVICE) == null) throw UnsupportedBikeException()
        listOf(MAIN, TRANSFER_STATUS).forEach { subscribe(it, required = true) }
        listOf(REPLY_FAST, REPLY_LARGE, REPLY_V2, SETTINGS, REPLY_V3).forEach { subscribe(it, required = false) }
        DiagnosticLog.d(TAG, "bike link: channels ready, mtu=$mtu")
    }

    /** Short message in one write. */
    override suspend fun send(message: ByteArray) = write(WRITE, message)

    /** Long message: announce its size, send the pieces, wait for the bike to confirm the end. */
    override suspend fun sendLong(message: ByteArray): Unit = transfers.withLock {
        transferId = transferId % 255 + 1
        val id = transferId.toByte()
        var busy = true
        for (attempt in 0 until 10) {
            busy = read(TRANSFER_STATUS).firstOrNull()?.toInt() != 0
            if (!busy) break
            delay(150)
        }
        if (busy) throw IOException("bike is busy with another transfer")
        while (transferStatus.tryReceive().isSuccess) Unit // leftovers from an earlier transfer

        write(TRANSFER_CONTROL, byteArrayOf(id) + int24(message.size))
        if (!awaitTransfer { it.size >= 2 && it[0].toInt() == 1 && it[1] == id }) DiagnosticLog.w(TAG, "bike link: transfer start not confirmed")
        val piece = minOf(mtu - 3, MAX_WRITE) - 4
        var offset = 0
        while (offset < message.size) {
            val end = minOf(offset + piece, message.size)
            write(TRANSFER_DATA, byteArrayOf(id) + int24(offset) + message.copyOfRange(offset, end))
            offset = end
        }
        if (!awaitTransfer { it.isNotEmpty() && it[0].toInt() == 0 }) DiagnosticLog.w(TAG, "bike link: transfer end not confirmed")
    }

    fun close() {
        if (closed) return
        closed = true
        val reason = IOException("bike link closed")
        connected?.completeExceptionally(reason)
        pending?.completeExceptionally(reason)
        incoming.close()
        transferStatus.close()
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null
    }

    /** False when the confirmation never came; the message may still have arrived. */
    private suspend fun awaitTransfer(done: (ByteArray) -> Boolean): Boolean = withTimeoutOrNull(OPERATION_TIMEOUT_MS) {
        while (!done(transferStatus.receive())) Unit
        true
    } ?: false

    private fun int24(value: Int) = byteArrayOf((value shr 16).toByte(), (value shr 8).toByte(), value.toByte())

    private fun find(id: UUID): BluetoothGattCharacteristic? = gatt?.getService(SERVICE)?.getCharacteristic(id)

    private suspend fun operation(name: String, timeoutMs: Long = OPERATION_TIMEOUT_MS, start: BluetoothGatt.() -> Boolean): ByteArray = operations.withLock {
        val result = CompletableDeferred<ByteArray>()
        pending = result
        try {
            if (closed || gatt?.start() != true) throw IOException("$name could not start")
            withTimeout(timeoutMs) { result.await() }
        } finally {
            pending = null
        }
    }

    private suspend fun write(id: UUID, value: ByteArray) {
        val target = find(id) ?: throw IOException("missing characteristic")
        operation("write") {
            target.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            target.value = value
            writeCharacteristic(target)
        }
    }

    private suspend fun read(id: UUID): ByteArray {
        val target = find(id) ?: throw IOException("missing characteristic")
        return operation("read") { readCharacteristic(target) }
    }

    private suspend fun subscribe(id: UUID, required: Boolean) {
        val target = find(id)
        val descriptor = target?.getDescriptor(CLIENT_CONFIG)
        if (target == null || descriptor == null) {
            if (required) throw IOException("missing notifications")
            return
        }
        val indicate = target.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0
        val result = runCatching {
            operation("subscribe") {
                descriptor.value = if (indicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                setCharacteristicNotification(target, true) && writeDescriptor(descriptor)
            }
        }
        if (required) result.getOrThrow()
    }

    private fun finish(status: Int, value: ByteArray = ByteArray(0)) {
        val waiting = pending ?: return
        if (status == BluetoothGatt.GATT_SUCCESS) waiting.complete(value)
        else waiting.completeExceptionally(IOException("GATT error $status"))
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        DiagnosticLog.d(TAG, "bike link: LE state=$newState status=$status")
        if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) connected?.complete(Unit)
        else if (newState == BluetoothProfile.STATE_DISCONNECTED) close()
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = finish(status)

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) this.mtu = mtu
        finish(status)
    }

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = finish(status)

    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
        finish(status)

    @Deprecated("Still what Android calls below 13, and through the default method above it")
    override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
        finish(status, characteristic.value?.clone() ?: ByteArray(0))

    @Deprecated("Still what Android calls below 13, and through the default method above it")
    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        val value = characteristic.value?.clone() ?: return
        when (characteristic.uuid) {
            MAIN -> incoming.trySend(value)
            TRANSFER_STATUS -> transferStatus.trySend(value)
        }
    }

    private companion object {
        const val TAG = "Pillion"
        const val DEFAULT_MTU = 23
        const val WANTED_MTU = 183
        const val MAX_WRITE = 180
        const val CONNECT_TIMEOUT_MS = 12_000L
        const val OPERATION_TIMEOUT_MS = 5_000L
        const val SERVICES_TIMEOUT_MS = 10_000L
        val SERVICE: UUID = UUID.fromString("AFA2CDF4-ECCF-46A7-A5EA-9DA428C0157A")
        val WRITE: UUID = UUID.fromString("B606C7F9-E5A1-4E75-B313-2A920054A8EB")
        val MAIN: UUID = UUID.fromString("9C810D26-B605-4306-8C1C-755A1BA3066C")
        val TRANSFER_CONTROL: UUID = UUID.fromString("56851826-A090-4F6A-A5DF-D1776520F74A")
        val TRANSFER_STATUS: UUID = UUID.fromString("75AB2788-87F6-4F61-BA9C-6F85A12600D1")
        val TRANSFER_DATA: UUID = UUID.fromString("E998AEAB-EA8F-4063-83AA-2017C1A44484")
        val SETTINGS: UUID = UUID.fromString("AB8D233A-CC58-4932-B397-A3751911E021")
        val REPLY_FAST: UUID = UUID.fromString("77808451-E42F-4F6B-83ED-3AB44AA3D16A")
        val REPLY_LARGE: UUID = UUID.fromString("347456EE-A588-4DD5-BD98-62BE3672E27A")
        val REPLY_V2: UUID = UUID.fromString("E974B9A1-FA31-43C6-91AE-09931F3F6EF1")
        val REPLY_V3: UUID = UUID.fromString("56DC2D58-CBE1-4BA9-A104-E9B8EB4DA95C")
        val CLIENT_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
