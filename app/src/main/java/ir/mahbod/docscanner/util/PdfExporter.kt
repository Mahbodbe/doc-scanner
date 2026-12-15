package ir.mahbod.docscanner.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import ir.mahbod.docscanner.model.ScannedDocument
import java.io.File
import java.io.FileOutputStream

object PdfExporter {

    private const val A4_WIDTH = 1240
    private const val A4_HEIGHT = 1754

    fun exportToCache(
        context: Context,
        document: ScannedDocument,
        nameSuffix: String = ""
    ): File? {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = sanitizeFileName(document.name)
        val outFile = File(exportDir, "$safeName$nameSuffix.pdf")
        return if (writePdf(document, outFile)) outFile else null
    }

    fun saveToLocation(context: Context, document: ScannedDocument, customTreeUri: Uri?): Uri? {
        if (customTreeUri != null) {
            val dir = DocumentFile.fromTreeUri(context, customTreeUri)
            if (dir != null && dir.canWrite()) {
                val safeName = sanitizeFileName(document.name)
                val fileName = "$safeName.pdf"
                dir.findFile(fileName)?.delete()
                val docFile = dir.createFile("application/pdf", fileName)
                if (docFile != null) {
                    val pdf = buildPdfDocument(document) ?: return null
                    return try {
                        context.contentResolver.openOutputStream(docFile.uri)?.use { out ->
                            pdf.writeTo(out)
                        }
                        docFile.uri
                    } catch (e: Exception) {
                        e.printStackTrace()
                        null
                    } finally {
                        pdf.close()
                    }
                }
            }
        }
        return saveToDownloads(context, document)
    }

    fun saveToDownloads(context: Context, document: ScannedDocument): Uri? {
        val safeName = sanitizeFileName(document.name)
        val fileName = "$safeName.pdf"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DocScanner")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            return try {
                resolver.openOutputStream(uri)?.use { out ->
                    val pdf = buildPdfDocument(document) ?: return null
                    pdf.writeTo(out)
                    pdf.close()
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (e: Exception) {
                e.printStackTrace()
                resolver.delete(uri, null, null)
                null
            }
        } else {
            @Suppress("DEPRECATION")
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(downloads, "DocScanner").apply { mkdirs() }
            val outFile = File(dir, fileName)
            return if (writePdf(document, outFile)) Uri.fromFile(outFile) else null
        }
    }

    private fun writePdf(document: ScannedDocument, outFile: File): Boolean {
        val pdf = buildPdfDocument(document) ?: return false
        return try {
            FileOutputStream(outFile).use { out ->
                pdf.writeTo(out)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            pdf.close()
        }
    }

    private fun buildPdfDocument(document: ScannedDocument): PdfDocument? {
        if (document.pages.isEmpty()) return null
        val pdf = PdfDocument()

        document.pages.forEachIndexed { index, page ->
            val bitmap = BitmapFactory.decodeFile(page.processedPath) ?: return@forEachIndexed
            val isLandscape = bitmap.width > bitmap.height
            val pageWidth = if (isLandscape) A4_HEIGHT else A4_WIDTH
            val pageHeight = if (isLandscape) A4_WIDTH else A4_HEIGHT

            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
            val pdfPage = pdf.startPage(pageInfo)
            val canvas = pdfPage.canvas

            val destRect = fitRect(bitmap.width, bitmap.height, pageWidth, pageHeight)
            canvas.drawBitmap(bitmap, null, destRect, null)
            bitmap.recycle()
            pdf.finishPage(pdfPage)
        }
        return pdf
    }

    private fun fitRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val scale = minOf(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
        val w = (srcW * scale).toInt()
        val h = (srcH * scale).toInt()
        val left = (dstW - w) / 2
        val top = (dstH - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return cleaned.ifEmpty { "Scan_${System.currentTimeMillis()}" }
    }
}
