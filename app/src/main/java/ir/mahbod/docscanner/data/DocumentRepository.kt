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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupResult(val success: Boolean, val docCount: Int, val error: String? = null)
data class RestoreResult(
    val success: Boolean,
    val restoredCount: Int,
    val skippedCount: Int,
    val error: String? = null
)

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

    fun exportBackup(outputUri: Uri): BackupResult {
        return try {
            val docs = loadDocuments()
            if (docs.isEmpty()) {
                return BackupResult(success = false, docCount = 0, error = "No documents to back up")
            }
            val docsCanonical = docsDir.canonicalPath + File.separator
            val portableJson = JSONArray()
            val filesToPack = LinkedHashMap<String, File>()

            docs.forEach { doc ->
                val pagesArr = JSONArray()
                doc.pages.forEach { page ->
                    val origFile = File(page.originalPath)
                    val procFile = File(page.processedPath)
                    val origRel = toRelativeDocPath(origFile, doc.id, docsCanonical)
                    val procRel = toRelativeDocPath(procFile, doc.id, docsCanonical)

                    if (origFile.exists()) filesToPack[origRel] = origFile
                    if (procFile.exists() && procFile.canonicalPath != origFile.canonicalPath) {
                        filesToPack[procRel] = procFile
                    }

                    pagesArr.put(JSONObject().apply {
                        put("id", page.id)
                        put("originalPath", origRel)
                        put("processedPath", procRel)
                        put("filter", page.filter.name)
                        put("rotationDegrees", page.rotationDegrees)
                    })
                }
                portableJson.put(JSONObject().apply {
                    put("id", doc.id)
                    put("name", doc.name)
                    put("createdAt", doc.createdAt)
                    put("pages", pagesArr)
                })
            }

            context.contentResolver.openOutputStream(outputUri)?.use { out ->
                ZipOutputStream(out.buffered()).use { zos ->
                    zos.putNextEntry(ZipEntry("metadata.json"))
                    zos.write(portableJson.toString().toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    filesToPack.forEach { (relPath, file) ->
                        zos.putNextEntry(ZipEntry(relPath))
                        FileInputStream(file).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            } ?: return BackupResult(success = false, docCount = 0, error = "Could not open destination file")

            BackupResult(success = true, docCount = docs.size)
        } catch (e: Exception) {
            e.printStackTrace()
            BackupResult(success = false, docCount = 0, error = e.localizedMessage ?: "Backup failed")
        }
    }

    fun importBackup(inputUri: Uri): RestoreResult {
        return try {
            var metadataText: String? = null
            val docsCanonical = docsDir.canonicalFile

            context.contentResolver.openInputStream(inputUri)?.use { input ->
                ZipInputStream(input.buffered()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val entryName = entry.name.replace('\\', '/')
                            if (entryName == "metadata.json") {
                                metadataText = zis.bufferedReader(Charsets.UTF_8).readText()
                            } else if (!entryName.startsWith("/") && !entryName.contains("..")) {
                                val targetFile = File(docsCanonical, entryName).canonicalFile
                                if (targetFile.path.startsWith(docsCanonical.path + File.separator)) {
                                    targetFile.parentFile?.mkdirs()
                                    if (!targetFile.exists()) {
                                        FileOutputStream(targetFile).use { fos -> zis.copyTo(fos) }
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: return RestoreResult(success = false, restoredCount = 0, skippedCount = 0, error = "Could not open backup file")

            val rawJson = metadataText
                ?: return RestoreResult(success = false, restoredCount = 0, skippedCount = 0, error = "Invalid backup: metadata.json missing")

            val json = JSONArray(rawJson)
            val existingDocs = loadDocuments().toMutableList()
            val existingIds = existingDocs.map { it.id }.toMutableSet()
            var restored = 0
            var skipped = 0

            for (i in 0 until json.length()) {
                val obj = json.getJSONObject(i)
                val docId = obj.getString("id")
                if (docId in existingIds) {
                    skipped++
                    continue
                }
                val pagesArr = obj.getJSONArray("pages")
                val pages = mutableListOf<ScannedPage>()
                for (j in 0 until pagesArr.length()) {
                    val pObj = pagesArr.getJSONObject(j)
                    val origFile = resolveDocFile(pObj.getString("originalPath"), docId)
                    val procFile = resolveDocFile(pObj.getString("processedPath"), docId)
                    val resolvedOrig = if (origFile.exists()) origFile else procFile
                    val resolvedProc = if (procFile.exists()) procFile else origFile
                    if (resolvedOrig.exists()) {
                        val filterName = pObj.optString("filter", ScanFilter.MAGIC_COLOR.name)
                        val filter = runCatching { ScanFilter.valueOf(filterName) }
                            .getOrDefault(ScanFilter.MAGIC_COLOR)
                        pages.add(
                            ScannedPage(
                                id = pObj.getString("id"),
                                originalPath = resolvedOrig.absolutePath,
                                processedPath = resolvedProc.absolutePath,
                                filter = filter,
                                rotationDegrees = pObj.optInt("rotationDegrees", 0)
                            )
                        )
                    }
                }
                if (pages.isNotEmpty()) {
                    existingDocs.add(
                        ScannedDocument(
                            id = docId,
                            name = obj.getString("name"),
                            createdAt = obj.getLong("createdAt"),
                            pages = pages
                        )
                    )
                    existingIds.add(docId)
                    restored++
                }
            }

            if (restored > 0) {
                saveDocuments(existingDocs.sortedByDescending { it.createdAt })
            }
            RestoreResult(success = true, restoredCount = restored, skippedCount = skipped)
        } catch (e: Exception) {
            e.printStackTrace()
            RestoreResult(
                success = false,
                restoredCount = 0,
                skippedCount = 0,
                error = e.localizedMessage ?: "Restore failed"
            )
        }
    }

    private fun toRelativeDocPath(file: File, docId: String, docsCanonicalPrefix: String): String {
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return if (canonical.startsWith(docsCanonicalPrefix)) {
            canonical.removePrefix(docsCanonicalPrefix).replace('\\', '/')
        } else {
            "$docId/${file.name}"
        }
    }

    private fun resolveDocFile(storedPath: String, docId: String): File {
        val normalized = storedPath.replace('\\', '/')
        val marker = "/docs/"
        val relative = when {
            normalized.contains(marker) -> normalized.substringAfterLast(marker)
            !normalized.startsWith("/") && !normalized.contains("..") -> normalized
            else -> "$docId/${File(normalized).name}"
        }
        return File(docsDir, relative)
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
