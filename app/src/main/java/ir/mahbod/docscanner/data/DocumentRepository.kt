package ir.mahbod.docscanner.data

import android.content.Context
import android.net.Uri
import ir.mahbod.docscanner.model.ScanFilter
import ir.mahbod.docscanner.model.ScannedDocument
import ir.mahbod.docscanner.model.ScannedPage
import ir.mahbod.docscanner.util.ImageFilterProcessor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(private val context: Context) {

    private val docsDir = File(context.filesDir, "docs").apply { mkdirs() }
    private val metadataFile = File(docsDir, "metadata.json")

    fun loadDocuments(): List<ScannedDocument> {
        if (!metadataFile.exists()) return emptyList()
        return try {
            val json = JSONArray(metadataFile.readText())
            (0 until json.length()).map { i ->
                val obj = json.getJSONObject(i)
                val pagesArr = obj.getJSONArray("pages")
                val pages = (0 until pagesArr.length()).map { j ->
                    val pObj = pagesArr.getJSONObject(j)
                    ScannedPage(
                        id = pObj.getString("id"),
                        originalPath = pObj.getString("originalPath"),
                        processedPath = pObj.getString("processedPath"),
                        filter = ScanFilter.valueOf(pObj.optString("filter", ScanFilter.MAGIC_COLOR.name)),
                        rotationDegrees = pObj.optInt("rotationDegrees", 0)
                    )
                }
                ScannedDocument(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    createdAt = obj.getLong("createdAt"),
                    pages = pages
                )
            }.sortedByDescending { it.createdAt }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    private fun saveDocuments(docs: List<ScannedDocument>) {
        val arr = JSONArray()
        docs.forEach { doc ->
            val obj = JSONObject().apply {
                put("id", doc.id)
                put("name", doc.name)
                put("createdAt", doc.createdAt)
                val pagesArr = JSONArray()
                doc.pages.forEach { page ->
                    pagesArr.put(JSONObject().apply {
                        put("id", page.id)
                        put("originalPath", page.originalPath)
                        put("processedPath", page.processedPath)
                        put("filter", page.filter.name)
                        put("rotationDegrees", page.rotationDegrees)
                    })
                }
                put("pages", pagesArr)
            }
            arr.put(obj)
        }
        metadataFile.writeText(arr.toString())
    }

    fun createDocumentFromBatch(
        items: List<Pair<Uri, ir.mahbod.docscanner.util.DocumentQuad?>>,
        quality: ScanQuality = ScanQuality.HIGH
    ): ScannedDocument? {
        if (items.isEmpty()) return null
        val docId = UUID.randomUUID().toString()
        val docFolder = File(docsDir, docId).apply { mkdirs() }
        val pages = items.mapNotNull { (uri, quad) ->
            copyAndProcessUri(uri, docFolder, quality, autoCrop = true, overrideQuad = quad)
        }
        if (pages.isEmpty()) return null

        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val doc = ScannedDocument(
            id = docId,
            name = "Scan $stamp",
            createdAt = System.currentTimeMillis(),
            pages = pages
        )
        val current = loadDocuments().toMutableList()
        current.add(0, doc)
        saveDocuments(current)
        return doc
    }

    fun createDocumentFromUris(
        uris: List<Uri>,
        quality: ScanQuality = ScanQuality.HIGH,
        autoCrop: Boolean = false
    ): ScannedDocument? {
        if (uris.isEmpty()) return null
        val docId = UUID.randomUUID().toString()
        val docFolder = File(docsDir, docId).apply { mkdirs() }
        val pages = uris.mapNotNull { uri -> copyAndProcessUri(uri, docFolder, quality, autoCrop) }
        if (pages.isEmpty()) return null

        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val doc = ScannedDocument(
            id = docId,
            name = "Scan $stamp",
            createdAt = System.currentTimeMillis(),
            pages = pages
        )
        val current = loadDocuments().toMutableList()
        current.add(0, doc)
        saveDocuments(current)
        return doc
    }

    fun appendPagesToDocument(
        docId: String,
        uris: List<Uri>,
        quality: ScanQuality = ScanQuality.HIGH
    ): ScannedDocument? {
        val docs = loadDocuments().toMutableList()
        val idx = docs.indexOfFirst { it.id == docId }
        if (idx == -1) return null
        val docFolder = File(docsDir, docId).apply { mkdirs() }
        val newPages = uris.mapNotNull { uri -> copyAndProcessUri(uri, docFolder, quality) }
        if (newPages.isEmpty()) return docs[idx]

        val updated = docs[idx].copy(pages = docs[idx].pages + newPages)
        docs[idx] = updated
        saveDocuments(docs)
        return updated
    }

    fun renameDocument(docId: String, newName: String): List<ScannedDocument> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return loadDocuments()
        val docs = loadDocuments().map {
            if (it.id == docId) it.copy(name = trimmed) else it
        }
        saveDocuments(docs)
        return docs
    }

    fun deleteDocument(docId: String): List<ScannedDocument> {
        return deleteDocuments(setOf(docId))
    }

    fun deleteDocuments(docIds: Set<String>): List<ScannedDocument> {
        docIds.forEach { id -> File(docsDir, id).deleteRecursively() }
        val docs = loadDocuments().filterNot { it.id in docIds }
        saveDocuments(docs)
        return docs
    }

    fun updatePageFilterAndRotation(
        docId: String,
        pageId: String,
        filter: ScanFilter,
        rotationDegrees: Int,
        quality: ScanQuality = ScanQuality.HIGH
    ): ScannedDocument? {
        val docs = loadDocuments().toMutableList()
        val docIdx = docs.indexOfFirst { it.id == docId }
        if (docIdx == -1) return null
        val doc = docs[docIdx]

        val updatedPages = doc.pages.map { page ->
            if (page.id == pageId) {
                val newProcessed = File(
                    File(page.originalPath).parentFile,
                    "${page.id}_proc_${System.currentTimeMillis()}.jpg"
                ).absolutePath
                val ok = ImageFilterProcessor.processPage(
                    originalPath = page.originalPath,
                    outputPath = newProcessed,
                    filter = filter,
                    rotationDegrees = rotationDegrees,
                    jpegQuality = quality.jpegQuality,
                    maxDim = quality.maxDim
                )
                if (ok) {
                    if (page.processedPath != page.originalPath) {
                        File(page.processedPath).delete()
                    }
                    page.copy(
                        processedPath = newProcessed,
                        filter = filter,
                        rotationDegrees = rotationDegrees
                    )
                } else {
                    page
                }
            } else {
                page
            }
        }
        val updatedDoc = doc.copy(pages = updatedPages)
        docs[docIdx] = updatedDoc
        saveDocuments(docs)
        return updatedDoc
    }

    private fun copyAndProcessUri(
        uri: Uri,
        docFolder: File,
        quality: ScanQuality = ScanQuality.HIGH,
        autoCrop: Boolean = false,
        overrideQuad: ir.mahbod.docscanner.util.DocumentQuad? = null
    ): ScannedPage? {
        val pageId = UUID.randomUUID().toString()
        val origFile = File(docFolder, "${pageId}_orig.jpg")
        val procFile = File(docFolder, "${pageId}_proc.jpg")

        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(origFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null

            val ok = ImageFilterProcessor.processPage(
                originalPath = origFile.absolutePath,
                outputPath = procFile.absolutePath,
                filter = ScanFilter.MAGIC_COLOR,
                rotationDegrees = 0,
                jpegQuality = quality.jpegQuality,
                maxDim = quality.maxDim,
                autoCrop = autoCrop,
                overrideQuad = overrideQuad
            )
            ScannedPage(
                id = pageId,
                originalPath = origFile.absolutePath,
                processedPath = if (ok) procFile.absolutePath else origFile.absolutePath,
                filter = ScanFilter.MAGIC_COLOR,
                rotationDegrees = 0
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
