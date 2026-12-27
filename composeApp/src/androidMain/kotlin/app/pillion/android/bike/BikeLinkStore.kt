package app.pillion.android.bike

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.pillion.core.bike.PairingCode

/** The saved code and choices of the native bike link. Kept on this phone only and never logged. */
internal class BikeLinkStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("bike.link", Context.MODE_PRIVATE)

    var code: PairingCode?
        get() = PairingCode(prefs.getString("id", "").orEmpty(), prefs.getString("passkey", "").orEmpty()).takeIf { it.valid }
        set(value) = prefs.edit().putString("id", value?.ccuId).putString("passkey", value?.passkey).putBoolean("fromBike", false).apply()

    /** The bike sent the code itself; the rider never has to see or type it. */
    val fromBike get() = prefs.getBoolean("fromBike", false) && code != null

    fun saveFromBike(value: PairingCode) {
        code = value
        prefs.edit().putBoolean("fromBike", true).apply()
    }

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) = prefs.edit().putBoolean("enabled", value).apply()

    /** The bike already paired in Android's Bluetooth settings, if any and if it may be read. */
    @SuppressLint("MissingPermission")
    fun pairedBike(): BluetoothDevice? {
        if (missing(context).contains(Manifest.permission.BLUETOOTH_CONNECT)) return null
        return runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
                ?.filter { PairingCode.isBikeName(it.name) }?.maxByOrNull { it.name.length }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun pairedBikeName(): String? = runCatching { pairedBike()?.name }.getOrNull()

    fun pairedBikeId(): String? = PairingCode.idFromDeviceName(pairedBikeName())

    companion object {
        /** Finding the bike is a Bluetooth scan; before Android 12 that counted as location. */
        fun missing(context: Context): List<String> =
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION))
                .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }
}
