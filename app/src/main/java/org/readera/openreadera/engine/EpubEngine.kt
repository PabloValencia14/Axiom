package org.readera.openreadera.engine

import android.graphics.drawable.BitmapDrawable
import android.graphics.text.LineBreaker
import android.graphics.*
import android.text.Html
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import android.text.style.ImageSpan
import android.util.Log
import org.readera.openreadera.engine.lineBounds
import org.readera.openreadera.engine.pageTextLayout
import java.io.File
import java.util.zip.ZipFile

class EpubEngine : DocumentEngine {

    companion object {
        private const val TAG = "EpubEngine"
        private const val MAX_IMAGE_WIDTH = 1080
        private const val MAX_IMAGE_HEIGHT = 1400
        private const val MAX_IMAGE_ENTRY_BYTES = 12L * 1024 * 1024
        private const val MAX_TOTAL_IMAGE_BYTES = 24L * 1024 * 1024
        private const val MAX_BOOK_IMAGES = 120
    }

    override val isAvailable: Boolean = true
    override val engineName: String = "Axiom EPUB Core"

    data class Chapter(
        val id: String,
        val href: String,
        val title: String,
        val cleanText: String,
        val styledText: Spanned = SpannableStringBuilder(cleanText)
    )

    data class EpubPage(
        val chapterIndex: Int,
        val chapterTitle: String,
        val pageNumber: Int,
        val startOffset: Int,
        val endOffset: Int
    )

    private var zipFile: ZipFile? = null
    private var opfDir: String = ""
    private var bookTitle: String = ""
    private var bookAuthor: String = ""
    private val chapters = mutableListOf<Chapter>()
    private val pages = mutableListOf<EpubPage>()
    private val targets = mutableListOf<Triple<ChapterLink,Int,Int>>()
    private val outlineItems = mutableListOf<OutlineItem>()
    private val chapterBitmaps = mutableListOf<Bitmap>()
    private var totalImageBytes = 0L

    override fun open(path: String, password: String?): Boolean {
        close()
        var zip: ZipFile? = null
        var openedSuccessfully = false
        try {
            val file = File(path)
            if (!file.exists() || !file.canRead()) {
                Log.e(TAG, "File cannot be read: $path")
                return false
            }

            zip = ZipFile(file)
            val budget = EpubReadBudget()
            budget.checkArchive(zip)

            // 1. Locate rootfile from META-INF/container.xml
            val containerEntry = zip.getEntry("META-INF/container.xml")
            if (containerEntry == null) {
                Log.e(TAG, "Not a valid EPUB: META-INF/container.xml missing")
                return false
            }

            val containerXml = budget.readText(zip, containerEntry)
            val opfPath = extractOpfPath(containerXml)
            if (opfPath.isEmpty()) {
                Log.e(TAG, "Failed to resolve OPF path from container")
                return false
            }

            opfDir = if (opfPath.contains("/")) opfPath.substringBeforeLast("/") + "/" else ""

            // 2. Parse OPF package file
            val opfEntry = zip.getEntry(opfPath) ?: zip.getEntry(opfPath.removePrefix("/"))
            if (opfEntry == null) {
                Log.e(TAG, "OPF entry not found: $opfPath")
                return false
            }

            val opfXml = budget.readText(zip, opfEntry)
            parseOpf(opfXml, zip, budget)

            // 3. Paginate book content
            paginate()

            if (pages.isEmpty() && chapters.isEmpty()) return false
            zipFile = zip
            openedSuccessfully = true
            Log.i(TAG, "EPUB opened successfully: '$bookTitle' by '$bookAuthor'. Chapters: ${chapters.size}, Pages: ${pages.size}")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Error opening EPUB $path", e)
            return false
        } finally {
            if (!openedSuccessfully) {
                try {
                    zip?.close()
                } catch (_: Exception) {}
                close()
            }
        }
    }

