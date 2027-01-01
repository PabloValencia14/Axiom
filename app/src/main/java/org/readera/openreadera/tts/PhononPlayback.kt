package org.readera.openreadera.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Control and nonblocking writes run on Main. Only the producer owns ONNX sessions. */
internal class PhononPlayback(private val laptop: LaptopNarrator? = null, private val word: (Int, Int) -> Unit = { _, _ -> }) {
    private var track: AudioTrack? = null
    private var paused = false
    private var speed = 1f
    private var started = false
    private data class Chunk(val index: Int, val samples: FloatArray, val cues: List<Pair<Long, Int>>)

    fun rate(value: Float) {
        speed = value
        if (started && !paused) track?.playbackParams = PlaybackParams().setSpeed(speed)
    }

    fun pause() {
        paused = true
        if (started) track?.pause()
    }

    fun resume() {
        paused = false
        if (started) {
            rate(speed)
            track?.play()
        }
    }

    fun close() {
        track?.release()
        track = null
        started = false
    }

    suspend fun play(dir: File, voice: String, sentences: List<String>, start: Int,
                     initialOffset: Int = 0,
                     changed: (Int) -> Unit) = coroutineScope {
        val queue = Channel<Chunk>(2)
        launch(Dispatchers.Default) {
            try {
                if (laptop != null) {
                    for (i in start until sentences.size) {
                        val baseOffset = if (i == start) initialOffset.coerceIn(0, sentences[i].length) else 0
                        val text = sentences[i].substring(baseOffset)
                        var cursor = 0
                        while (cursor < text.length) {
                            ensureActive()
                            var end = (cursor + 280).coerceAtMost(text.length)
                            if (end < text.length) {
                                val space = text.lastIndexOf(' ', end)
                                if (space > cursor) end = space
                                else if (text[end - 1].isHighSurrogate()) end--
                            }
                            val part = text.substring(cursor, end)
                            if (part.isNotBlank()) {
                                val pcm = withContext(Dispatchers.IO) { laptop.synthesize(part) }
                                val cues = wordCues(part, pcm.size.toLong()).map { it.first to it.second + cursor + baseOffset }
                                queue.send(Chunk(i, pcm, cues))
                            }
                            cursor = end
                        }
                    }
                } else PhononEngine(dir, voice).use { engine ->
                    for (i in start until sentences.size) {
                        val baseOffset = if (i == start) initialOffset.coerceIn(0, sentences[i].length) else 0
                        val spoken = sentences[i].substring(baseOffset)
                        val tokens = Regex("""\S+""").findAll(spoken).iterator()
                        var phrase = ""
                        for (pcm in engine.samples(spoken, { phrase = it }) { !isActive }) {
                            val cues = wordCues(phrase, pcm.size.toLong()).mapNotNull { (frame, _) ->
                                if (tokens.hasNext()) frame to (tokens.next().range.first + baseOffset) else null
                            }
                            queue.send(Chunk(i, pcm, cues))
                        }
                    }
                }
            } finally {
                queue.close()
            }
        }
        val output = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(24000)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(96000)
            .build()
        track = output
        var written = 0L
        val markers = ArrayDeque<Pair<Long, Int>>()
        val words = ArrayDeque<Triple<Long, Int, Int>>()
        var last = start
        suspend fun tick() {
            while (paused) delay(40)
            ensureActive()
            val head = output.playbackHeadPosition.toLong() and 0xffffffffL
            while (markers.isNotEmpty() && markers.first().first <= head) changed(markers.removeFirst().second)
            while (words.isNotEmpty() && words.first().first <= head) {
                val (_, sentence, offset) = words.removeFirst()
                word(sentence, offset)
            }
        }
        try {
            for ((index, pcm, cues) in queue) {
                cues.forEach { (frame, offset) -> words.addLast(Triple(written + frame, index, offset)) }
                if (index != last) {
                    markers.addLast(written to index)
                    last = index
                }
                var offset = 0
                while (offset < pcm.size) {
                    tick()
                    val count = output.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                    check(count >= 0)
                    offset += count
                    written += count
                    if (!started && count > 0) {
                        started = true
                        rate(speed)
                        output.play()
                    }
                    if (count == 0) delay(15)
                }
            }
            while ((output.playbackHeadPosition.toLong() and 0xffffffffL) < written) {
                tick()
                delay(15)
            }
        } finally {
            close()
        }
    }
}
