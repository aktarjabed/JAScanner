package aktarjabed.com.jaascanner.core

import kotlin.math.sqrt

internal data class RasterSize(val width: Int, val height: Int)

private const val MAX_RENDER_SIDE_PX = 8192
private const val MAX_RENDER_PIXELS = 4_194_304L // 16 MiB of ARGB_8888 pixels per bitmap

/** Caps both dimensions and total pixels while maintaining the displayed page aspect ratio. */
internal fun boundedRenderSize(pageWidth: Int, pageHeight: Int, requestedWidth: Int): RasterSize? {
    if (pageWidth <= 0 || pageHeight <= 0) return null
    val width = requestedWidth.coerceIn(1, MAX_RENDER_SIDE_PX).toDouble()
    val height = width * pageHeight / pageWidth
    val scale = minOf(
        1.0,
        MAX_RENDER_SIDE_PX / height,
        sqrt(MAX_RENDER_PIXELS / (width * height)),
    )
    return RasterSize(
        (width * scale).toInt().coerceAtLeast(1),
        (height * scale).toInt().coerceAtLeast(1),
    )
}