    private fun extractOpfPath(containerXml: String): String {
        val match = Regex("""full-path\s*=\s*["']([^"']+)["']""").find(containerXml)
        return match?.groupValues?.get(1) ?: "OEBPS/content.opf"
    }

    private fun parseOpf(opfXml: String, zip: ZipFile, budget: EpubReadBudget) {
        // Extract metadata
        val titleMatch = Regex("""<dc:title[^>]*>(.*?)</dc:title>""", RegexOption.DOT_MATCHES_ALL).find(opfXml)
        bookTitle = titleMatch?.groupValues?.get(1)?.trim() ?: "Sin título"

        val creatorMatch = Regex("""<dc:creator[^>]*>(.*?)</dc:creator>""", RegexOption.DOT_MATCHES_ALL).find(opfXml)
        bookAuthor = creatorMatch?.groupValues?.get(1)?.trim() ?: "Autor desconocido"

        // Extract manifest items: id -> href
        val manifestMap = mutableMapOf<String, String>()
        val itemRegex = Regex("""<item\s+[^>]*id\s*=\s*["']([^"']+)["'][^>]*href\s*=\s*["']([^"']+)["']|<item\s+[^>]*href\s*=\s*["']([^"']+)["'][^>]*id\s*=\s*["']([^"']+)["']""")
        itemRegex.findAll(opfXml).forEach { match ->
            budget.addManifestItem()
            val id = match.groups[1]?.value ?: match.groups[4]?.value
            val href = match.groups[2]?.value ?: match.groups[3]?.value
            if (id != null && href != null) {
                manifestMap[id] = href
            }
        }

        // Extract spine items in order
        val spineItems = mutableListOf<String>()
        val spineMatch = Regex("""<spine[^>]*>(.*?)</spine>""", RegexOption.DOT_MATCHES_ALL).find(opfXml)
        if (spineMatch != null) {
            val itemrefRegex = Regex("""<itemref\s+[^>]*idref\s*=\s*["']([^"']+)["']""")
            itemrefRegex.findAll(spineMatch.groupValues[1]).forEach { ref ->
                budget.addSpineItem()
                spineItems.add(ref.groupValues[1])
            }
        }

        // Load chapters in spine order
        var chapterIndex = 1
        for (idref in spineItems) {
            val relativeHref = manifestMap[idref] ?: continue
            val fullHref = resolveZipPath(opfDir, relativeHref)

            val entry = zip.getEntry(fullHref) ?: zip.getEntry(fullHref.removePrefix("/")) ?: continue
            val rawHtml = budget.readText(zip, entry)
            val styledText = htmlToStyledText(rawHtml, fullHref, zip)
            val cleanText = styledText.toString()

            if (cleanText.isBlank()) continue
            budget.retainText(cleanText)

            // Determine chapter title
            val chapterTitle = extractChapterHeading(rawHtml).orEmpty()
            chapters.add(
                Chapter(
                    id = idref,
                    href = fullHref,
                    title = chapterTitle,
                    cleanText = cleanText,
                    styledText = styledText
                )
            )
            chapterIndex++
        }

        targets.clear()
        val manifest = org.jsoup.Jsoup.parse(opfXml, "", org.jsoup.parser.Parser.xmlParser()).select("manifest item")
        val sources = listOfNotNull(
            manifest.firstOrNull { "nav" in it.attr("properties").split(' ') },
            manifest.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
        )
        val byPath = chapters.withIndex().associate { it.value.href to it.index }
        for (source in sources) {
            val path = resolveZipPath(opfDir, source.attr("href"))
            val entry = zip.getEntry(path) ?: continue
            val links = runCatching { epubLinks(budget.readText(zip,entry)) }.getOrNull() ?: continue
            val base = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val cursors = mutableMapOf<Int,Int>()
            for (link in links) {
                val href = link.href.substringBefore('#')
                val index = byPath[if (href.isEmpty()) path else resolveZipPath(base,href)] ?: continue
                val chapter = chapters[index]
                val start = if ('#' in link.href) chapter.cleanText.indexOf(link.title, cursors[index] ?: 0, true) else 0
                val offset = start.coerceAtLeast(0)
                if (start >= 0) cursors[index] = offset + link.title.length
                targets.add(Triple(link,index,offset))
            }
            if (targets.isNotEmpty()) break
        }
    }

