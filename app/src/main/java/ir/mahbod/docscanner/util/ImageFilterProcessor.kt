package ir.mahbod.docscanner.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import ir.mahbod.docscanner.model.ScanFilter
import java.io.File
import java.io.FileOutputStream

object ImageFilterProcessor {

    fun processPage(
        originalPath: String,
        outputPath: String,
        filter: ScanFilter,
        rotationDegrees: Int,
        jpegQuality: Int = 92,
        maxDim: Int = 2400,
        autoCrop: Boolean = false,
        overrideQuad: DocumentQuad? = null
    ): Boolean {
        val decoded = decodeSampledBitmap(originalPath, maxDim = maxDim) ?: return false
        val src = if (autoCrop) {
            val quad = overrideQuad ?: DocumentDetector.detectFromBitmap(decoded)
            if (quad != null) {
                DocumentDetector.cropToQuad(decoded, quad).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
        } else {
            decoded
        }
        val rotated = if (rotationDegrees % 360 != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true).also {
                if (it !== src) src.recycle()
            }
        } else {
            src
        }

        val result = when (filter) {
            ScanFilter.ORIGINAL -> rotated
            ScanFilter.MAGIC_COLOR -> applyColorMatrix(rotated, magicColorMatrix())
            ScanFilter.GRAYSCALE -> applyColorMatrix(rotated, grayscaleMatrix())
            ScanFilter.BW -> applyBlackAndWhite(rotated)
            ScanFilter.HIGH_CONTRAST -> applyColorMatrix(rotated, highContrastMatrix())
        }

        return try {
            File(outputPath).parentFile?.mkdirs()
            FileOutputStream(outputPath).use { out ->
                result.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 100), out)
            }
            if (result !== rotated) rotated.recycle()
            result.recycle()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun applyColorMatrix(src: Bitmap, matrix: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun magicColorMatrix(): ColorMatrix {
        // Boost contrast & brightness slightly for crisp document readability, plus mild saturation
        val contrast = 1.35f
        val brightness = -25f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val satMatrix = ColorMatrix().apply { setSaturation(1.2f) }
        contrastMatrix.postConcat(satMatrix)
        return contrastMatrix
    }

    private fun grayscaleMatrix(): ColorMatrix {
        return ColorMatrix().apply { setSaturation(0f) }
    }

    private fun highContrastMatrix(): ColorMatrix {
        val contrast = 1.75f
        val brightness = -60f
        return ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun applyBlackAndWhite(src: Bitmap): Bitmap {
        val gray = applyColorMatrix(src, grayscaleMatrix())
        val width = gray.width
        val height = gray.height
        val pixels = IntArray(width * height)
        gray.getPixels(pixels, 0, width, 0, 0, width, height)

        // Simple adaptive-like threshold using global mean luminance
        var sum = 0L
        for (p in pixels) {
            sum += (p and 0xFF)
        }
        val mean = (sum / pixels.size).toInt()
        val threshold = (mean * 0.88f).toInt().coerceIn(80, 200)

        for (i in pixels.indices) {
            val lum = pixels[i] and 0xFF
            pixels[i] = if (lum > threshold) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
        }
        gray.setPixels(pixels, 0, width, 0, 0, width, height)
        return gray
    }

    private fun decodeSampledBitmap(path: String, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        val maxSide = maxOf(opts.outWidth, opts.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > maxDim) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeFile(path, decodeOpts)
    }
}
