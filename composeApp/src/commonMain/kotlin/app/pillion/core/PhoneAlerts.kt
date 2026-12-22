package app.pillion.core

enum class AlertKind { CALL, MESSAGE }

data class RideAlert(val kind: AlertKind, val title: String, val receivedMs: Long)

/** No message bodies or action handles cross the boundary to the JPEG renderer. */
fun selectRideBanner(alerts: List<RideAlert>, nowMs: Long, showNames: Boolean): String? {
    val recent = alerts.filter { nowMs - it.receivedMs in 0L until
        (if (it.kind == AlertKind.CALL) 30_000L else 8_000L) }
    val alert = recent.filter { it.kind == AlertKind.CALL }.maxByOrNull { it.receivedMs }
        ?: recent.maxByOrNull { it.receivedMs } ?: return null
    val label = if (alert.kind == AlertKind.CALL) tr("CALL", "ΚΛΗΣΗ") else tr("MESSAGE", "ΜΗΝΥΜΑ")
    val name = alert.title.trim().take(40)
    return if (showNames && name.isNotEmpty()) "$label  ·  $name" else label
}
