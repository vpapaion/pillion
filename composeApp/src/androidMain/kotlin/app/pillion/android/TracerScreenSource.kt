package app.pillion.android

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import app.pillion.core.DashboardCropControl
import app.pillion.core.MirrorZoom
import app.pillion.core.ScreenSource
import java.io.ByteArrayOutputStream

/** Decorate the final frame, including a cached map. Never put alerts in the map cache. */
internal class TracerScreenSource(
    context: Context,
    private val source: ScreenSource,
) : ScreenSource by source, DashboardCropControl {
    private val app = context.applicationContext
    private var lastInput: ByteArray? = null
    private var lastBanner: String? = null
    private var lastViewport: MirrorViewportSnapshot? = null
    private var output: ByteArray? = null
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = 17f
        color = Color.WHITE
    }
    private val fill = Paint().apply { color = Color.rgb(10, 58, 84) }
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun cycleCropPreset(delta: Int) {
        if (source is DashModeScreenSource) MirrorViewportState.cyclePreset(app, delta)
        else (source as? DashboardCropControl)?.cycleCropPreset(delta)
    }

    override fun latestFrame(): ByteArray? {
        val input = source.latestFrame() ?: return null
        val banner = PhoneCenter.banner()
        // Regular mirroring applies zoom before encoding. Do not crop it twice.
        val viewport = if (source is DashModeScreenSource && source.showingApp())
            MirrorViewportState.snapshot().takeIf { it.zoomPercent > 100 } else null
        if (banner == null && viewport == null) {
            output = null
            lastInput = null
            lastBanner = null
            return input
        }
        if (lastInput === input && banner == lastBanner && viewport == lastViewport) return output
        val rendered = runCatching { render(input, viewport, banner) }.getOrNull() ?: return input
        lastInput = input
        lastBanner = banner
        lastViewport = viewport
        output = rendered
        return rendered
    }

    private fun render(bytes: ByteArray, view: MirrorViewportSnapshot?, banner: String?): ByteArray? {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val w = src.width
        val h = src.height
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val cw = MirrorZoom.cropSize(w, view?.zoomPercent ?: 100)
            val ch = MirrorZoom.cropSize(h, view?.zoomPercent ?: 100)
            val x = view?.cropLeft(w, cw) ?: 0
            val y = view?.cropTop(h, ch) ?: 0
            canvas.drawBitmap(src, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), filter)
            if (banner != null) {
                val label = TextUtils.ellipsize(banner, text, w * 0.53f, TextUtils.TruncateAt.END).toString()
                val left = w - text.measureText(label) - 30f
                val top = if (source is ScreenOffGoogleMapsScreenSource) 32f else 6f
                canvas.drawRoundRect(left, top, w - 6f, top + 33f, 12f, 12f, fill)
                canvas.drawText(label, left + 12f, top + 23f, text)
            }
            return ByteArrayOutputStream().use { out ->
                if (bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)) out.toByteArray() else null
            }
        } finally {
            src.recycle()
            bmp.recycle()
        }
    }
}
