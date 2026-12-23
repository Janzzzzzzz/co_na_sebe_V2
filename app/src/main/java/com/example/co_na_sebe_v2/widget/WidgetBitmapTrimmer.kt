package com.example.co_na_sebe_v2.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.annotation.DrawableRes
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ContentBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

data class ScaledBitmapSpec(
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val paddingPx: Float,
)

/**
 * Trims empty transparent margins from pre-rendered `widget_*.png` character assets at runtime
 * so the character fills nearly the entire borderless home screen widget cell (keeping a crisp
 * 3% safe margin so the head, beanie, shoes, and open umbrella are never clipped) while staying
 * strictly under Android's RemoteViews Binder/memory limits.
 */
object WidgetBitmapTrimmer {

    const val ALPHA_THRESHOLD = 8
    const val SAFE_MARGIN_FRACTION = 0.03f // 3% clean breathing room on each side
    const val MAX_OUTPUT_DIMENSION_PX = 640
    const val MAX_OUTPUT_PIXELS = 180_000 // <= 720 KB uncompressed ARGB_8888 (safe under 1 MB Binder cap)

    private val bitmapCache = ConcurrentHashMap<Int, Bitmap>()

    /**
     * Loads and trims [drawableRes], caching the resulting memory-safe [Bitmap] in memory so
     * subsequent widget updates avoid repeated pixel scanning.
     */
    fun loadTrimmedWidgetBitmap(
        context: Context,
        @DrawableRes drawableRes: Int,
    ): Bitmap? {
        bitmapCache[drawableRes]?.takeIf { !it.isRecycled }?.let { return it }

        val decodeOptions = BitmapFactory.Options().apply {
            // Decode at raw asset resolution (e.g. 1024x1024) rather than density-upscaling to 3x.
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val source = runCatching {
            BitmapFactory.decodeResource(context.resources, drawableRes, decodeOptions)
        }.getOrNull() ?: return null

        return try {
            val trimmed = trimAndScaleBitmap(source)
            if (trimmed != null) {
                bitmapCache[drawableRes] = trimmed
            }
            trimmed
        } finally {
            if (!source.isRecycled) {
                source.recycle()
            }
        }
    }

    internal fun trimAndScaleBitmap(
        source: Bitmap,
        marginFraction: Float = SAFE_MARGIN_FRACTION,
        maxDimensionPx: Int = MAX_OUTPUT_DIMENSION_PX,
        maxTotalPixels: Int = MAX_OUTPUT_PIXELS,
    ): Bitmap? {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return null

        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val tightBounds = computeOpaqueContentBounds(
            pixels = pixels,
            width = width,
            height = height,
            alphaThreshold = ALPHA_THRESHOLD,
        ) ?: return null

        val spec = computeScaledSpec(
            contentWidth = tightBounds.width,
            contentHeight = tightBounds.height,
            marginFraction = marginFraction,
            maxDimensionPx = maxDimensionPx,
            maxTotalPixels = maxTotalPixels,
        )

        val output = Bitmap.createBitmap(
            spec.bitmapWidth,
            spec.bitmapHeight,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val srcRect = Rect(
            tightBounds.left,
            tightBounds.top,
            tightBounds.right,
            tightBounds.bottom,
        )
        val dstRect = RectF(
            spec.paddingPx,
            spec.paddingPx,
            (spec.bitmapWidth - spec.paddingPx).coerceAtLeast(spec.paddingPx + 1f),
            (spec.bitmapHeight - spec.paddingPx).coerceAtLeast(spec.paddingPx + 1f),
        )
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return output
    }

    /**
     * Scans an ARGB_8888 pixel buffer to find the tight bounding box of all pixels with
     * `alpha > alphaThreshold`. Returns `null` if the image is completely transparent.
     */
    fun computeOpaqueContentBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int = ALPHA_THRESHOLD,
    ): ContentBounds? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null

        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
                if (alpha > alphaThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        if (maxX < minX || maxY < minY) return null
        return ContentBounds(
            left = minX,
            top = minY,
            right = maxX + 1,
            bottom = maxY + 1,
        )
    }

    /**
     * Computes final aspect-preserving bitmap dimensions including a uniform [marginFraction]
     * safe border around the trimmed character, scaled to stay within both [maxDimensionPx] and
     * [maxTotalPixels] so RemoteViews bitmaps remain sharp and memory-safe.
     */
    fun computeScaledSpec(
        contentWidth: Int,
        contentHeight: Int,
        marginFraction: Float = SAFE_MARGIN_FRACTION,
        maxDimensionPx: Int = MAX_OUTPUT_DIMENSION_PX,
        maxTotalPixels: Int = MAX_OUTPUT_PIXELS,
    ): ScaledBitmapSpec {
        val safeW = contentWidth.coerceAtLeast(1)
        val safeH = contentHeight.coerceAtLeast(1)
        val rawPad = ceil(max(safeW, safeH) * marginFraction.coerceIn(0f, 0.15f)).toInt()
        val paddedW = (safeW + rawPad * 2).toFloat()
        val paddedH = (safeH + rawPad * 2).toFloat()

        val dimScale = min(
            maxDimensionPx.toFloat() / paddedW,
            maxDimensionPx.toFloat() / paddedH,
        )
        val pixelScale = sqrt(maxTotalPixels.toFloat() / (paddedW * paddedH))
        val scale = min(1f, min(dimScale, pixelScale))

        val outW = (paddedW * scale).roundToInt().coerceAtLeast(1)
        val outH = (paddedH * scale).roundToInt().coerceAtLeast(1)
        val outPad = (rawPad * scale).coerceAtLeast(1f)
        return ScaledBitmapSpec(
            bitmapWidth = outW,
            bitmapHeight = outH,
            paddingPx = outPad,
        )
    }
}
