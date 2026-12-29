package app.pillion.core.bike

/**
 * Messages of the motorcycle's own phone link (Bluetooth LE), which feeds the bike's native call,
 * message, music and weather screens. Written from the publicly documented byte layouts; it shares no
 * code with other projects. Pure functions, no I/O. Everything is big-endian.
 *
 * Deliberately limited to display and media messages: nothing here reads or writes engine data,
 * ride modes or firmware.
 */
internal object YccuPackets {
    private const val APP_ID = 0x1234
    private const val NAME_BYTES = 64
    private const val NUMBER_BYTES = 12
    private const val BODY_BYTES = 512

    // Long messages, sent through the fragmented transfer.

    fun authenticate(ccuId: String, passkey: String) = message(0x0101) { text(ccuId); text(passkey) }

    fun music(track: MusicTrack) = message(0x0116) {
        shortText(track.artist, NAME_BYTES)
        shortText(track.album, NAME_BYTES)
        shortText(track.title, NAME_BYTES)
        int24(track.durationSeconds)
        byte(if (track.title.isEmpty()) 0xFF else if (track.playing) 2 else 1)
        int16(if (track.playing) 10 else 0) // rate x 10
        int24(track.positionSeconds)
    }

    fun call(name: String, number: String, missed: Boolean) = message(0x0118) {
        shortText(name, NAME_BYTES)
        shortText(number, NUMBER_BYTES)
        byte(if (missed) 1 else 0)
    }

    fun notification(id: Int, time: BikeTime, title: String, body: String): ByteArray {
        val fields = Bytes().apply {
            number(3, id); number(4, 0)
            number(5, time.year); number(6, time.month); number(7, time.day)
            number(8, time.hour); number(9, time.minute); number(10, time.second)
            string(11, title, NAME_BYTES)
            string(13, body, BODY_BYTES)
        }.toByteArray()
        return message(0x012F) { int24(fields.size); raw(fields) }
    }

    // Short messages, written directly.

    fun identify(requestId: Int) = message(0x0002) { byte(requestId); int32(APP_ID) }
    fun language(requestId: Int, greek: Boolean) = message(0x000C) { byte(requestId); byte(if (greek) 8 else 0) }
    fun pong(requestId: Int) = message(0x0136) { byte(requestId) }

    /** [localSeconds]: seconds since 1970 with the time-zone offset already added. */
    fun clock(requestId: Int, localSeconds: Long) = message(0x000A) {
        byte(requestId); int32((localSeconds ushr 32).toInt()); int32(localSeconds.toInt())
    }

    fun addNotification(requestId: Int, id: Int) = message(0x0010) { byte(requestId); int32(id) }
    fun updateNotification(requestId: Int, id: Int) = message(0x0011) { byte(requestId); int32(id) }
    fun removeNotification(requestId: Int, id: Int) = message(0x0012) { byte(requestId); int32(id) }

    /** Which kinds of alert the bike should expect: other, calls, missed calls and "social" messages. */
    fun alertKinds(calls: Boolean, messages: Boolean) = message(0x0128) {
        for (kind in 0 until 12) byte(if (kind == 0 || (calls && kind in 1..2) || (messages && kind == 4)) 1 else 0)
    }

    fun headset(connected: Boolean) = message(0x011C) { byte(if (connected) 1 else 0) }
    fun volumeControllable() = message(0x012A) { byte(1) }
    fun volume(percent: Int, media: Boolean) = message(0x011E) {
        byte(percent.coerceIn(0, 100)); byte(if (media) 1 else 0)
    }
    fun signal(bars: Int) = message(0x0133) { byte(signalValue(bars)) }
    fun callActive(active: Boolean) = message(0x0134) { byte(if (active) 1 else 2) }

    fun phoneState(state: PhoneState) = message(0x013C) {
        byte(state.battery.coerceIn(0, 100) or (if (state.charging) 0x80 else 0))
        byte(state.callVolume.coerceIn(0, 100) or 0x80)
        byte(state.mediaVolume.coerceIn(0, 100) or 0x80)
        // The bike hides its music screen unless a headset is reported, so that bit is always set.
        byte((signalValue(state.signalBars) shl 4) or (state.heat.coerceIn(0, 2) shl 2) or 2 or
            (if (state.inCall) 1 else 0))
    }

    /** 0 normal, 1 warm, 2 hot; also part of [phoneState], but the unit is told separately as well. */
    fun heat(level: Int) = message(0x011A) { byte(level.coerceIn(0, 2)) }

    fun weather(requestId: Int, slot: Int, weather: BikeWeather) = message(0x0005) {
        byte(requestId); byte(slot); byte(weather.type)
        int16(weather.now * 10); int16(weather.high * 10); int16(weather.low * 10)
        byte(weather.rainPercent.coerceIn(0, 100) / 5)
    }

    private fun signalValue(bars: Int) = bars.coerceIn(0, 4) + 1

