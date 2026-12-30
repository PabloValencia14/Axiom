/* Adapted from NekoSpeak (758a327), engine/phonon.
MIT License

Copyright (c) 2026 NekoSpeak Team

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
package org.readera.openreadera.tts

import java.io.File
import org.json.JSONObject

/** Greedy synthesis uses the published HF Unigram scores, not longest-substring matching. */
internal class PhononTokenizer(file: File) {
    private data class Piece(val id: Int, val score: Float)

    private val normal = HashMap<String, Piece>()
    private val bytes = IntArray(256) { -1 }
    private val max: Int
    private val floor: Float

    init {
        val root = JSONObject(file.readText())
        val model = root.getJSONObject("model")
        require(model.getString("type") == "Unigram" && model.getBoolean("byte_fallback"))
        val vocab = model.getJSONArray("vocab")
        val byte = Regex("<0x([0-9A-F]{2})>")
        val special = Regex("<[|][cu][0-9]{3}[|]>")
        for (i in 0 until vocab.length()) {
            val row = vocab.getJSONArray(i)
            val t = row.getString(0)
            val b = byte.matchEntire(t)
            if (b != null) bytes[b.groupValues[1].toInt(16)] = i
            else if (!t.startsWith(0.toChar()) && !special.matches(t))
                normal[t] = Piece(i, row.getDouble(1).toFloat())
        }
        require(bytes.all { it >= 0 })
        max = normal.keys.maxOf { it.length }
        floor = normal.values.minOf { it.score } - 10f
    }

    fun encode(text: String): LongArray {
        if (text.isEmpty()) return longArrayOf()
        val s = "▁" + text.replace(" ", "▁")
        val score = FloatArray(s.length + 1) { Float.NEGATIVE_INFINITY }
        val prev = IntArray(s.length + 1) { -1 }
        val ids = arrayOfNulls<IntArray>(s.length + 1)
        score[0] = 0f
        for (i in s.indices) {
            if (!score[i].isFinite() || Character.isLowSurrogate(s[i])) continue
            val endCp = i + Character.charCount(s.codePointAt(i))
            var hasSingle = false
            for (j in i + 1..minOf(s.length, i + max)) {
                val p = normal[s.substring(i, j)] ?: continue
                if (j == endCp) hasSingle = true
                val v = score[i] + p.score
                if (v > score[j]) {
                    score[j] = v
                    prev[j] = i
                    ids[j] = intArrayOf(p.id)
                }
            }
            if (!hasSingle && score[i] + floor > score[endCp]) {
                score[endCp] = score[i] + floor
                prev[endCp] = i
                ids[endCp] =
                    s.substring(i, endCp)
                        .toByteArray(Charsets.UTF_8)
                        .map { bytes[it.toInt() and 255] }
                        .toIntArray()
            }
        }
        val out = ArrayList<Long>()
        var end = s.length
        while (end > 0) {
            val group = checkNotNull(ids[end])
            for (k in group.indices.reversed()) out.add(group[k].toLong())
            end = prev[end]
        }
        out.reverse()
        return out.toLongArray()
    }
}
