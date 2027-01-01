package org.readera.openreadera.tts

import android.content.Context
import android.media.*
import android.speech.tts.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.util.Locale

internal data class SpokenPage(val page: Int, val text: String)

internal class ElevenSpeech(private val context: Context) : AutoCloseable {
    private val ready = CompletableDeferred<Int>()
    private val engine = TextToSpeech(context.applicationContext, { ready.complete(it) }, ElevenReader.PACKAGE)
    private var output: AudioTrack? = null
    private var paused = false
    private var playing = false
    private var speed = 1f
    private var tone = 1f
    private data class Clip(val samples: ByteArray, val hz: Int, val cues: List<Pair<Long,Int>>)
    private data class Point(val frame: Long, val page: SpokenPage, val offset: Int)

    suspend fun voices(): List<Voice> {
        check(withTimeoutOrNull(15000) { ready.await() } == TextToSpeech.SUCCESS)
        return withContext(Dispatchers.IO) {
            engine.voices.orEmpty().filter { it.name.startsWith("elevenlabs:") }.sortedBy { it.name }
        }
    }

    private suspend fun synthesize(text: String): Clip = withContext(Dispatchers.IO) {
        val file = File.createTempFile("eleven-", ".wav", context.cacheDir)
        val id = java.util.UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        val ranges = java.util.Collections.synchronizedList(mutableListOf<Triple<Int,Int,Int>>())
        var hz = 44100
        try {
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(key: String?) = Unit
                override fun onBeginSynthesis(key: String?, sampleRate: Int, format: Int, channels: Int) {
                    if (key != id) return
                    if (format != AudioFormat.ENCODING_PCM_16BIT || channels != 1) done.complete(false)
                    hz = sampleRate
                }
                override fun onRangeStart(key: String?, start: Int, end: Int, frame: Int) {
                    if (key == id) ranges.add(Triple(start,end,frame))
                }
                override fun onDone(key: String?) { if (key == id) done.complete(true) }
                @Deprecated("Android TTS")
                override fun onError(key: String?) { if (key == id) done.complete(false) }
            })
            ensureActive()
            check(engine.synthesizeToFile(text, android.os.Bundle(), file, id) == TextToSpeech.SUCCESS)
            check(withTimeoutOrNull(120000) { done.await() } == true)
            check(file.length() in 46L..32000000L)
            val pcm = file.inputStream().use { input ->
                val header = ByteArray(44)
                java.io.DataInputStream(input).readFully(header)
                check(String(header,36,4,Charsets.US_ASCII) == "data")
                input.readBytes()
            }
            Clip(pcm, hz, elevenCues(text, pcm.size / 2L, synchronized(ranges) { ranges.toList() }))
        } finally {
            file.delete()
        }
    }

    fun rate(value: Float) {
        speed = value
        if (playing && !paused) output?.playbackParams = PlaybackParams().setSpeed(speed).setPitch(tone)
    }
    fun pause() { paused = true; output?.pause() }
    fun resume() { paused = false; if (playing) { rate(speed); output?.play() } }
    fun stop() {
        engine.stop()
        output?.release()
        output = null
        playing = false
        paused = false
    }
    override fun close() { ready.cancel(); stop(); engine.shutdown() }

    suspend fun play(first: SpokenPage, start: Int, voice: String, rate: Float, pitch: Float,
                     next: suspend (Int) -> SpokenPage?, mark: (SpokenPage,Int) -> Unit) = coroutineScope {
        val choices = voices()
        check(choices.isNotEmpty())
        if (voice.isEmpty()) check(engine.setLanguage(Locale("es","ES")) >= 0)
        else check(engine.setVoice(choices.first { it.name == voice }) == TextToSpeech.SUCCESS)
        check(engine.voice?.name?.startsWith("elevenlabs:") == true)
        // Apply both controls once at the output, independently of engine support.
        engine.setSpeechRate(1f)
        engine.setPitch(1f)
        speed = rate
        tone = pitch
        val clips = Channel<Pair<Clip,List<Point>>>(1)
        launch {
            var page: SpokenPage? = first
            var pos = start
            try {
                while (page != null) {
                    val text = StringBuilder()
                    val spans = mutableListOf<Triple<Int,SpokenPage,Int>>()
                    while (page != null && text.length < 780) {
                        val current = page
                        val end = speechBreak(current.text, pos, 1000 - text.length)
                        spans.add(Triple(text.length,current,pos))
                        text.append(current.text,pos,end)
                        if (end < current.text.length) { pos = end; break }
                        page = next(current.page)
                        pos = 0
                        if (page != null) text.append(' ')
                    }
                    if (text.isBlank()) continue
                    val clip = synthesize(text.toString())
                    clips.send(clip to clip.cues.map { (frame, at) ->
                        val (base,source,offset) = spans.last { it.first <= at }
                        Point(frame,source,offset + at - base)
                    })
                }
            } finally { clips.close() }
        }
        val points = ArrayDeque<Point>()
        var written = 0L
        var track: AudioTrack? = null
        suspend fun tick(t: AudioTrack): Long {
            while (paused) delay(40)
            ensureActive()
            val head = t.playbackHeadPosition.toLong() and 0xffffffffL
            while (points.isNotEmpty() && points.first().frame <= head) {
                val point = points.removeFirst()
                mark(point.page,point.offset)
            }
            return head
        }
        try {
            while (true) {
                track?.let { tick(it) }
                val result = clips.tryReceive()
                if (result.isFailure && !result.isClosed) { delay(20); continue }
                val (clip,marks) = result.getOrNull() ?: break
                val t = track ?: AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(clip.hz)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(clip.hz * 2).build().also { track = it; output = it }
                check(t.sampleRate == clip.hz)
                marks.forEach { points.addLast(it.copy(frame = written + it.frame)) }
                var offset = 0
                while (offset < clip.samples.size) {
                    tick(t)
                    val n = t.write(clip.samples,offset,clip.samples.size-offset,AudioTrack.WRITE_NON_BLOCKING)
                    check(n >= 0)
                    offset += n
                    written += n / 2
                    if (!playing && n > 0) {
                        playing = true
                        this@ElevenSpeech.rate(speed)
                        t.play()
                    }
                    if (n == 0) delay(15)
                }
            }
            track?.let { while (tick(it) < written) delay(15) }
        } finally {
            if (output === track) {
                output = null
                playing = false
                track?.release()
            }
        }
    }
}
