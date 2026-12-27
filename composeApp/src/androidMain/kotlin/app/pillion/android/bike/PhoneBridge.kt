package app.pillion.android.bike

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import app.pillion.android.GoogleMapsNavigationListenerService
import app.pillion.android.PhoneCenter
import app.pillion.core.AlertKind
import app.pillion.core.bike.BikeWeather
import app.pillion.core.bike.CallButton
import app.pillion.core.bike.MediaButton
import app.pillion.core.bike.MusicTrack
import app.pillion.core.bike.PhoneState
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import org.json.JSONObject

internal enum class CallPhase { IDLE, RINGING, ACTIVE }

/** Reads the phone's state for the bike and carries out what the rider presses on the handlebar. */
internal class PhoneBridge(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var weather: Pair<Long, List<BikeWeather>>? = null

    fun state(phase: CallPhase): PhoneState {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val heat = if (Build.VERSION.SDK_INT < 29) 0 else
            when (context.getSystemService(PowerManager::class.java).currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE, PowerManager.THERMAL_STATUS_LIGHT -> 0
                PowerManager.THERMAL_STATUS_MODERATE -> 1
                else -> 2
            }
        return PhoneState(level * 100 / scale, (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            volume(media = false), volume(media = true), signalBars(), heat, phase == CallPhase.ACTIVE)
    }

    fun signalBars(): Int = if (Build.VERSION.SDK_INT < 28) 4 else
        runCatching { context.getSystemService(TelephonyManager::class.java).signalStrength?.level }.getOrNull() ?: 0

    fun volume(media: Boolean): Int {
        val stream = if (media) AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL
        return audio.getStreamVolume(stream) * 100 / audio.getStreamMaxVolume(stream).coerceAtLeast(1)
    }

    fun changeVolume(up: Boolean, media: Boolean) {
        audio.adjustStreamVolume(if (media) AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
    }

    // Music: needs the same notification access as the Google Maps directions.

    private fun player(): MediaController? = runCatching {
        val sessions = context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessions(ComponentName(context, GoogleMapsNavigationListenerService::class.java))
        sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
    }.getOrNull()

    fun track(): MusicTrack {
        val player = player() ?: return MusicTrack()
        val info = player.metadata ?: return MusicTrack()
        val state = player.playbackState
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val position = (state?.position ?: 0L).coerceAtLeast(0L) + if (!playing || state == null) 0L else
            ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong().coerceAtLeast(0L)
        val duration = info.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        return MusicTrack(
            title = info.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artist = info.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            album = info.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            playing = playing,
            durationSeconds = (duration / 1000).toInt(),
            positionSeconds = ((if (duration > 0) minOf(position, duration) else position) / 1000).toInt(),
        )
    }

    fun press(button: MediaButton) {
        val controls = player()?.transportControls ?: return
        when (button) {
            MediaButton.NEXT -> controls.skipToNext()
            MediaButton.PREVIOUS -> controls.skipToPrevious()
            MediaButton.PLAY -> controls.play()
            MediaButton.PAUSE -> controls.pause()
        }
    }

    // Calls: the audio mode gives the phase without asking for access to the phone state.

    fun callPhase(): CallPhase {
        val noted = PhoneCenter.active.value.firstOrNull { it.alert.kind == AlertKind.CALL && it.phase != null }?.phase
        return when (audio.mode) {
            AudioManager.MODE_RINGTONE -> CallPhase.RINGING
            AudioManager.MODE_IN_CALL -> CallPhase.ACTIVE
            AudioManager.MODE_IN_COMMUNICATION -> if (noted != null) CallPhase.ACTIVE else CallPhase.IDLE
            else -> if (noted == CallPhase.RINGING) CallPhase.RINGING else CallPhase.IDLE
        }
    }

    /** Uses the call notification's own buttons first, so calls inside other apps work as well. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun press(button: CallButton): Boolean {
        val call = PhoneCenter.active.value.firstOrNull { it.alert.kind == AlertKind.CALL && it.phase != null }
        val intent = when (button) {
            CallButton.ANSWER -> call?.answer
            CallButton.REJECT -> call?.decline
            CallButton.HANG_UP -> call?.hangUp
        }
        if (intent != null && runCatching { intent.send() }.isSuccess) return true
        if (Build.VERSION.SDK_INT < 26 || context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS)
            != PackageManager.PERMISSION_GRANTED) return false
        val telecom = context.getSystemService(TelecomManager::class.java)
        return runCatching {
            if (button == CallButton.ANSWER) { telecom.acceptRingingCall(); true }
            else Build.VERSION.SDK_INT >= 28 && telecom.endCall()
        }.getOrDefault(false)
    }

    // Weather: Open-Meteo, no account. The position is rounded to about a kilometre before it is sent.

    /** Now, +1 h, +2 h, +3 h, then the next six days, in the bike's order. Blocking. */
    fun forecast(): List<BikeWeather> {
        weather?.let { (at, value) -> if (SystemClock.elapsedRealtime() - at < WEATHER_TTL_MS) return value }
        val fresh = runCatching { download() }.getOrNull() ?: return listOf(BikeWeather.UNKNOWN)
        weather = SystemClock.elapsedRealtime() to fresh
        return fresh
    }

    @SuppressLint("MissingPermission")
    private fun download(): List<BikeWeather>? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val locations = context.getSystemService(LocationManager::class.java)
        val here = locations.getProviders(true)
            .mapNotNull { runCatching { locations.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return null
        val url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
            "&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&forecast_days=7&forecast_hours=4&timezone=auto", here.latitude, here.longitude)
        val connection = URL(url).openConnection() as HttpURLConnection
        val json = try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
        val now = json.getJSONObject("current")
        val hours = json.getJSONObject("hourly")
        val days = json.getJSONObject("daily")
        fun JSONObject.at(key: String, index: Int) = Math.round(getJSONArray(key).optDouble(index, 0.0)).toInt()
        val high = days.at("temperature_2m_max", 0)
        val low = days.at("temperature_2m_min", 0)
        return buildList {
            add(BikeWeather(BikeWeather.symbol(now.getInt("weather_code"), now.getInt("is_day") == 1),
                Math.round(now.getDouble("temperature_2m")).toInt(), high, low, hours.at("precipitation_probability", 0)))
            for (hour in 1..3) add(BikeWeather(
                BikeWeather.symbol(hours.at("weather_code", hour), hours.at("is_day", hour) == 1),
                hours.at("temperature_2m", hour), high, low, hours.at("precipitation_probability", hour)))
            for (day in 1..6) add(BikeWeather(BikeWeather.symbol(days.at("weather_code", day), true),
                days.at("temperature_2m_max", day), days.at("temperature_2m_max", day),
                days.at("temperature_2m_min", day), days.at("precipitation_probability_max", day)))
        }
    }

    private companion object {
        const val WEATHER_TTL_MS = 20L * 60 * 1000
    }
}
