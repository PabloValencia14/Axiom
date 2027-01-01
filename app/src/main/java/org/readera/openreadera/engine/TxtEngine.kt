package org.readera.openreadera.engine

import android.graphics.text.LineBreaker
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import java.io.File

class TxtEngine : DocumentEngine {

    companion object {
        private const val TAG = "TxtEngine"
        private const val SECTION_CHARS = 64_000
        private val BIONIC_WORD_REGEX = Regex("""\b\w+\b""")
    }

    override val isAvailable: Boolean = true
    override val engineName: String = "Axiom TXT/FB2 Core"

    private data class TextPage(val start: Int, val end: Int)

    private var body: String = ""
    // Replaced as a whole: the UI reads page ranges while a reflow runs in the background.
    @Volatile private var pages: List<TextPage> = emptyList()
    private val outlineItems = mutableListOf<OutlineItem>()
    private var docTitle: String = ""
    private val layoutCache = android.util.LruCache<String, StaticLayout>(24)
    private val textLayoutCache = PageTextLayoutCache()

    override fun open(path: String, password: String?): Boolean {
        close()
        try {
            val file = File(path)
            if (!file.exists() || !file.canRead()) return false

            docTitle = file.nameWithoutExtension.replace('_', ' ')
            body = readBody(file)
            paginate()
            Log.i(TAG, "TXT file loaded with ${pages.size} pages")
            return pages.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "Error opening text document $path", e)
            return false
        }
    }

    private fun readBody(file: File): String {
        val text = StringBuilder()
        TextEncoding.openReader(file).use { reader ->
            val input = CharArray(8192)
            var previousWasReturn = false
            while (true) {
                val count = reader.read(input)
                if (count < 0) break
                for (index in 0 until count) {
                    val char = input[index]
                    if (char == '\r' || (char == '\n' && !previousWasReturn)) text.append('\n')
                    else if (char != '\n') text.append(char)
                    previousWasReturn = char == '\r'
                }
            }
        }
        return text.toString()
    }

    /** Fills each page with the lines that fit at the current typography, so no text is clipped. */
    private fun paginate() {
        val newPages = mutableListOf<TextPage>()
        outlineItems.clear()
        val (width, height) = getDimensions()
        val metrics = pageMetrics(height, currentOptions)
        val paint = bodyPaint(currentOptions)
        val font = paint.fontMetrics
        val padding = (font.ascent - font.top) + (font.bottom - font.descent)
        val availableHeight = metrics.bodyBottom - metrics.bodyTop - padding

        val headings = textChapters(body)
        val breaks = headings.map { it.first }.iterator()
        var boundary = if (breaks.hasNext()) breaks.next() else body.length
        var sectionStart = 0
        while (sectionStart < body.length) {
            while (boundary <= sectionStart) boundary = if (breaks.hasNext()) breaks.next() else body.length
            val sectionEnd = minOf(boundary, sectionEnd(sectionStart))
            val layout = bodyLayout(body.substring(sectionStart, sectionEnd), width.toInt(), currentOptions, paint)
            var nextSection = sectionEnd
            var firstLine = 0
            while (firstLine < layout.lineCount) {
                val top = layout.getLineTop(firstLine)
                var lastLine = firstLine
                while (lastLine + 1 < layout.lineCount && layout.getLineBottom(lastLine + 1) - top <= availableHeight) lastLine++
                val start = sectionStart + layout.getLineStart(firstLine)
                // An unfinished last page continues with the text of the next section.
                if (lastLine == layout.lineCount - 1 && sectionEnd < boundary && firstLine > 0) {
                    nextSection = start
                    break
                }
                newPages.addPage(start, sectionStart + layout.getLineEnd(lastLine))
                firstLine = lastLine + 1
            }
            sectionStart = nextSection
        }
        pages = newPages
        var page = 0
        for ((offset, title) in headings) {
            while (page < pages.lastIndex && pages[page].end <= offset) page++
            if (page in pages.indices) outlineItems.add(OutlineItem(title, page))
        }
    }

    private fun sectionEnd(start: Int): Int {
        val limit = start + SECTION_CHARS
        if (limit >= body.length) return body.length
        val breakPoint = body.lastIndexOf('\n', limit - 1).takeIf { it > start + SECTION_CHARS / 2 }
            ?: body.lastIndexOf(' ', limit - 1).takeIf { it > start + SECTION_CHARS / 2 }
        if (breakPoint != null) return breakPoint + 1
        return if (Character.isLowSurrogate(body[limit])) limit - 1 else limit
    }

    private fun MutableList<TextPage>.addPage(start: Int, end: Int) {
        var first = start
        var last = end
        while (first < last && body[first].isWhitespace()) first++
        while (last > first && body[last - 1].isWhitespace()) last--
        if (first < last) add(TextPage(first, last))
    }

    private fun pageText(page: TextPage): String = body.substring(page.start, page.end)

    private class PageMetrics(val marginTop: Float, val marginBottom: Float, val bodyTop: Float, val bodyBottom: Float)

    private fun footerSize(options: RenderOptions): Float =
        ((options.fontSizeSp * 0.7f) * (1400f / 700f)).coerceIn(16f, 40f)

    private fun pageMetrics(height: Float, options: RenderOptions): PageMetrics {
        val marginTop = (height * 0.035f).coerceIn(24f, 65f)
        val marginBottom = (height * 0.045f).coerceIn(28f, 75f)
        return PageMetrics(marginTop, marginBottom, marginTop + 32f, height - marginBottom / 2f - footerSize(options))
    }

    private var currentOptions = RenderOptions()

    private fun getDimensions(): Pair<Float, Float> {
        val targetRatio = if (currentOptions.targetAspectRatio > 0.2f) currentOptions.targetAspectRatio else (1600f / 1200f)
        val w = 1400f
        val h = (w * targetRatio).coerceIn(400f, 4200f)
        return Pair(w, h)
    }

    override fun applyOptions(options: RenderOptions): Int {
        if (options != currentOptions) {
            layoutCache.evictAll()
            textLayoutCache.evictAll()
        }
        val repaginate = options.fontSizeSp != currentOptions.fontSizeSp ||
            options.fontFamily != currentOptions.fontFamily ||
            options.fontBold != currentOptions.fontBold ||
            options.lineSpacing != currentOptions.lineSpacing ||
            options.marginHorizontalDp != currentOptions.marginHorizontalDp ||
            options.bionicReading != currentOptions.bionicReading ||
            options.targetAspectRatio != currentOptions.targetAspectRatio
        currentOptions = options.copy()
        if (repaginate) paginate()
        return getPageCount()
    }

    override fun getPageCount(): Int = maxOf(1, pages.size)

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
        val text = pageText(pages.getOrNull(pageIndex) ?: pages.firstOrNull() ?: return false)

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
        val metrics = pageMetrics(pageHeight, options)
        val marginTop = metrics.marginTop
        val marginBottom = metrics.marginBottom
        val bodyStartY = metrics.bodyTop

        // Title
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = headerColor
            textSize = ((options.fontSizeSp * 0.72f) * (1400f / 700f)).coerceIn(18f, 45f) * scale
        }
        canvas.drawText(docTitle, marginX, marginTop, headerPaint)

        // Line
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = headerColor
            alpha = 50
            strokeWidth = 2f * scale
        }
        canvas.drawLine(marginX, marginTop + 12f * scale, w - marginX, marginTop + 12f * scale, linePaint)

        // Body Text
        val staticLayout = getPageBodyLayout(pageIndex, text, w, options)

        canvas.save()
        canvas.translate(marginX, bodyStartY)
        staticLayout.draw(canvas)
        canvas.restore()

        // Page number
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = headerColor
            textSize = footerSize(options)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${pageIndex + 1} / ${pages.size}", w / 2f, h - (marginBottom / 2f), footerPaint)

        return true
    }
    override fun getPageTextLineBounds(pageIndex: Int): List<RectF> = getPageTextLayout(pageIndex).lineBounds()

    override fun getPageTextLayout(pageIndex: Int): PageTextLayout {
        textLayoutCache.get(pageIndex)?.let { return it }
        val text = pages.getOrNull(pageIndex)?.let(::pageText) ?: return PageTextLayout("", emptyList())
        val (pageWidth, pageHeight) = getDimensions()
        val options = currentOptions
        val scale = pageWidth / 1400f
        val marginX = (options.marginHorizontalDp * (1400f / 400f)).coerceIn(32f, 160f) * scale
        return getPageBodyLayout(pageIndex, text, pageWidth.toInt(), options)
            .pageTextLayout(text, pageWidth, pageHeight, marginX, pageMetrics(pageHeight, options).bodyTop)
            .also { textLayoutCache.put(pageIndex, it) }
    }

    private fun getPageBodyLayout(pageIndex: Int, text: String, width: Int, options: RenderOptions): StaticLayout {
        val cacheKey = "${pageIndex}_${width}_$options"
        layoutCache.get(cacheKey)?.let { return it }
        return bodyLayout(text, width, options, bodyPaint(options)).also { layoutCache.put(cacheKey, it) }
    }

    private fun bodyPaint(options: RenderOptions): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = when {
                options.consoleMode -> Color.parseColor("#00FF66")
                options.oledMode -> Color.parseColor("#E4E4E4")
                options.nightMode -> Color.parseColor("#D4D4D4")
                options.twilightMode -> Color.parseColor("#3C2E1E")
                else -> Color.parseColor("#181818")
            }
            textSize = (options.fontSizeSp * (1400f / 700f)).coerceIn(22f, 60f)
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

    /** Greedy breaks keep a page's lines identical whether laid out alone or within its section. */
    private fun bodyLayout(text: String, width: Int, options: RenderOptions, paint: TextPaint): StaticLayout {
        val marginX = (options.marginHorizontalDp * (1400f / 400f)).coerceIn(32f, 160f)
        val displayText: CharSequence = if (options.bionicReading) applyBionicReading(text) else text
        val contentWidth = maxOf(200, (width - (marginX * 2)).toInt())
        return StaticLayout.Builder.obtain(displayText, 0, displayText.length, paint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, options.lineSpacing)
            .setIncludePad(true)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    override fun getPageText(pageIndex: Int): String {
        return pages.getOrNull(pageIndex)?.let(::pageText) ?: ""
    }

    override fun getPageTextRange(pageIndex: Int): PageTextRange? =
        pages.getOrNull(pageIndex)?.let { PageTextRange(0, it.start, it.end) }

    override fun getOutline(): List<OutlineItem> = outlineItems

    override fun search(query: String): List<SearchResult> {
        if (query.isBlank()) return emptyList()
        val results = mutableListOf<SearchResult>()
        for ((idx, range) in pages.withIndex()) {
            val page = pageText(range)
            var index = page.indexOf(query, 0, ignoreCase = true)
            while (index != -1 && results.size < 50) {
                val start = maxOf(0, index - 35)
                val end = minOf(page.length, index + query.length + 35)
                val snippet = "…" + page.substring(start, end).replace('\n', ' ') + "…"
                results.add(SearchResult(page = idx, snippet = snippet))
                index = page.indexOf(query, index + query.length, ignoreCase = true)
            }
        }
        return results
    }

    override fun close() {
        body = ""
        pages = emptyList()
        outlineItems.clear()
        layoutCache.evictAll()
        textLayoutCache.evictAll()
    }
    private fun applyBionicReading(text: String): CharSequence {
        val spannable = android.text.SpannableStringBuilder(text)
        for (match in BIONIC_WORD_REGEX.findAll(text)) {
            val boldLength = when (match.value.length) {
                1 -> 1
                2, 3 -> 1
                else -> (match.value.length + 1) / 2
            }
            spannable.setSpan(
                android.text.style.StyleSpan(Typeface.BOLD),
                match.range.first,
                match.range.first + boldLength,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return spannable
    }

}
