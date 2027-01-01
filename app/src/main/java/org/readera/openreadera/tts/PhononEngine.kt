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

import ai.onnxruntime.*
import java.io.File
import java.nio.*
import org.json.JSONObject

internal class PhononEngine(private val dir: File, id: String) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val sessions = mutableListOf<OrtSession>()
    private val tokenizer = PhononTokenizer(File(dir, "tokenizer.json"))
    private val speaker = voice(id)

    init {
        try {
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(4)
                for (name in listOf("core", "flow", "codec_decoder")) {
                    sessions += env.createSession(File(dir, "$name.onnx").path, options)
                }
            }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun close() = sessions.asReversed().forEach { it.close() }

    fun samples(text: String, phraseReady: (String) -> Unit = {}, cancel: () -> Boolean): Sequence<FloatArray> = sequence {
        var phrase = ""
        suspend fun SequenceScope<FloatArray>.flush() {
            if (phrase.isEmpty()) return
            for (chunk in tokenizer.encode(phrase).asList().chunked(64)) {
                if (cancel()) return
                phraseReady(phrase)
                yield(render(chunk.toLongArray(), speaker, cancel) ?: return)
            }
            phrase = ""
        }
        for (word in text.splitToSequence(Regex("""\s+"""))) {
            if (cancel()) return@sequence
            if (word.isBlank()) continue
            if (phrase.isNotEmpty() && (word.length > 100 || tokenizer.encode("$phrase $word").size > 64)) flush()
            phrase = if (phrase.isEmpty()) word else "$phrase $word"
        }
        flush()
    }

    private fun f(a: FloatArray, vararg shape: Long) =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(a), shape)

    private fun l(a: LongArray, vararg shape: Long) =
        OnnxTensor.createTensor(env, LongBuffer.wrap(a), shape)

    private fun out(r: OrtSession.Result, name: String) = r.get(name).get() as OnnxTensor

    private fun run(
        i: Int,
        owned: Map<String, OnnxTensor>,
        borrowed: Map<String, OnnxTensor> = emptyMap(),
    ): OrtSession.Result =
        try {
            sessions[i].run(owned + borrowed)
        } finally {
            owned.values.forEach { it.close() }
        }

    private fun voice(id: String): FloatArray {
        val f = File(dir, "$id.voice")
        require(f.length() in (4L * 512 * 125 + 10)..(4L * 512 * 125 + 65544))
        val buf = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val n = buf.long.toInt()
        require(n in 2..65536)
        val h = ByteArray(n)
        buf.get(h)
        val spec = JSONObject(h.toString(Charsets.UTF_8)).getJSONObject("speaker_wavs")
        val shape = spec.getJSONArray("shape")
        require(
            spec.getString("dtype") == "F32" &&
                shape.length() == 3 &&
                shape.getInt(0) == 1 &&
                shape.getInt(1) == 512 &&
                shape.getInt(2) == 125 &&
                buf.remaining() == 512 * 125 * 4,
        )
        val offsets=spec.getJSONArray("data_offsets"); require(offsets.length()==2 && offsets.getLong(0)==0L && offsets.getLong(1)==512L*125*4)
        val src = buf.asFloatBuffer()
        return FloatArray(512 * 125) { src.get((it % 512) * 125 + it / 512) }
    }

    private fun render(tokens: LongArray, v: FloatArray, cancel: () -> Boolean): FloatArray? {
        val s = 125 + tokens.size + 1
        val ids = LongArray(s) { 5 }
        tokens.copyInto(ids, 125)
        ids[s - 1] = 4
        val seq = s.toLong()
        val prompt = FloatArray(s * 512)
        v.copyInto(prompt)
        var state =
            run(
                0,
                mapOf(
                    "input_ids" to l(ids, 1, seq),
                    "prompt_latents" to f(prompt, 1, seq, 512),
                    "audio_latents" to f(FloatArray(s * 32), 1, seq, 32),
                    "attention_mask" to l(LongArray(s) { 1 }, 1, seq),
                    "position_ids" to l(LongArray(s) { it.toLong() }, 1, seq),
                    "past_keys" to f(floatArrayOf(), 9, 1, 8, 0, 64),
                    "past_values" to f(floatArrayOf(), 9, 1, 8, 0, 64),
                ),
            )
        val frames = ArrayList<FloatArray>()
        var tail = -1
        try {
            for (step in 0 until 320) {
                if (cancel()) return null
                val h = out(state, "hidden").floatBuffer
                h.position(h.limit() - 512)
                val cond = FloatArray(512)
                h.get(cond)
                val e = out(state, "eos").floatBuffer
                val eos = e.get(e.limit() - 1)
                val velocity = FloatArray(32)
                run(
                        1,
                        mapOf(
                            "condition" to f(cond, 1, 512),
                            "latents" to f(FloatArray(32), 1, 32),
                            "start_time" to f(floatArrayOf(0f), 1, 1),
                            "end_time" to f(floatArrayOf(1f), 1, 1),
                        ),
                    )
                    .use { res ->
                        out(res, "velocity").floatBuffer.get(velocity)
                        frames +=
                            FloatArray(32).also { out(res, "audio_latent").floatBuffer.get(it) }
                    }
                if (eos > 4 && tail < 0) tail = 1
                if (tail == 0) break
                if (tail > 0) tail--
                val p = seq + step
                val next =
                    run(
                        0,
                        mapOf(
                            "input_ids" to l(longArrayOf(6), 1, 1),
                            "prompt_latents" to f(FloatArray(512), 1, 1, 512),
                            "audio_latents" to f(velocity, 1, 1, 32),
                            "attention_mask" to l(LongArray(p.toInt() + 1) { 1 }, 1, p + 1),
                            "position_ids" to l(longArrayOf(p), 1, 1),
                        ),
                        mapOf(
                            "past_keys" to out(state, "present_keys"),
                            "past_values" to out(state, "present_values"),
                        ),
                    )
                state.close()
                state = next
            }
        } finally {
            state.close()
        }
        if (cancel()) return null
        val lat = FloatArray(frames.size * 32)
        frames.forEachIndexed { i, frame -> frame.copyInto(lat, i * 32) }
        return run(2, mapOf("latents" to f(lat, 1, frames.size.toLong(), 32))).use {
            val b = out(it, "audio").floatBuffer
            FloatArray(b.remaining()).also { a ->
                b.get(a)
                check(a.size == frames.size * 1920 && a.all { it.isFinite() })
            }
        }
    }

}
