package org.readera.openreadera.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.*
import java.util.concurrent.TimeUnit

class NaturalTtsPlayer(
    private val context: Context,
    private val onSentenceChanged: (sentenceIndex: Int, sentenceText: String) -> Unit,
    private val onStateChanged: (isPlaying: Boolean) -> Unit,
    private val onError: (message: String) -> Unit,
    initialSpeechRate: Float = 1.0f,
    initialOnlineTtsEnabled: Boolean = false,
    initialVoice: String? = null,
    private val onWord: (Int) -> Unit = {},
    private val onPageEnd: () -> Boolean = { false }
) : TextToSpeech.OnInitListener {
    @Volatile private var onlineTtsEnabled = initialOnlineTtsEnabled
    @Volatile private var activeCall: okhttp3.Call? = null

    companion object {
        private const val TAG = "NaturalTtsPlayer"
        private const val TTS_URL = "https://translate.google.com/translate_tts"

        internal fun detectLocale(sample: String, fallback: Locale = Locale.getDefault()): Locale {
            val words = sample.lowercase(Locale.ROOT)
                .split(Regex("""[^\p{L}]+"""))
                .filter { it.length >= 2 }
            if (words.size < 4) return fallback
            val scores = mapOf(
                Locale("es", "ES") to setOf("el", "la", "los", "las", "de", "del", "que", "en", "por", "para", "con", "una", "pero", "como", "más", "también"),
                Locale.ENGLISH to setOf("the", "and", "that", "with", "for", "from", "this", "have", "not", "but", "they", "which", "were", "their", "about"),
                Locale.FRENCH to setOf("le", "la", "les", "des", "est", "que", "dans", "pour", "avec", "sur", "pas", "plus", "une", "mais", "comme"),
                Locale.GERMAN to setOf("der", "die", "das", "und", "ist", "nicht", "mit", "ein", "eine", "auf", "den", "dem", "sich", "auch", "wie"),
                Locale("pt", "BR") to setOf("que", "não", "para", "com", "uma", "por", "mais", "como", "mas", "dos", "das", "pelo", "pela", "seu", "sua"),
                Locale.ITALIAN to setOf("che", "non", "per", "una", "con", "del", "della", "sono", "gli", "nel", "nella", "come", "anche", "più")
            )
            var bestLocale = fallback
            var bestScore = 0
            for ((locale, stopwords) in scores) {
                val hits = words.count { it in stopwords }
                if (hits > bestScore) {
                    bestScore = hits
                    bestLocale = locale
                }
            }
            return if (bestScore >= 2) bestLocale else fallback
        }
    }

    internal var readAhead: suspend (Int) -> SpokenPage? = { null }
    internal var onSpokenPage: (Int) -> Unit = {}
    internal var narrationPage = 0
    private var eleven: ElevenSpeech? = null
    private var elevenVoice = ""
    private var elevenPitch = 1f
    private var elevenOffset = 0
    private var wordOffset = 0
    private var speechStartOffset = 0
    private var pageText = ""
    private var laptop: LaptopNarrator? = null
    private var phonon: PhononPlayback? = null
    private var selectedVoice = initialVoice

    fun setVoice(id: String?) {
        if (id == selectedVoice) return
        selectedVoice = id
        phononFailed = false
        if (!isActive) return
        cueJob?.cancel()
        playJob?.cancel()
        phonon?.close()
        phonon = null
        mediaPlayer?.release()
        mediaPlayer = null
        systemTts?.stop()
        pendingSystemTtsText = null
        if (!isPaused) playCurrentSentence()
    }

    private var mediaPlayer: MediaPlayer? = null
    private var mediaSession: MediaSession? = null
    private var systemTts: TextToSpeech? = null
    private var isSystemTtsReady = false
    @Volatile private var activeLocale: Locale = Locale.getDefault()
    private var manualLocaleOverride: Locale? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val playerScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var playJob: Job? = null

    private var sentences = listOf<String>()
    private var currentIndex = 0
    private var offsets = emptyList<Int>()
    private var notificationStarted = false
    private var cueJob: Job? = null
    private var loadingPage = false
    private var generation = 0
    private val service get() = android.content.Intent(context, NarrationService::class.java)

    fun metadata(title: String, author: String, page: Int, cover: android.graphics.Bitmap?) {
        val m = android.media.MediaMetadata
            .Builder().putString(android.media.MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "$author · Pág. ${page + 1}")
        if (cover != null) m.putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
        mediaSession?.setMetadata(m.build())
    }

    private fun finishPage() {
        cueJob?.cancel()
        phonon = null
        mediaPlayer?.release()
        mediaPlayer = null
        usingSystemTts = false
        loadingPage = true
        if (!onPageEnd()) stop()
    }

    private fun mark(index: Int, offset: Int) {
        if (isActive && index == currentIndex) {
            wordOffset = offset.coerceAtLeast(0)
            offsets.getOrNull(index)?.let { onWord(it + wordOffset) }
        }
    }
    private var phononFailed = false
    private var isPaused = false
    private var usingSystemTts = false
    private var pendingSystemTtsText: String? = null
    private var isActive = false
    val isActiveForPlayback: Boolean get() = isActive

    private var speechRate = initialSpeechRate.let { if (it.isFinite()) it.coerceIn(0.5f, 2.0f) else 1.0f }

    fun setSpeechRate(rate: Float) {
        speechRate = if (rate.isFinite()) rate.coerceIn(0.5f, 2.0f) else 1.0f
        eleven?.rate(speechRate)
        phonon?.rate(speechRate)
        systemTts?.setSpeechRate(speechRate)
        mediaPlayer?.let { player ->
            runCatching { player.playbackParams = player.playbackParams.setSpeed(speechRate) }
        }
        if (usingSystemTts && !isPaused) playSystemTts(sentences.getOrNull(currentIndex).orEmpty())
    }

    fun setOnlineTtsEnabled(enabled: Boolean) {
        if (onlineTtsEnabled == enabled) return
        onlineTtsEnabled = enabled
        if (!enabled) {
            activeCall?.cancel()
            activeCall = null
            playJob?.cancel()
            mediaPlayer?.let { player ->
                runCatching { if (player.isPlaying) player.stop() }
                player.release()
            }
            mediaPlayer = null
            systemTts?.stop()
            if (isActive && !isPaused) sentences.getOrNull(currentIndex)?.let(::playSystemTts)
        }
    }

    fun setLocale(locale: Locale?) {
        manualLocaleOverride = locale
        if (locale != null) {
            activeLocale = locale
            applySystemTtsLocale(locale)
        }
    }

    private fun applySystemTtsLocale(locale: Locale) {
        val tts = systemTts ?: return
        if (!isSystemTtsReady) return
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.getDefault())
        }
    }

    private fun initMediaSession() {
        runCatching {
            mediaSession = MediaSession(context.applicationContext, "AxiomTtsSession").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() { resume() }
                    override fun onPause() { pause() }
                    override fun onSkipToNext() { nextSentence() }
                    override fun onSkipToPrevious() { previousSentence() }
                    override fun onStop() { stop() }
                })
            }
        }
    }

    private fun updateMediaSessionState(playing: Boolean, stopped: Boolean = false) {
        val session = mediaSession ?: return
        runCatching {
            val state = when {
                stopped -> PlaybackState.STATE_STOPPED
                playing -> PlaybackState.STATE_PLAYING
                else -> PlaybackState.STATE_PAUSED
            }
            val actions = PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_STOP
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(actions)
                    .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) speechRate else 0f)
                    .build()
            )
            session.isActive = !stopped
            if (stopped && notificationStarted) {
                context.stopService(service)
                notificationStarted = false
            } else if (playing && !notificationStarted) {
                androidx.core.content.ContextCompat.startForegroundService(context,
                    service.putExtra("token", session.sessionToken))
                notificationStarted = true
            }
        }
    }

    init {
        initMediaSession()
        try {
            systemTts = TextToSpeech(context.applicationContext, this)
        } catch (e: Exception) {
            Log.w(TAG, "Could not initialize system TTS", e)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isSystemTtsReady = true
            applySystemTtsLocale(activeLocale)
            systemTts?.setSpeechRate(speechRate)
            systemTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    playerScope.launch {
                        if (usingSystemTts && !isPaused && utteranceId == utterance()) mark(currentIndex, speechStartOffset + start)
                    }
                }
                override fun onDone(utteranceId: String?) {
                    playerScope.launch {
                        if (usingSystemTts && isActive && !isPaused && utteranceId == utterance()) {
                            currentIndex++
                            playCurrentSentence()
                        }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onError(utteranceId, TextToSpeech.ERROR)
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    playerScope.launch {
                        if (usingSystemTts && isActive && !isPaused && utteranceId == utterance()) {
                            currentIndex++
                            playCurrentSentence()
                        }
                    }
                }
            })
            pendingSystemTtsText?.let { text ->
                pendingSystemTtsText = null
                playSystemTts(text)
            }
        }
    }

    private fun utterance() = "readera_${generation}_$currentIndex"

    fun start(fullText: String, startSentenceIndex: Int = 0, continuing: Boolean = false, remoteSpeaker: String? = null, directVoice: String? = null, pitch: Float = 1f) {
        if (!continuing) {
            stop()
            if (directVoice != null) {
                eleven = ElevenSpeech(context)
                elevenVoice = directVoice
                elevenPitch = pitch
            } else if (remoteSpeaker != null) laptop = LaptopNarrator(context.applicationContext, remoteSpeaker)
        }
        elevenOffset = 0
        wordOffset = 0
        speechStartOffset = 0
        pageText = fullText
        loadingPage = false
        generation++
        val split = splitIntoSentences(fullText)
        if (split.isEmpty()) {
            onError("No hay texto para reproducir.")
            return
        }

        activeLocale = manualLocaleOverride ?: detectLocale(fullText.take(1500))
        applySystemTtsLocale(activeLocale)
        var cursor = 0
        offsets = split.map { sentence ->
            val start = fullText.indexOf(sentence, cursor).coerceAtLeast(cursor)
            cursor = start + sentence.length
            start
        }
        sentences = split
        currentIndex = startSentenceIndex.coerceIn(0, sentences.size - 1)
        if (!continuing) isPaused = false
        isActive = true
        if (isPaused) return

        playCurrentSentence()
    }

    private fun splitIntoSentences(text: String): List<String> {
        return text
            .split(Regex("""(?<=[.!?])\s+|\n+"""))
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    private fun playCurrentSentence() {
        if (currentIndex >= sentences.size) {
            finishPage()
            return
        }

        cueJob?.cancel()
        val sentence = sentences[currentIndex]
        onSentenceChanged(currentIndex, sentence)
        onStateChanged(!isPaused)
        updateMediaSessionState(playing = !isPaused)

        playJob?.cancel()
        phonon?.close()
        phonon = null
        eleven?.let { engine ->
            usingSystemTts = false
            if (isPaused) return
            val baseOffset = (offsets.getOrNull(currentIndex) ?: 0) + elevenOffset.coerceIn(0, (sentence.length - 1).coerceAtLeast(0))
            val safeBase = baseOffset.coerceIn(0, (pageText.length - 1).coerceAtLeast(0))
            val serial = ++generation
            playJob = playerScope.launch {
                try {
                    engine.play(SpokenPage(narrationPage, pageText), safeBase, elevenVoice,
                        speechRate, elevenPitch, readAhead) { source, at ->
                        if (generation == serial && !isPaused) {
                            if (source.page != narrationPage) {
                                narrationPage = source.page
                                pageText = source.text
                                sentences = splitIntoSentences(pageText)
                                var cursor = 0
                                offsets = sentences.map {
                                    val index = pageText.indexOf(it, cursor)
                                    cursor = index + it.length
                                    index
                                }
                                currentIndex = -1
                                onSpokenPage(source.page)
                            }
                            val (index, word) = seekWordTarget(offsets, sentences, at)
                            if (index != currentIndex) {
                                currentIndex = index
                                onSentenceChanged(index, sentences[index])
                            }
                            elevenOffset = word
                            mark(index, word)
                        }
                    }
                    ensureActive()
                    stop()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    stop()
                    onError("ElevenReader no pudo narrar. Comprueba la conexión y tu sesión, o usa Importar.")
                }
            }
            return
        }
        val voice = selectedVoice
        if (laptop != null || (voice != null && voice in PhononPack.voices && !phononFailed)) {
            usingSystemTts = false
            pendingSystemTtsText = null
            val playback = PhononPlayback(laptop, ::mark)
            phonon = playback
            playback.rate(speechRate)
            if (isPaused) playback.pause()
            val start = wordOffset.coerceIn(0, sentence.lastIndex)
            speechStartOffset = start
            playJob = playerScope.launch {
                try {
                    playback.play(PhononPack.dir(context), voice.orEmpty(), sentences, currentIndex, start) { index ->
                        currentIndex = index
                        wordOffset = 0
                        speechStartOffset = 0
                        onSentenceChanged(index, sentences[index])
                    }
                    ensureActive()
                    finishPage()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    ensureActive()
                    if (e !is Exception && e !is LinkageError) throw e
                    if (laptop != null) {
                        stop()
                        onError("No se pudo continuar con el portátil. Comprueba Tailscale y que el equipo esté encendido.")
                        return@launch
                    }
                    Log.e(TAG, "Phonon unavailable", e)
                    phononFailed = true
                    phonon = null
                    if (!isPaused) playSystemTts(sentences[currentIndex])
                }
            }
            return
        }
        if (isPaused) return
        if (!onlineTtsEnabled || voice != null) {
            playSystemTts(sentence)
            return
        }
        playJob = playerScope.launch {
            val audioFile = downloadSentenceAudio(sentence, currentIndex)
            if (audioFile != null && audioFile.exists() && audioFile.length() > 0) {
                playAudioFile(audioFile)
            } else {
                playSystemTts(sentence)
            }
        }
    }

    private suspend fun downloadSentenceAudio(text: String, index: Int): File? = withContext(Dispatchers.IO) {
        if (!onlineTtsEnabled) return@withContext null
        try {
            val cleanText = text.take(200)
            val encoded = URLEncoder.encode(cleanText, "UTF-8")
            val langCode = activeLocale.language.ifBlank { "es" }
            val url = "$TTS_URL?ie=UTF-8&tl=$langCode&client=tw-ob&q=$encoded"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            if (!onlineTtsEnabled) return@withContext null
            val call = client.newCall(request)
            activeCall = call
            if (!onlineTtsEnabled) {
                call.cancel()
                return@withContext null
            }
            call.execute().use { response ->
                if (!onlineTtsEnabled || !response.isSuccessful) return@withContext null
                val targetFile = File(context.cacheDir, "natural_tts_${index % 4}.mp3")
                response.body?.byteStream()?.use { input ->
                    FileOutputStream(targetFile).use { output -> input.copyTo(output) }
                }
                if (onlineTtsEnabled) targetFile else null
            }
        } catch (e: Exception) {
            if (onlineTtsEnabled) Log.w(TAG, "Failed to download neural audio chunk, falling back to system TTS: ${e.message}")
            null
        } finally {
            activeCall = null
        }
    }

    private fun playAudioFile(file: File) {
        try {
            mediaPlayer?.release()
            usingSystemTts = false
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                playbackParams = playbackParams.setSpeed(speechRate)
                setOnCompletionListener {
                    if (!isPaused) {
                        currentIndex++
                        playCurrentSentence()
                    }
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error: $what, $extra")
                    playSystemTts(sentences.getOrNull(currentIndex) ?: "")
                    true
                }
                start()
                val player = this
                val index = currentIndex
                val cues = wordCues(sentences[index], duration.toLong())
                cueJob?.cancel()
                cueJob = playerScope.launch {
                    for ((ms, offset) in cues) {
                        while (isPaused || player.currentPosition < ms) delay(30)
                        mark(index, offset)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing audio file", e)
            playSystemTts(sentences.getOrNull(currentIndex) ?: "")
        }
    }

    private fun playSystemTts(text: String) {
        val start = wordOffset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
        val spoken = if (start > 0) text.substring(start) else text
        if (spoken.isBlank()) return
        if (!isSystemTtsReady) {
            pendingSystemTtsText = spoken
            usingSystemTts = true
            return
        }

        speechStartOffset = start
        usingSystemTts = true
        applySystemTtsLocale(activeLocale)
        systemTts?.setSpeechRate(speechRate)
        systemTts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, utterance())
        playJob?.cancel()
    }

    fun pause() {
        isPaused = true
        eleven?.pause()
        phonon?.pause()
        pendingSystemTtsText = null
        mediaPlayer?.let {
            if (it.isPlaying) it.pause()
        }
        systemTts?.stop()
        updateMediaSessionState(playing = false)
        onStateChanged(false)
    }

    fun resume() {
        if (!isActive || !isPaused) return
        isPaused = false
        if (loadingPage) {
            updateMediaSessionState(playing = true)
            onStateChanged(true)
            return
        }
        if (eleven != null && playJob?.isActive == true) {
            eleven?.resume()
            updateMediaSessionState(playing = true)
            onStateChanged(true)
            return
        }
        phonon?.let {
            it.resume()
            updateMediaSessionState(playing = true)
            onStateChanged(true)
            return
        }
        mediaPlayer?.let {
            it.start()
            updateMediaSessionState(playing = true)
            onStateChanged(true)
            return
        }
        playCurrentSentence()
    }

    fun stepWord(delta: Int) {
        if (!isActive || loadingPage || sentences.isEmpty()) return
        val (nextIndex, nextOffset) = stepWordOffset(sentences, currentIndex, wordOffset, delta)
        jumpTo(nextIndex, nextOffset)
    }

    fun seekToOffset(textOffset: Int) {
        if (!isActive || loadingPage || sentences.isEmpty()) return
        val (nextIndex, nextOffset) = seekWordTarget(offsets, sentences, textOffset)
        jumpTo(nextIndex, nextOffset)
    }

    private fun jumpTo(index: Int, offset: Int) {
        val safeIndex = index.coerceIn(0, sentences.lastIndex)
        val safeOffset = offset.coerceIn(0, (sentences[safeIndex].length - 1).coerceAtLeast(0))
        generation++
        cueJob?.cancel()
        playJob?.cancel()
        eleven?.stop()
        phonon?.close()
        phonon = null
        mediaPlayer?.stop()
        systemTts?.stop()
        currentIndex = safeIndex
        wordOffset = safeOffset
        elevenOffset = safeOffset
        speechStartOffset = safeOffset
        onSentenceChanged(currentIndex, sentences[currentIndex])
        mark(currentIndex, safeOffset)
        if (!isPaused) playCurrentSentence()
    }

    fun nextSentence() {
        if (!isActive || loadingPage) return
        if (currentIndex < sentences.size - 1) {
            elevenOffset = 0
            wordOffset = 0
            speechStartOffset = 0
            eleven?.stop()
            mediaPlayer?.stop()
            systemTts?.stop()
            currentIndex++
            playCurrentSentence()
        }
    }

    fun previousSentence() {
        if (!isActive || loadingPage) return
        if (currentIndex > 0) {
            elevenOffset = 0
            wordOffset = 0
            speechStartOffset = 0
            eleven?.stop()
            mediaPlayer?.stop()
            systemTts?.stop()
            currentIndex--
            playCurrentSentence()
        }
    }

    fun stop() {
        readAhead = { null }
        onSpokenPage = {}
        eleven?.close()
        eleven = null
        laptop?.close()
        laptop = null
        loadingPage = false
        cueJob?.cancel()
        generation++
        phononFailed = false
        phonon?.close()
        phonon = null
        isPaused = false
        isActive = false
        pendingSystemTtsText = null
        usingSystemTts = false
        playJob?.cancel()
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null

        try {
            systemTts?.stop()
        } catch (_: Exception) {}

        updateMediaSessionState(playing = false, stopped = true)
        onStateChanged(false)
    }

    fun release() {
        stop()
        playerScope.cancel()
        systemTts?.shutdown()
        systemTts = null
        runCatching { mediaSession?.release() }
        mediaSession = null
    }
}
