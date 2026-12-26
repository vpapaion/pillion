package app.pillion.android

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import app.pillion.core.tr

/**
 * "Screen off" without locking the phone.
 *
 * Android 15 QPR1+ ends every screen share the moment the phone locks, so a shared app can never
 * survive a real lock. This covers the phone with a black, touch-blocking window at minimum
 * brightness instead: the app underneath keeps running and drawing. With Android 14+ "A single app"
 * sharing, the capture contains only that app and not this window, so the dash keeps showing it.
 * With "Entire screen" sharing the window itself would be captured, which [show]'s check detects.
 *
 * Main thread only.
 */
internal object PocketScreen {
    private const val TAG = "Pillion"
    private const val HOLD_MS = 1_200L
    private const val HINT_MS = 5_000L
    private const val CHECK_AFTER_MS = 2_500L

    private val main = Handler(Looper.getMainLooper())
    private var view: View? = null

    val visible get() = view != null

    /** "A single app" sharing, which this depends on, exists since Android 14. */
    fun supported() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    fun allowed(context: Context) = Settings.canDrawOverlays(context)

    /** [dashIsBlack] is asked once, shortly after the phone went dark. */
    fun show(context: Context, dashIsBlack: () -> Boolean) {
        val app = context.applicationContext
        if (view != null || !allowed(app)) return
        if (app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return
        val wm = app.getSystemService(WindowManager::class.java) ?: return

        val hint = TextView(app).apply {
            text = tr("Hold to bring the phone screen back", "Κράτα πατημένο για επαναφορά της οθόνης")
            setTextColor(Color.rgb(120, 120, 120))
            textSize = 16f
            gravity = Gravity.CENTER
        }
        val hideHint = Runnable { hint.visibility = View.INVISIBLE }
        val release = Runnable { hide(app) }
        val root = object : FrameLayout(app) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        hint.visibility = View.VISIBLE
                        main.removeCallbacks(hideHint)
                        main.postDelayed(hideHint, HINT_MS)
                        main.postDelayed(release, HOLD_MS)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> main.removeCallbacks(release)
                }
                return true
            }

            // Back must not reach the app below, nor end this by accident in a pocket.
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                event.keyCode == KeyEvent.KEYCODE_BACK || super.dispatchKeyEvent(event)

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windowInsetsController?.run {
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsets.Type.systemBars())
                }
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            addView(hint, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
            ))
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            screenBrightness = 0f
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (runCatching { wm.addView(root, params) }
                .onFailure { DiagnosticLog.w(TAG, "black screen: could not add window", it) }.isFailure) return
        view = root
        DiagnosticLog.d(TAG, "black screen: on")
        main.postDelayed(hideHint, HINT_MS)
        main.postDelayed({
            if (view === root && dashIsBlack()) {
                DiagnosticLog.w(TAG, "black screen: it was captured too (entire-screen share); removed")
                hide(app)
                Toast.makeText(app, tr(
                    "Works only when sharing \"A single app\". Stop and start again, choosing that.",
                    "Λειτουργεί μόνο με κοινή χρήση «Μίας εφαρμογής». Κάνε διακοπή και ξεκίνα πάλι με αυτή την επιλογή.",
                ), Toast.LENGTH_LONG).show()
            }
        }, CHECK_AFTER_MS)
    }

    fun hide(context: Context) {
        val root = view ?: return
        view = null
        runCatching { context.applicationContext.getSystemService(WindowManager::class.java)?.removeViewImmediate(root) }
        DiagnosticLog.d(TAG, "black screen: off")
    }
}
