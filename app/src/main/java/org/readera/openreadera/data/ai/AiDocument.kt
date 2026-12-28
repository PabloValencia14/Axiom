package org.readera.openreadera.data.ai

data class AiAnnotation(val page: Int, val text: String, val note: String)

data class AiOutlineEntry(val title: String, val page: Int, val level: Int)

/** What the assistant may read from the open document. Pages are zero-based. */
interface AiDocument {
    val editablePdf: Boolean get() = false
    val title: String
    val author: String
    val pageCount: Int
    val currentPage: Int

    /** Text stored in the document; blank for scanned pages. */
    suspend fun embeddedText(page: Int): String

    /** Embedded text or, for scanned pages, on-device OCR. */
    suspend fun readableText(page: Int): String

    suspend fun pageJpeg(page: Int): ByteArray?
    suspend fun outline(): List<AiOutlineEntry>
    fun annotations(): List<AiAnnotation>
}
