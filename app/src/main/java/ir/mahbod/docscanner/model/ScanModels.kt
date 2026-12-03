package ir.mahbod.docscanner.model

enum class ScanFilter(val label: String) {
    ORIGINAL("Original"),
    MAGIC_COLOR("Magic Color"),
    GRAYSCALE("Grayscale"),
    BW("B&W"),
    HIGH_CONTRAST("Contrast")
}

data class ScannedPage(
    val id: String,
    val originalPath: String,
    val processedPath: String,
    val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val rotationDegrees: Int = 0
)

data class ScannedDocument(
    val id: String,
    val name: String,
    val createdAt: Long,
    val pages: List<ScannedPage>
)
