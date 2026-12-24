package org.readera.openreadera.engine

import android.graphics.*
import android.util.Log
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class CbzEngine : DocumentEngine {

    companion object {
        private const val TAG = "CbzEngine"
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    }

    override val isAvailable: Boolean = true
    override val engineName: String = "Axiom CBZ/Comic Core"

    private val zipLock = Any()
    private var zipFile: ZipFile? = null
    private val imageEntries = mutableListOf<ZipEntry>()
    private val pageSizes = mutableMapOf<Int, PageSize>()

    override fun open(path: String, password: String?): Boolean = synchronized(zipLock) {
        try {
            zipFile?.close()
        } catch (_: Exception) {}
        zipFile = null
        pageSizes.clear()
        imageEntries.clear()
        try {
            val file = File(path)
            if (!file.exists() || !file.canRead()) return@synchronized false

            val zip = ZipFile(file)
            zipFile = zip

            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory) {
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    if (ext in IMAGE_EXTENSIONS && !entry.name.startsWith("__MACOSX")) {
                        imageEntries.add(entry)
                    }
                }
            }

            imageEntries.sortWith(compareBy(NaturalOrder) { it.name })

            imageEntries.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Error opening CBZ archive: $path", e)
            false
        }
    }

    override fun getPageCount(): Int = synchronized(zipLock) { maxOf(1, imageEntries.size) }

    override fun getPageSize(pageIndex: Int): PageSize = synchronized(zipLock) {
        pageSizes[pageIndex]?.let { return@synchronized it }
        val entry = imageEntries.getOrNull(pageIndex) ?: return@synchronized PageSize(1200f, 1800f)
        val zip = zipFile ?: return@synchronized PageSize(1200f, 1800f)

        val size = try {
            zip.getInputStream(entry).use { stream ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    PageSize(opts.outWidth.toFloat(), opts.outHeight.toFloat())
                } else {
                    PageSize(1200f, 1800f)
                }
            }
        } catch (_: Exception) {
            PageSize(1200f, 1800f)
        }
        pageSizes[pageIndex] = size
        size
    }

    override fun renderPage(pageIndex: Int, targetBitmap: Bitmap, options: RenderOptions): Boolean = synchronized(zipLock) {
        val entry = imageEntries.getOrNull(pageIndex) ?: return@synchronized false
        val zip = zipFile ?: return@synchronized false

        var decodedBitmap: Bitmap? = null
        try {
            val pageSize = pageSizes[pageIndex] ?: run {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@synchronized false
                PageSize(bounds.outWidth.toFloat(), bounds.outHeight.toFloat()).also {
                    pageSizes[pageIndex] = it
                }
            }
            val sourceWidth = pageSize.width.toInt()
            val sourceHeight = pageSize.height.toInt()

            val decodeScale = minOf(
                targetBitmap.width.toFloat() / sourceWidth,
                targetBitmap.height.toFloat() / sourceHeight
            )
            val requiredWidth = sourceWidth * decodeScale
            val requiredHeight = sourceHeight * decodeScale
            var sampleSize = 1
            while (sourceWidth / (sampleSize * 2) >= requiredWidth &&
                sourceHeight / (sampleSize * 2) >= requiredHeight
            ) {
                sampleSize *= 2
            }

            val bitmap = zip.getInputStream(entry).use { stream ->
                BitmapFactory.decodeStream(
                    stream,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = targetBitmap.config ?: Bitmap.Config.ARGB_8888
                    }
                )
            } ?: return@synchronized false
            decodedBitmap = bitmap

            val canvas = Canvas(targetBitmap)
            val bgColor = when {
                options.oledMode -> Color.BLACK
                options.nightMode -> Color.parseColor("#121212")
                else -> Color.WHITE
            }
            canvas.drawColor(bgColor)

            val srcW = bitmap.width.toFloat()
            val srcH = bitmap.height.toFloat()
            val dstW = targetBitmap.width.toFloat()
            val dstH = targetBitmap.height.toFloat()

            // Fit inside dst keeping aspect ratio; zoom is handled on GPU plus region tiles.
            val scale = minOf(dstW / srcW, dstH / srcH)
            val fitW = srcW * scale
            val fitH = srcH * scale

            val left = (dstW - fitW) / 2f
            val top = (dstH - fitH) / 2f

            val destRect = RectF(left, top, left + fitW, top + fitH)
            val paint = createComicPaint(options)

            canvas.drawBitmap(bitmap, null, destRect, paint)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error rendering CBZ page $pageIndex", e)
            false
        } finally {
            decodedBitmap?.recycle()
        }
    }

    override fun renderPageRegion(
        pageIndex: Int,
        region: RectF,
        targetBitmap: Bitmap,
        options: RenderOptions
    ): Boolean = synchronized(zipLock) {
        val entry = imageEntries.getOrNull(pageIndex) ?: return@synchronized false
        val zip = zipFile ?: return@synchronized false
        val left = region.left.coerceIn(0f, 1f)
        val top = region.top.coerceIn(0f, 1f)
        val right = region.right.coerceIn(left, 1f)
        val bottom = region.bottom.coerceIn(top, 1f)
        if (right - left <= 0.001f || bottom - top <= 0.001f) return@synchronized false

        var decoder: BitmapRegionDecoder? = null
        var decoded: Bitmap? = null
        try {
            @Suppress("DEPRECATION")
            decoder = zip.getInputStream(entry).use { stream ->
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(stream)
                } else {
                    BitmapRegionDecoder.newInstance(stream, false)
                }
            } ?: return@synchronized false

            val imgW = decoder.width
            val imgH = decoder.height
            if (imgW <= 0 || imgH <= 0) return@synchronized false
            pageSizes.putIfAbsent(pageIndex, PageSize(imgW.toFloat(), imgH.toFloat()))

            val srcRect = Rect(
                (left * imgW).toInt().coerceIn(0, imgW - 1),
                (top * imgH).toInt().coerceIn(0, imgH - 1),
                kotlin.math.ceil((right * imgW).toDouble()).toInt().coerceIn(1, imgW),
                kotlin.math.ceil((bottom * imgH).toDouble()).toInt().coerceIn(1, imgH)
            )
            if (srcRect.width() <= 0 || srcRect.height() <= 0) return@synchronized false

            var sampleSize = 1
            while (srcRect.width() / (sampleSize * 2) >= targetBitmap.width &&
                srcRect.height() / (sampleSize * 2) >= targetBitmap.height
            ) {
                sampleSize *= 2
            }

            decoded = decoder.decodeRegion(
                srcRect,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = targetBitmap.config ?: Bitmap.Config.ARGB_8888
                }
            ) ?: return@synchronized false

            val canvas = Canvas(targetBitmap)
            val bgColor = when {
                options.oledMode -> Color.BLACK
                options.nightMode -> Color.parseColor("#121212")
                else -> Color.WHITE
            }
            canvas.drawColor(bgColor)
            val destRect = RectF(0f, 0f, targetBitmap.width.toFloat(), targetBitmap.height.toFloat())
            canvas.drawBitmap(decoded, null, destRect, createComicPaint(options))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Region decode unavailable for CBZ page $pageIndex: ${e.javaClass.simpleName}")
            false
        } finally {
            decoded?.recycle()
            decoder?.recycle()
        }
    }

    private fun createComicPaint(options: RenderOptions): Paint =
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            if (options.nightMode || options.oledMode) {
                colorFilter = ColorMatrixColorFilter(
                    ColorMatrix(
                        floatArrayOf(
                            0.9f, 0f, 0f, 0f, 0f,
                            0f, 0.9f, 0f, 0f, 0f,
                            0f, 0f, 0.9f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
        }

    override fun getPageText(pageIndex: Int): String {
        return ""
    }

    override fun getOutline(): List<OutlineItem> {
        return imageEntries.mapIndexed { idx, entry ->
            val simpleName = entry.name.substringAfterLast('/')
            OutlineItem(title = "Página ${idx + 1} ($simpleName)", page = idx)
        }
    }

    override fun search(query: String): List<SearchResult> = emptyList()

    override fun close() = synchronized(zipLock) {
        try {
            zipFile?.close()
        } catch (_: Exception) {}
        zipFile = null
        imageEntries.clear()
        pageSizes.clear()
    }
}
