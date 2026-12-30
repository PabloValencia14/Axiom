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
    initialVoice: String? = null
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

    private var phonon: PhononPlayback? = null
    private var selectedVoice = initialVoice

    fun setVoice(id: String?) {
        if (id == selectedVoice) return
        selectedVoice = id
        phononFailed = false
        if (!isActive) return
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
    private var phononFailed = false
    private var isPaused = false
    private var usingSystemTts = false
    private var pendingSystemTtsText: String? = null
    private var isActive = false
    val isActiveForPlayback: Boolean get() = isActive

    private var speechRate = initialSpeechRate.let { if (it.isFinite()) it.coerceIn(0.5f, 2.0f) else 1.0f }

    fun setSpeechRate(rate: Float) {
        speechRate = if (rate.isFinite()) rate.coerceIn(0.5f, 2.0f) else 1.0f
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
                override fun onDone(utteranceId: String?) {
                    playerScope.launch {
                        if (usingSystemTts && isActive && !isPaused && utteranceId == "readera_chunk_$currentIndex") {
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
                        if (usingSystemTts && isActive && !isPaused && utteranceId == "readera_chunk_$currentIndex") {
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

    fun start(fullText: String, startSentenceIndex: Int = 0) {
        stop()
        val split = splitIntoSentences(fullText)
        if (split.isEmpty()) {
            onError("No hay texto para reproducir.")
            return
        }

        activeLocale = manualLocaleOverride ?: detectLocale(fullText.take(1500))
        applySystemTtsLocale(activeLocale)
        sentences = split
        currentIndex = startSentenceIndex.coerceIn(0, sentences.size - 1)
        isPaused = false
        isActive = true

        playCurrentSentence()
    }

    private fun splitIntoSentences(text: String): List<String> {
        return text
            .split(Regex("""(?<=[.!?])\s+|\n+"""))
            .map { it.trim() }
            .filter { it.length > 1 }
    }

    private fun playCurrentSentence() {
        if (currentIndex >= sentences.size) {
            stop()
            return
        }

        val sentence = sentences[currentIndex]
        onSentenceChanged(currentIndex, sentence)
        onStateChanged(true)
        updateMediaSessionState(playing = true)

        playJob?.cancel()
        phonon?.close()
        phonon = null
        val voice = selectedVoice
        if (voice != null && voice in PhononPack.voices && !phononFailed) {
            usingSystemTts = false
            pendingSystemTtsText = null
            val playback = PhononPlayback()
            phonon = playback
            playback.rate(speechRate)
            if (isPaused) playback.pause()
            playJob = playerScope.launch {
                try {
                    playback.play(PhononPack.dir(context), voice, sentences, currentIndex) { index ->
                        currentIndex = index
                        onSentenceChanged(index, sentences[index])
                    }
                    ensureActive()
                    stop()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    ensureActive()
                    if (e !is Exception && e !is LinkageError) throw e
                    Log.e(TAG, "Phonon unavailable", e)
                    phononFailed = true
                    phonon = null
                    if (!isPaused) playSystemTts(sentences[currentIndex])
                }
            }
            return
        }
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
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing audio file", e)
            playSystemTts(sentences.getOrNull(currentIndex) ?: "")
        }
    }

    private fun playSystemTts(text: String) {
        if (text.isBlank()) return
        if (!isSystemTtsReady) {
            pendingSystemTtsText = text
            usingSystemTts = true
            return
        }

        usingSystemTts = true
        applySystemTtsLocale(activeLocale)
        systemTts?.setSpeechRate(speechRate)
        systemTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "readera_chunk_$currentIndex")
        playJob?.cancel()
    }

    fun pause() {
        isPaused = true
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
        isPaused = false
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

    fun nextSentence() {
        if (currentIndex < sentences.size - 1) {
            mediaPlayer?.stop()
            systemTts?.stop()
            currentIndex++
            playCurrentSentence()
        }
    }

    fun previousSentence() {
        if (currentIndex > 0) {
            mediaPlayer?.stop()
            systemTts?.stop()
            currentIndex--
            playCurrentSentence()
        }
    }

    fun stop() {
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