    private fun resolveZipPath(baseDir: String, relativePath: String): String {
        val decoded = try { java.net.URLDecoder.decode(relativePath, "UTF-8") } catch (_: Exception) { relativePath }
        if (baseDir.isEmpty()) return decoded
        val combined = "$baseDir$decoded"
        val parts = combined.split('/')
        val resolved = mutableListOf<String>()
        for (p in parts) {
            if (p == "..") {
                if (resolved.isNotEmpty()) resolved.removeAt(resolved.size - 1)
            } else if (p != "." && p.isNotEmpty()) {
                resolved.add(p)
            }
        }
        return resolved.joinToString("/")
    }

    private fun htmlToStyledText(html: String, chapterHref: String, zip: ZipFile): Spanned {
        val sanitized = html
            .replace(Regex("""<script[^>]*>.*?</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("""<style[^>]*>.*?</style>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("""<head[^>]*>.*?</head>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(
                Regex("""<image\b[^>]*?(?:xlink:href|href)\s*=\s*["']([^"']+)["'][^>]*?/?>""", RegexOption.IGNORE_CASE)
            ) { match -> """<img src="${match.groupValues[1]}"/>""" }

        val chapterDir = if (chapterHref.contains('/')) chapterHref.substringBeforeLast('/') + "/" else ""
        val imageGetter = Html.ImageGetter { source ->
            if (source.isNullOrBlank() ||
                chapterBitmaps.size >= MAX_BOOK_IMAGES ||
                totalImageBytes >= MAX_TOTAL_IMAGE_BYTES
            ) return@ImageGetter null
            val imagePath = resolveZipPath(chapterDir, source.substringBefore('#').substringBefore('?'))
            val imgEntry = zip.getEntry(imagePath) ?: zip.getEntry(imagePath.removePrefix("/")) ?: return@ImageGetter null
            if (imgEntry.size > MAX_IMAGE_ENTRY_BYTES) return@ImageGetter null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(imgEntry).use { BitmapFactory.decodeStream(it, null, bounds) }
                val srcW = bounds.outWidth
                val srcH = bounds.outHeight
                if (srcW <= 0 || srcH <= 0) return@ImageGetter null
                var sample = 1
                while (srcW / sample > MAX_IMAGE_WIDTH || srcH / sample > MAX_IMAGE_HEIGHT) {
                    sample *= 2
                }
                val bmp = zip.getInputStream(imgEntry).use { stream ->
                    BitmapFactory.decodeStream(
                        stream,
                        null,
                        BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                    )
                } ?: return@ImageGetter null
                val bytes = bmp.allocationByteCount.toLong()
                if (totalImageBytes + bytes > MAX_TOTAL_IMAGE_BYTES) {
                    bmp.recycle()
                    return@ImageGetter null
                }
                totalImageBytes += bytes
                chapterBitmaps.add(bmp)
                val fitScale = minOf(
                    1f,
                    MAX_IMAGE_WIDTH.toFloat() / bmp.width.coerceAtLeast(1),
                    MAX_IMAGE_HEIGHT.toFloat() / bmp.height.coerceAtLeast(1)
                )
                val drawW = (bmp.width * fitScale).toInt().coerceAtLeast(1)
                val drawH = (bmp.height * fitScale).toInt().coerceAtLeast(1)
                @Suppress("DEPRECATION")
                BitmapDrawable(bmp).apply { setBounds(0, 0, drawW, drawH) }
            } catch (_: Exception) {
                null
            }
        }

        val parsed = Html.fromHtml(sanitized, Html.FROM_HTML_MODE_LEGACY, imageGetter, null)
        return normalizeSpannedWhitespace(parsed)
    }

    private fun normalizeSpannedWhitespace(spanned: Spanned): Spanned {
        val builder = SpannableStringBuilder(spanned)
        // Html.fromHtml inserts U+FFFC for images. ImageSpan still draws over the
        // placeholder, while plain text consumers otherwise expose the glyph.
        for (index in 0 until builder.length) {
            if (builder[index] == '\uFFFC') {
                val spans = builder.getSpans(index, index + 1, Any::class.java).map { span ->
                    span to intArrayOf(
                        builder.getSpanStart(span),
                        builder.getSpanEnd(span),
                        builder.getSpanFlags(span)
                    )
                }
                builder.replace(index, index + 1, "\u200B")
                spans.forEach { saved ->
                    val (span, positions) = saved
                    val start = positions[0]
                    val end = positions[1]
                    val flags = positions[2]
                    if (start >= 0 && end <= builder.length && end > start) builder.setSpan(span, start, end, flags)
                }
            }
        }
        // Trim leading/trailing whitespace while keeping spans aligned.
        var start = 0
        while (start < builder.length && builder[start].isWhitespace()) start++
        if (start > 0) builder.delete(0, start)
        var end = builder.length
        while (end > 0 && builder[end - 1].isWhitespace()) end--
        if (end < builder.length) builder.delete(end, builder.length)

        // Collapse 3+ consecutive newlines down to a double newline paragraph break.
        var i = 0
        var consecutiveNewlines = 0
        while (i < builder.length) {
            if (builder[i] == '\n') {
                consecutiveNewlines++
                if (consecutiveNewlines > 2) {
                    builder.delete(i, i + 1)
                    continue
                }
            } else if (builder[i] != '\r') {
                consecutiveNewlines = 0
            }
            i++
        }
        return builder
    }

    private fun extractChapterHeading(html: String): String? {
        val hMatch = Regex("""<h[1-4][^>]*>(.*?)</h[1-4]>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)
        if (hMatch != null) {
            val title = Html.fromHtml(hMatch.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
                .replace(Regex("""\s+"""), " ").trim()
            if (title.isNotEmpty() && title.length < 80 && !title.contains("Project Gutenberg", true)) {
                return title
            }
        }
        val pMatch = Regex("""<p[^>]*class="[^"]*(?:chapter|title|heading)[^"]*"[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)
        if (pMatch != null) {
            val title = Html.fromHtml(pMatch.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
                .replace(Regex("""\s+"""), " ").trim()
            if (title.isNotEmpty() && title.length < 80 && !title.contains("Project Gutenberg", true)) {
                return title
            }
        }
        return null
    }

    private var currentOptions = RenderOptions()

    private val layoutCache = android.util.LruCache<String, StaticLayout>(60)
    private val textLayoutCache = PageTextLayoutCache()

    override fun applyOptions(options: RenderOptions): Int {
        if (options != currentOptions) textLayoutCache.evictAll()
        val fontSizeChanged = options.fontSizeSp != currentOptions.fontSizeSp
        val fontFamilyChanged = options.fontFamily != currentOptions.fontFamily
        val fontBoldChanged = options.fontBold != currentOptions.fontBold
        val lineSpacingChanged = options.lineSpacing != currentOptions.lineSpacing
        val marginChanged = options.marginHorizontalDp != currentOptions.marginHorizontalDp
        val ratioChanged = kotlin.math.abs(options.targetAspectRatio - currentOptions.targetAspectRatio) > 0.02f
        val themeChanged = options.nightMode != currentOptions.nightMode ||
                options.oledMode != currentOptions.oledMode ||
                options.twilightMode != currentOptions.twilightMode ||
                options.consoleMode != currentOptions.consoleMode

        currentOptions = options.copy()

        if (themeChanged) {
            layoutCache.evictAll()
        }

        if (fontSizeChanged || fontFamilyChanged || fontBoldChanged || lineSpacingChanged || marginChanged || ratioChanged || pages.isEmpty()) {
            layoutCache.evictAll()
            paginate()
        }
        return getPageCount()
    }

    private fun getDimensions(): Pair<Float, Float> {
        val targetRatio = if (currentOptions.targetAspectRatio > 0.2f) currentOptions.targetAspectRatio else (1600f / 1200f)
        val w = 1400f
        val h = (w * targetRatio).coerceIn(400f, 4200f)
        return Pair(w, h)
    }

    private fun paginate() {
        pages.clear()
        val (w, h) = getDimensions()
        val marginX = (currentOptions.marginHorizontalDp * (w / 400f)).coerceIn(32f, 160f)
        val marginTop = (h * 0.045f).coerceIn(36f, 85f)
        val marginBottom = (h * 0.05f).coerceIn(40f, 90f)
        val contentWidth = maxOf(200, (w - (marginX * 2)).toInt())
        val bodyStartY = marginTop + 36f
        val availableHeight = (h - bodyStartY - marginBottom).coerceAtLeast(300f)

        val scaledFontSize = (currentOptions.fontSizeSp * (w / 700f)).coerceIn(22f, 60f)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.BLACK
            textSize = scaledFontSize
            typeface = Typeface.create(
                when (currentOptions.fontFamily.lowercase()) {
                    "serif" -> Typeface.SERIF
                    "monospace" -> Typeface.MONOSPACE
                    "cursive" -> Typeface.create("cursive", Typeface.NORMAL)
                    else -> Typeface.SANS_SERIF
                },
                if (currentOptions.fontBold) Typeface.BOLD else Typeface.NORMAL
            )
        }

        var pageNum = 0
        for ((chIdx, chapter) in chapters.withIndex()) {
            val text = chapter.cleanText
            val styled = chapter.styledText
            if (text.isBlank()) continue

            try {
                val fullLayout = StaticLayout.Builder.obtain(
                    styled,
                    0,
                    styled.length,
                    textPaint,
                    contentWidth
                )
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, currentOptions.lineSpacing)
                    .setIncludePad(false)
                    .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                    .build()

                val boundaries = (if (targets.isEmpty()) textChapters(text).map { it.first }
                    else targets.filter { it.second == chIdx }.map { it.third })
                    .filter { it > 0 }.map { fullLayout.getLineForOffset(it) }.toSet()
                val totalLines = fullLayout.lineCount
                var currentLine = 0

                while (currentLine < totalLines) {
                    val lineTop = fullLayout.getLineTop(currentLine)
                    var lastLine = currentLine
                    while (lastLine + 1 < totalLines && lastLine + 1 !in boundaries && (fullLayout.getLineBottom(lastLine + 1) - lineTop) <= availableHeight) {
                        lastLine++
                    }
                    val startChar = fullLayout.getLineStart(currentLine)
                    val endChar = fullLayout.getLineEnd(lastLine)
                    val rawChunk = text.substring(startChar, endChar)
                    val pageChunk = rawChunk.trim()
                    if (pageChunk.isNotEmpty()) {
                        val contentStart = startChar + rawChunk.indexOf(pageChunk).coerceAtLeast(0)
                        pages.add(EpubPage(chIdx, chapter.title, pageNum++, contentStart, contentStart + pageChunk.length))
                    }
                    currentLine = lastLine + 1
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error paginating chapter $chIdx", e)
                var end = minOf(1200, text.length)
                if (end < text.length && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
                pages.add(EpubPage(chIdx, chapter.title, pageNum++, 0, end))
            }
        }

        if (pages.isEmpty()) {
            pages.add(EpubPage(-1, bookTitle, 0, 0, 0))
        }

        // Adjust outline items to point to actual first page of each chapter
        outlineItems.clear()
        val pageGroups = pages.indices.groupBy { pages[it].chapterIndex }
        for ((link, index, offset) in targets) {
            val group = pageGroups[index] ?: continue
            val page = group.lastOrNull { pages[it].startOffset <= offset } ?: group.first()
            outlineItems.add(OutlineItem(link.title, page, link.depth))
        }
        if (outlineItems.isEmpty()) {
            for ((index, chapter) in chapters.withIndex()) {
                val group = pageGroups[index] ?: continue
                val headings = textChapters(chapter.cleanText)
                if (headings.isEmpty() && chapter.title.isNotBlank()) outlineItems.add(OutlineItem(chapter.title, group.first()))
                for ((offset,title) in headings) {
                    outlineItems.add(OutlineItem(title,group.lastOrNull { pages[it].startOffset <= offset } ?: group.first()))
                }
            }
        }
        outlineItems.sortBy { it.page }
    }

    private fun pageText(page: EpubPage): String {
        val chapter = chapters.getOrNull(page.chapterIndex) ?: return ""
        val start = page.startOffset.coerceIn(0, chapter.cleanText.length)
        val end = page.endOffset.coerceIn(start, chapter.cleanText.length)
        return chapter.cleanText.substring(start, end)
    }

    private fun pageStyledText(page: EpubPage): CharSequence {
        val chapter = chapters.getOrNull(page.chapterIndex) ?: return ""
        val start = page.startOffset.coerceIn(0, chapter.styledText.length)
        val end = page.endOffset.coerceIn(start, chapter.styledText.length)
        return chapter.styledText.subSequence(start, end)
    }

    override fun getPageCount(): Int = maxOf(1, pages.size)

    override fun getPageTextRange(pageIndex: Int): PageTextRange? {
        val page = pages.getOrNull(pageIndex) ?: return null
        return if (page.chapterIndex >= 0) {
            PageTextRange(page.chapterIndex, page.startOffset, page.endOffset)
        } else {
            null
        }
    }

    override fun getPageSize(pageIndex: Int): PageSize {
        val (w, h) = getDimensions()
        return PageSize(w, h)
    }

    override fun renderPage(pageIndex: Int, targetBitmap: Bitmap, options: RenderOptions): Boolean =
        renderPageInternal(pageIndex, null, targetBitmap, options)

    override fun renderPageRegion(
        pageIndex: Int,
        region: RectF,
        targetBitmap: Bitmap,
        options: RenderOptions
    ): Boolean = renderPageInternal(pageIndex, region, targetBitmap, options)

    private fun renderPageInternal(
        pageIndex: Int,
        region: RectF?,
        targetBitmap: Bitmap,
        options: RenderOptions
    ): Boolean {
        val page = pages.getOrNull(pageIndex) ?: pages.firstOrNull() ?: return false

        // Color palette based on theme
        val (bgColor, _, headerColor) = when {
            options.consoleMode -> Triple(Color.parseColor("#001400"), Color.parseColor("#00FF66"), Color.parseColor("#00CC52"))
            options.oledMode -> Triple(Color.parseColor("#000000"), Color.parseColor("#E4E4E4"), Color.parseColor("#888888"))
            options.nightMode -> Triple(Color.parseColor("#1A1A1A"), Color.parseColor("#D4D4D4"), Color.parseColor("#888888"))
            options.twilightMode -> Triple(Color.parseColor("#FBF0D9"), Color.parseColor("#3C2E1E"), Color.parseColor("#7A5D3E"))
            else -> Triple(Color.parseColor("#FFFFFF"), Color.parseColor("#181818"), Color.parseColor("#666666"))
        }

        val canvas = Canvas(targetBitmap)
        canvas.drawColor(bgColor)

        val (pageWidth, pageHeight) = getDimensions()
        val w = pageWidth.toInt()
        val h = pageHeight.toInt()
        if (region != null) {
            val left = region.left.coerceIn(0f, 1f)
            val top = region.top.coerceIn(0f, 1f)
            val right = region.right.coerceIn(left, 1f)
            val bottom = region.bottom.coerceIn(top, 1f)
            val rw = right - left
            val rh = bottom - top
            if (rw <= 0.001f || rh <= 0.001f) return false
            canvas.scale(targetBitmap.width / (rw * pageWidth), targetBitmap.height / (rh * pageHeight))
            canvas.translate(-left * pageWidth, -top * pageHeight)
        } else {
            canvas.scale(targetBitmap.width / pageWidth, targetBitmap.height / pageHeight)
        }
        val scale = w / 1400f

        val marginX = (options.marginHorizontalDp * (1400f / 400f)).coerceIn(32f, 160f) * scale
        val marginTop = (h * 0.045f).coerceIn(36f * scale, 85f * scale)
        val marginBottom = (h * 0.05f).coerceIn(40f * scale, 90f * scale)
        val bodyStartY = marginTop + (36f * scale)

        if (drawCoverPage(canvas, page, w, h)) return true

        // Header / Chapter Title
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = headerColor
            textSize = ((options.fontSizeSp * 0.72f) * (1400f / 700f)).coerceIn(18f, 45f) * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val headerText = if (page.chapterTitle.length > 40) {
            page.chapterTitle.take(38) + "…"
        } else {
            page.chapterTitle
        }
        if (headerText.isNotBlank()) canvas.drawText(headerText, marginX, marginTop, headerPaint)

        // Divider line
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = headerColor
            alpha = 45
            strokeWidth = 2f * scale
        }
        if (headerText.isNotBlank()) {
            canvas.drawLine(marginX, marginTop + 12f * scale, w - marginX, marginTop + 12f * scale, linePaint)
        }

        // Body Text
        val staticLayout = getPageTextLayout(pageIndex, page, w, options)

        canvas.save()
        canvas.translate(marginX, bodyStartY)
        staticLayout.draw(canvas)
        canvas.restore()

        // Page Number at bottom
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = headerColor
            textSize = ((options.fontSizeSp * 0.7f) * (1400f / 700f)).coerceIn(16f, 40f) * scale
            textAlign = Paint.Align.CENTER
        }
        val footerText = "${pageIndex + 1} / ${pages.size}"
        canvas.drawText(footerText, w / 2f, h - (marginBottom * 0.45f), footerPaint)

        return true
    }

    /** Draw a page containing only a single image as a centered, page-fitted cover. */
    private fun drawCoverPage(canvas: Canvas, page: EpubPage, width: Int, height: Int): Boolean {
        val styled = pageStyledText(page) as? Spanned ?: return false
        val imageSpans = styled.getSpans(0, styled.length, ImageSpan::class.java)
        val visibleText = styled.toString().replace('\uFFFC', ' ').replace("\u200B", "").trim()
        if (imageSpans.size != 1 || visibleText.isNotEmpty()) return false

        val drawable = imageSpans.first().drawable as? BitmapDrawable ?: return false
        val sourceWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: return false
        val sourceHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: return false
        val fit = minOf(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
        val drawWidth = (sourceWidth * fit).toInt().coerceAtLeast(1)
        val drawHeight = (sourceHeight * fit).toInt().coerceAtLeast(1)
        val left = (width - drawWidth) / 2
        val top = (height - drawHeight) / 2

        canvas.drawBitmap(
            drawable.bitmap, null,
            android.graphics.Rect(left, top, left + drawWidth, top + drawHeight),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        return true
    }
    override fun getPageTextLineBounds(pageIndex: Int): List<RectF> = getPageTextLayout(pageIndex).lineBounds()

    override fun getPageTextLayout(pageIndex: Int): PageTextLayout {
        textLayoutCache.get(pageIndex)?.let { return it }
        val page = pages.getOrNull(pageIndex) ?: return PageTextLayout("", emptyList())
        val (pageWidth, pageHeight) = getDimensions()
        val options = currentOptions
        val scale = pageWidth / 1400f
        val marginX = (options.marginHorizontalDp * (1400f / 400f)).coerceIn(32f, 160f) * scale
        val marginTop = (pageHeight * 0.045f).coerceIn(36f * scale, 85f * scale)
        val text = pageText(page)
        return getPageTextLayout(pageIndex, page, pageWidth.toInt(), options)
            .pageTextLayout(text, pageWidth, pageHeight, marginX, marginTop + 36f * scale)
            .also { textLayoutCache.put(pageIndex, it) }
    }

    private fun getPageTextLayout(
        pageIndex: Int,
        page: EpubPage,
        width: Int,
        options: RenderOptions
    ): StaticLayout {
        val cacheKey = "${pageIndex}_${width}_$options"
        layoutCache.get(cacheKey)?.let { return it }
        val scale = width / 1400f
        val marginX = (options.marginHorizontalDp * (1400f / 400f)).coerceIn(32f, 160f) * scale
        val scaledFontSize = (options.fontSizeSp * (1400f / 700f)).coerceIn(22f, 60f) * scale
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = when {
                options.consoleMode -> Color.parseColor("#00FF66")
                options.oledMode -> Color.parseColor("#E4E4E4")
                options.nightMode -> Color.parseColor("#D4D4D4")
                options.twilightMode -> Color.parseColor("#3C2E1E")
                else -> Color.parseColor("#181818")
            }
            textSize = scaledFontSize
            typeface = Typeface.create(
                when (options.fontFamily.lowercase()) {
                    "serif" -> Typeface.SERIF
                    "monospace" -> Typeface.MONOSPACE
                    "cursive" -> Typeface.create("cursive", Typeface.NORMAL)
                    else -> Typeface.SANS_SERIF
                },
                if (options.fontBold) Typeface.BOLD else Typeface.NORMAL
            )
        }
        val styled = pageStyledText(page)
        val displayText: CharSequence = if (options.bionicReading) applyBionicReading(styled) else styled
        val contentWidth = maxOf(200, (width - (marginX * 2)).toInt())
        return StaticLayout.Builder.obtain(displayText, 0, displayText.length, textPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, options.lineSpacing)
            .setIncludePad(false)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
            .build()
            .also { layoutCache.put(cacheKey, it) }
    }

    override fun getPageText(pageIndex: Int): String {
        val page = pages.getOrNull(pageIndex) ?: return ""
        return pageText(page)
    }

    override fun getOutline(): List<OutlineItem> = outlineItems

    override fun search(query: String): List<SearchResult> {
        if (query.isBlank()) return emptyList()
        val results = mutableListOf<SearchResult>()
        for ((idx, page) in pages.withIndex()) {
            val text = pageText(page)
            var index = text.indexOf(query, 0, ignoreCase = true)
            while (index != -1 && results.size < 50) {
                val start = maxOf(0, index - 35)
                val end = minOf(text.length, index + query.length + 35)
                val snippet = "…" + text.substring(start, end).replace('\n', ' ') + "…"
                results.add(SearchResult(page = idx, snippet = snippet))
                index = text.indexOf(query, index + query.length, ignoreCase = true)
            }
        }
        return results
    }

    private fun applyBionicReading(text: CharSequence): CharSequence {
        val spannable = SpannableStringBuilder(text)
        val plain = text.toString()
        val wordRegex = Regex("""\b\w+\b""")
        for (match in wordRegex.findAll(plain)) {
            val word = match.value
            val start = match.range.first
            val boldLen = when (word.length) {
                1 -> 1
                2, 3 -> 1
                else -> (word.length + 1) / 2
            }
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                start,
                start + boldLen,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return spannable
    }

    override fun close() {
        try {
            zipFile?.close()
        } catch (_: Exception) {}
        zipFile = null
        opfDir = ""
        bookTitle = ""
        bookAuthor = ""
        layoutCache.evictAll()
        textLayoutCache.evictAll()
        targets.clear()
        chapters.clear()
        pages.clear()
        outlineItems.clear()
        chapterBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        chapterBitmaps.clear()
        totalImageBytes = 0L
    }
}
