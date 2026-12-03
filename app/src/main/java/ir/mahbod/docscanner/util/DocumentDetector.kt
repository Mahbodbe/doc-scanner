package ir.mahbod.docscanner.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class DocumentQuad(
    val topLeft: PointF,
    val topRight: PointF,
    val bottomRight: PointF,
    val bottomLeft: PointF
)

object DocumentDetector {

    /**
     * Fast 4-corner quadrilateral document detector on a downscaled grayscale buffer.
     * Filters out isolated background edges using row/column density, then finds
     * the 4 extreme corners (TL, TR, BR, BL) for true perspective correction.
     */
    fun detectFromLuma(
        luma: ByteArray,
        width: Int,
        height: Int,
        stride: Int
    ): DocumentQuad? {
        val targetW = 180
        val targetH = 240
        val stepX = max(1, width / targetW)
        val stepY = max(1, height / targetH)
        val sw = width / stepX
        val sh = height / stepY
        if (sw < 30 || sh < 30) return null

        val gray = IntArray(sw * sh)
        for (y in 0 until sh) {
            val rowOffset = y * stepY * stride
            for (x in 0 until sw) {
                gray[y * sw + x] = luma[rowOffset + x * stepX].toInt() and 0xFF
            }
        }
        return detectFromGrayArray(gray, sw, sh)
    }

    fun detectFromBitmap(bitmap: Bitmap): DocumentQuad? {
        val targetW = 180
        val targetH = 240
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        val pixels = IntArray(targetW * targetH)
        scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (scaled !== bitmap) scaled.recycle()

        val gray = IntArray(pixels.size) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (r * 30 + g * 59 + b * 11) / 100
        }
        return detectFromGrayArray(gray, targetW, targetH)
    }

    private fun detectFromGrayArray(gray: IntArray, w: Int, h: Int): DocumentQuad? {
        val rowEdges = IntArray(h)
        val colEdges = IntArray(w)
        val edgeMap = BooleanArray(w * h)
        var totalEdges = 0

        val marginX = (w * 0.03f).toInt().coerceAtLeast(1)
        val marginY = (h * 0.03f).toInt().coerceAtLeast(1)

        for (y in marginY until h - marginY) {
            for (x in marginX until w - marginX) {
                val gx = abs(gray[y * w + (x + 1)] - gray[y * w + (x - 1)])
                val gy = abs(gray[(y + 1) * w + x] - gray[(y - 1) * w + x])
                if (gx + gy > 65) {
                    edgeMap[y * w + x] = true
                    rowEdges[y]++
                    colEdges[x]++
                    totalEdges++
                }
            }
        }

        val edgeRatio = totalEdges.toFloat() / (w * h)
        if (edgeRatio < 0.015f) return null

        val rowThresh = (w * 0.06f).toInt().coerceAtLeast(4)
        val colThresh = (h * 0.06f).toInt().coerceAtLeast(4)

        var minY = -1
        var maxY = -1
        for (y in marginY until h - marginY) {
            if (rowEdges[y] >= rowThresh) {
                if (minY == -1) minY = y
                maxY = y
            }
        }

        var minX = -1
        var maxX = -1
        for (x in marginX until w - marginX) {
            if (colEdges[x] >= colThresh) {
                if (minX == -1) minX = x
                maxX = x
            }
        }

        if (minY == -1 || maxY == -1 || minX == -1 || maxX == -1) return null

        val boxW = (maxX - minX).toFloat() / w
        val boxH = (maxY - minY).toFloat() / h
        if (boxW < 0.30f || boxH < 0.30f) return null

        // Find 4 extreme corners inside the dense bounding region
        var tlSum = Int.MAX_VALUE
        var brSum = Int.MIN_VALUE
        var trDiff = Int.MIN_VALUE // x - y
        var blDiff = Int.MAX_VALUE // x - y

        var tl = PointF(minX.toFloat(), minY.toFloat())
        var tr = PointF(maxX.toFloat(), minY.toFloat())
        var br = PointF(maxX.toFloat(), maxY.toFloat())
        var bl = PointF(minX.toFloat(), maxY.toFloat())

        for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (!edgeMap[y * w + x]) continue
                val sum = x + y
                val diff = x - y
                if (sum < tlSum) {
                    tlSum = sum
                    tl = PointF(x.toFloat(), y.toFloat())
                }
                if (sum > brSum) {
                    brSum = sum
                    br = PointF(x.toFloat(), y.toFloat())
                }
                if (diff > trDiff) {
                    trDiff = diff
                    tr = PointF(x.toFloat(), y.toFloat())
                }
                if (diff < blDiff) {
                    blDiff = diff
                    bl = PointF(x.toFloat(), y.toFloat())
                }
            }
        }

        return DocumentQuad(
            topLeft = PointF((tl.x / w).coerceIn(0.01f, 0.99f), (tl.y / h).coerceIn(0.01f, 0.99f)),
            topRight = PointF((tr.x / w).coerceIn(0.01f, 0.99f), (tr.y / h).coerceIn(0.01f, 0.99f)),
            bottomRight = PointF((br.x / w).coerceIn(0.01f, 0.99f), (br.y / h).coerceIn(0.01f, 0.99f)),
            bottomLeft = PointF((bl.x / w).coerceIn(0.01f, 0.99f), (bl.y / h).coerceIn(0.01f, 0.99f))
        )
    }

    fun cropToQuad(src: Bitmap, quad: DocumentQuad): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()

        val srcPts = floatArrayOf(
            quad.topLeft.x * w, quad.topLeft.y * h,
            quad.topRight.x * w, quad.topRight.y * h,
            quad.bottomRight.x * w, quad.bottomRight.y * h,
            quad.bottomLeft.x * w, quad.bottomLeft.y * h
        )

        val outW = max(
            dist(srcPts[0], srcPts[1], srcPts[2], srcPts[3]),
            dist(srcPts[6], srcPts[7], srcPts[4], srcPts[5])
        ).toInt().coerceAtLeast(100)

        val outH = max(
            dist(srcPts[0], srcPts[1], srcPts[6], srcPts[7]),
            dist(srcPts[2], srcPts[3], srcPts[4], srcPts[5])
        ).toInt().coerceAtLeast(100)

        val dstPts = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(src, matrix, null)
        return out
    }

    private fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        return sqrt(dx * dx + dy * dy)
    }
}
