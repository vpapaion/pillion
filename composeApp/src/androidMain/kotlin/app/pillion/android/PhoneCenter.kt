package app.pillion.android

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import app.pillion.core.AlertKind
import app.pillion.core.RideAlert
import app.pillion.core.selectRideBanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PhoneOptions(
    val calls: Boolean = false,
    val messages: Boolean = false,
    val names: Boolean = false,
    val dashboard: Boolean = true,
    /** Message text on the bike's native screen; off unless asked for. */
    val bodies: Boolean = false,
)

internal data class PhoneItem(
    val key: String, val alert: RideAlert, val body: String, val source: String,
    val actions: List<Notification.Action>, val reply: Notification.Action?,
    val clearable: Boolean, val open: android.app.PendingIntent?,
    /** Set for a live call, with the buttons its app offers (Android 12+ call notifications). */
    val phase: app.pillion.android.bike.CallPhase? = null,
    val answer: android.app.PendingIntent? = null,
    val decline: android.app.PendingIntent? = null,
    val hangUp: android.app.PendingIntent? = null,
)

/** Main-thread notification callbacks and UI. Never persist notifications or log their contents. */
internal object PhoneCenter {
    private const val PREFS = "pillion.phone"
    private val options = MutableStateFlow(PhoneOptions())
    private val items = MutableStateFlow<List<PhoneItem>>(emptyList())
    private val connected = MutableStateFlow(false)
    val settings = options.asStateFlow()
    val active = items.asStateFlow()
    val online = connected.asStateFlow()
    private var service: GoogleMapsNavigationListenerService? = null

    fun initialize(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        options.value = PhoneOptions(p.getBoolean("calls", false), p.getBoolean("messages", false),
            p.getBoolean("names", false), p.getBoolean("dashboard", true), p.getBoolean("bodies", false))
    }

    fun configure(context: Context, next: PhoneOptions) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("calls", next.calls).putBoolean("messages", next.messages)
            .putBoolean("names", next.names).putBoolean("dashboard", next.dashboard)
            .putBoolean("bodies", next.bodies).apply()
        options.value = next
        items.value = items.value.filter { enabled(it.alert.kind) }
        refresh()
    }

    fun attach(listener: GoogleMapsNavigationListenerService) {
        initialize(listener)
        service = listener
        connected.value = true
        refresh()
    }

    fun detach(listener: GoogleMapsNavigationListenerService) {
        if (listener !== service) return
        service = null
        connected.value = false
        items.value = emptyList()
    }

    private fun refresh() {
        val listener = service ?: return
        if (!options.value.calls && !options.value.messages) return
        val all = runCatching { listener.activeNotifications }.getOrNull().orEmpty()
        items.value = emptyList()
        all.sortedBy { it.postTime }.forEach { posted(listener, it, restored = true) }
    }

    fun removed(key: String) {
        items.value = items.value.filterNot { it.key == key }
    }

    private fun enabled(kind: AlertKind) =
        if (kind == AlertKind.CALL) options.value.calls else options.value.messages

    fun posted(context: Context, sbn: StatusBarNotification, restored: Boolean = false) {
        if (sbn.packageName == context.packageName || sbn.user != android.os.Process.myUserHandle()) return
        if (!options.value.calls && !options.value.messages) return
        val n = sbn.notification
        val kind = when (n.category) {
            Notification.CATEGORY_CALL, "missed_call" -> AlertKind.CALL
            Notification.CATEGORY_MESSAGE -> AlertKind.MESSAGE
            else -> return removed(sbn.key)
        }
        if (!enabled(kind) || n.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            n.visibility == Notification.VISIBILITY_SECRET) return removed(sbn.key)
        val old = items.value.firstOrNull { it.key == sbn.key }
        val item = runCatching {
            val title = clean(n.extras.getCharSequence(Notification.EXTRA_TITLE), 80)
            val body = clean(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: n.extras.getCharSequence(Notification.EXTRA_TEXT), 320)
            val now = SystemClock.elapsedRealtime()
            val received = when {
                restored -> now - (System.currentTimeMillis() - sbn.postTime).coerceIn(0L, 60_000L)
                old != null && old.alert.title == title && old.body == body -> old.alert.receivedMs
                else -> now
            }
            val actions = n.actions.orEmpty().filter {
                it.actionIntent != null && !it.title.isNullOrBlank() &&
                    (Build.VERSION.SDK_INT < 29 || !it.isContextual)
            }
            val reply = if (kind == AlertKind.MESSAGE) actions.firstOrNull { a ->
                a.remoteInputs?.any { it.allowFreeFormInput } == true
            } else null
            val buttons = actions.filter { it.remoteInputs.isNullOrEmpty() }.take(4)
            PhoneItem(sbn.key, RideAlert(kind, title, received), body, sbn.packageName,
                buttons, reply, sbn.isClearable, n.contentIntent,
                phase = if (n.category != Notification.CATEGORY_CALL) null else when (n.extras.getInt("android.callType", 0)) {
                    1, 3 -> app.pillion.android.bike.CallPhase.RINGING
                    2 -> app.pillion.android.bike.CallPhase.ACTIVE
                    else -> null
                },
                answer = n.extras.intent("android.answerIntent"),
                decline = n.extras.intent("android.declineIntent"),
                hangUp = n.extras.intent("android.hangUpIntent"))
        }.getOrNull() ?: return removed(sbn.key)
        items.value = (listOf(item) + items.value.filterNot { it.key == item.key })
            .sortedBy { it.alert.kind.ordinal }.take(24)
    }

    @Suppress("DEPRECATION")
    private fun Bundle.intent(key: String) = runCatching { getParcelable<android.app.PendingIntent>(key) }.getOrNull()

    private fun clean(value: CharSequence?, limit: Int) =
        value?.take(limit)?.toString()?.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")?.trim().orEmpty()

    fun banner(): String? {
        val prefs = options.value
        if (!prefs.dashboard || items.value.isEmpty()) return null
        return selectRideBanner(items.value.map { it.alert }, SystemClock.elapsedRealtime(), prefs.names)
    }

    /** Dispatch only the current notification's own affordances after a tap in the phone UI. */
    fun perform(context: Context, item: PhoneItem, action: Notification.Action? = null,
                reply: String? = null, dismiss: Boolean = false): Boolean {
        val listener = service ?: return false
        if (items.value.none { it === item } || !enabled(item.alert.kind)) return false
        return runCatching {
            when {
                dismiss && item.clearable -> listener.cancelNotification(item.key)
                dismiss -> return false
                reply != null -> {
                    val a = item.reply ?: return false
                    val input = a.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: return false
                    if (reply.isBlank() || reply.length > 300) return false
                    val data = Intent()
                    RemoteInput.addResultsToIntent(arrayOf(input), data, Bundle().apply {
                        putCharSequence(input.resultKey, reply)
                    })
                    a.actionIntent.send(context, 0, data)
                }
                action != null && item.actions.any { it === action } -> action.actionIntent.send()
                action == null -> (item.open ?: return false).send()
                else -> return false
            }
            true
        }.getOrDefault(false)
    }
}