    /** Command number of any message, for the diagnostic log. */
    fun command(data: ByteArray): Int = if (data.size < 2) -1 else ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)

    /** Messages from the bike; null for anything this app has no use for. */
    fun parse(data: ByteArray): BikeEvent? {
        if (data.size < 2) return null
        val argument = if (data.size > 2) data[2].toInt() and 0xFF else 0
        return when (command(data)) {
            0x0102 -> BikeEvent.Authenticated(argument == 1)
            0x000B -> BikeEvent.LanguageWanted
            0x0009 -> BikeEvent.ClockWanted
            0x0003 -> BikeEvent.WeatherWanted
            0x0135 -> BikeEvent.Ping(argument)
            0x011B -> BikeEvent.HeadsetWanted
            0x0129 -> BikeEvent.VolumeControlWanted
            0x0132 -> BikeEvent.SignalWanted
            0x0013 -> if (data.size != 6) null else BikeEvent.NotificationDismissed(
                (2..5).fold(0) { value, i -> (value shl 8) or (data[i].toInt() and 0xFF) },
            )
            0x0117 -> MediaButton.entries.getOrNull(argument - 1)?.let(BikeEvent::Media)
            0x0119 -> if (data.size < 3) null else CallButton.entries.getOrNull(argument)?.let(BikeEvent::Call)
            0x011D -> when (argument) {
                1 -> BikeEvent.Volume(up = true, media = false)
                2 -> BikeEvent.Volume(up = false, media = false)
                5 -> BikeEvent.Volume(up = true, media = true)
                6 -> BikeEvent.Volume(up = false, media = true)
                else -> null
            }
            else -> null
        }
    }

    private inline fun message(command: Int, body: Bytes.() -> Unit): ByteArray =
        Bytes().apply { int16(command); body() }.toByteArray()

    private class Bytes {
        private val out = ArrayList<Byte>()
        fun byte(value: Int) { out.add(value.toByte()) }
        fun int16(value: Int) { byte(value shr 8); byte(value) }
        fun int24(value: Int) { byte(value shr 16); int16(value) }
        fun int32(value: Int) { int16(value shr 16); int16(value) }
        fun raw(value: ByteArray) { value.forEach(out::add) }
        fun text(value: String) = raw(value.encodeToByteArray())
        fun shortText(value: String, limit: Int) = utf8(value, limit).let { byte(it.size); raw(it) }
        fun number(field: Int, value: Int) { varint(field shl 3); varint(value) }
        fun string(field: Int, value: String, limit: Int) {
            val bytes = utf8(value, limit)
            if (bytes.isEmpty()) return
            varint((field shl 3) or 2); varint(bytes.size); raw(bytes)
        }
        private fun varint(value: Int) {
            var rest = value
            while (rest and 0x7F.inv() != 0) { byte((rest and 0x7F) or 0x80); rest = rest ushr 7 }
            byte(rest)
        }
        fun toByteArray() = out.toByteArray()
    }

    /** Cuts at [limit] bytes without splitting a character (Greek letters take two bytes each). */
    internal fun utf8(value: String, limit: Int): ByteArray {
        val bytes = value.encodeToByteArray()
        if (bytes.size <= limit) return bytes
        var end = limit
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
        return bytes.copyOf(end)
    }
}

internal data class MusicTrack(
    val title: String = "", val artist: String = "", val album: String = "",
    val playing: Boolean = false, val durationSeconds: Int = 0, val positionSeconds: Int = 0,
)

internal data class PhoneState(
    val battery: Int, val charging: Boolean, val callVolume: Int, val mediaVolume: Int,
    /** 0..4 as Android reports it. */ val signalBars: Int,
    /** 0 normal, 1 warm, 2 hot. */ val heat: Int, val inCall: Boolean,
)

internal data class BikeTime(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int)

/** Degrees Celsius. [type] is the bike's own weather symbol number. */
internal data class BikeWeather(val type: Int, val now: Int, val high: Int, val low: Int, val rainPercent: Int) {
    companion object {
        private const val NO_DATA = 0x0D
        val UNKNOWN = BikeWeather(NO_DATA, 0, 0, 0, 0)

        /** Maps the WMO codes used by weather services to the bike's symbols. */
        fun symbol(wmo: Int, day: Boolean): Int = when (wmo) {
            0 -> if (day) 0x00 else 0x17
            1, 2 -> if (day) 0x01 else 0x18
            3 -> 0x14
            45, 48 -> 0x08
            51, 53, 55, 61, 80 -> 0x0E
            63, 81 -> 0x03
            65, 82 -> 0x0F
            56, 57, 66 -> 0x12
            67 -> 0x13
            71, 77, 85 -> 0x10
            73 -> 0x04
            75, 86 -> 0x11
            95 -> if (day) 0x0C else 0x1B
            96, 99 -> 0x0A
            else -> NO_DATA
        }
    }
}

internal enum class MediaButton { NEXT, PREVIOUS, PLAY, PAUSE }
internal enum class CallButton { REJECT, ANSWER, HANG_UP }

internal sealed interface BikeEvent {
    data class Authenticated(val accepted: Boolean) : BikeEvent
    data object LanguageWanted : BikeEvent
    data object ClockWanted : BikeEvent
    data object WeatherWanted : BikeEvent
    data object HeadsetWanted : BikeEvent
    data object VolumeControlWanted : BikeEvent
    data object SignalWanted : BikeEvent
    data class Ping(val requestId: Int) : BikeEvent
    data class Media(val button: MediaButton) : BikeEvent
    data class Call(val button: CallButton) : BikeEvent
    data class Volume(val up: Boolean, val media: Boolean) : BikeEvent
    data class NotificationDismissed(val id: Int) : BikeEvent
}
