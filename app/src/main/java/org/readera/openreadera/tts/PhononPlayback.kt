package org.readera.openreadera.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Control and nonblocking writes run on Main. Only the producer owns ONNX sessions. */
internal class PhononPlayback {
    private var track: AudioTrack? = null
    private var paused = false
    private var speed = 1f
    private var started = false
    private data class Chunk(val index: Int, val samples: FloatArray)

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
                     changed: (Int) -> Unit) = coroutineScope {
        val queue = Channel<Chunk>(2)
        launch(Dispatchers.Default) {
            try {
                PhononEngine(dir, voice).use { engine ->
                    for (i in start until sentences.size) {
                        for (pcm in engine.samples(sentences[i]) { !isActive }) {
                            sendChunk(queue, i, pcm)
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
        var last = start
        suspend fun tick() {
            while (paused) delay(40)
            ensureActive()
            val head = output.playbackHeadPosition.toLong() and 0xffffffffL
            while (markers.isNotEmpty() && markers.first().first <= head) changed(markers.removeFirst().second)
        }
        try {
            for ((index, pcm) in queue) {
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

    private suspend fun sendChunk(queue: Channel<Chunk>, index: Int, pcm: FloatArray) {
        check(pcm.isNotEmpty())
        queue.send(Chunk(index, pcm))
    }
}
