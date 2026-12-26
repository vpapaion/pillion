package app.pillion.android

import android.util.Log
import app.pillion.core.ScreenSource

/**
 * v40's STATUS -> PROMOTE -> DASH -> DEMOTE behaviour, without replacing test-base's
 * loopback helper, CCU size negotiation, or RFCOMM/ACK loop.
 */
class DashModeScreenSource(
    private val dash: DashStreamScreenSource,
) : ScreenSource {
    private enum class Mode { STATUS, PROMOTING, DASH }
    private val status = StatusScreenSource()
    /** Drawn by Pillion itself; replaces the "lock the phone" card when the helper cannot run. */
    @Volatile private var fallback: ScreenSource? = null
    @Volatile private var mode = Mode.STATUS
    @Volatile private var promoteStartFrameSeq = 0L

    fun showingApp(): Boolean = mode == Mode.DASH

    fun useFallback(source: ScreenSource) {
        source.start()
        fallback = source
    }

    private fun idleFrame(): ByteArray? = fallback?.latestFrame() ?: status.latestFrame()

    override fun start() {
        status.start()
        dash.start()
    }

    override fun resizeOutput(width: Int, height: Int) {
        status.resizeOutput(width, height)
        dash.resizeOutput(width, height)
    }

    override fun latestFrame(): ByteArray? = when (mode) {
        Mode.STATUS -> idleFrame()
        Mode.PROMOTING -> {
            val fresh = dash.receivedFrameSequence() > promoteStartFrameSeq
            val frame = if (fresh) dash.latestFrame() else null
            if (frame == null) idleFrame()
            else {
                mode = Mode.DASH
                Log.i(TAG, "VD first fresh frame; STATUS -> DASH")
                frame
            }
        }
        Mode.DASH -> dash.latestFrame() ?: idleFrame()
    }

    fun promote(component: String) {
        // Arm the cover *before* sending PROMOTE. Do not reveal the old task's
        // JPEG during relocation or a delayed VD restart.
        promoteStartFrameSeq = dash.receivedFrameSequence()
        status.reset()
        mode = Mode.PROMOTING
        dash.promote(component)
        Log.i(TAG, "STATUS -> PROMOTING $component")
    }

    fun demote() {
        mode = Mode.STATUS
        status.reset()
        dash.demote()
        Log.i(TAG, "DASH -> STATUS")
    }

    fun quit() = dash.quit()

    override fun stop() {
        dash.quit()
        status.stop()
        fallback?.stop()
        fallback = null
    }

    private companion object { const val TAG = "Pillion" }
}
