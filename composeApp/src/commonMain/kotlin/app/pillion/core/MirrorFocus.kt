package app.pillion.core

/**
 * Selects which part of the captured screen remains visible when dashboard zoom crops the image.
 *
 * At 100% zoom every option produces the complete frame. At higher zoom levels the selected corner
 * or the centre is kept fixed while the opposite edges are cropped.
 */
enum class MirrorFocus(
    private val english: String, private val greek: String,
    val xPercent: Int,
    val yPercent: Int,
) {
    TOP_LEFT("Top left", "Πάνω αριστερά", 0, 0),
    TOP_RIGHT("Top right", "Πάνω δεξιά", 100, 0),
    CENTER("Center", "Κέντρο", 50, 50),
    BOTTOM_LEFT("Bottom left", "Κάτω αριστερά", 0, 100),
    BOTTOM_RIGHT("Bottom right", "Κάτω δεξιά", 100, 100),
    ;

    val label get() = tr(english, greek)

    fun cropLeft(fullWidth: Int, cropWidth: Int): Int =
        cropStart(fullWidth, cropWidth, xPercent)

    fun cropTop(fullHeight: Int, cropHeight: Int): Int =
        cropStart(fullHeight, cropHeight, yPercent)

    private fun cropStart(fullSize: Int, cropSize: Int, percent: Int): Int {
        val remaining = (fullSize - cropSize).coerceAtLeast(0)
        return (remaining * percent.coerceIn(0, 100) / 100f).toInt().coerceIn(0, remaining)
    }

    companion object {
        val DEFAULT = CENTER

        fun fromName(value: String?): MirrorFocus = parse(value) ?: DEFAULT

        fun parse(value: String?): MirrorFocus? =
            values().firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}
