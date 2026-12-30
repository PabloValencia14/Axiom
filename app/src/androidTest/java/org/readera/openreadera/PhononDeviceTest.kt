package org.readera.openreadera

import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.readera.openreadera.tts.*
import org.readera.openreadera.data.preferences.ReaderPreferences

class PhononDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun voices() = runBlocking {
        if (InstrumentationRegistry.getArguments().getString("phononDownload") == "true") {
            PhononPack.install(context) {}
        }
        assumeTrue(PhononPack.installed(context))
        val prefs = ReaderPreferences(context)
        val old = prefs.phononVoice.value
        val online = prefs.useNeuralTtsOnline.value
        val hashes = mutableSetOf<Int>()
        try {
            for (voice in PhononPack.voices) {
                prefs.selectPhononVoice(voice)
                check(ReaderPreferences(context).phononVoice.value == voice)
                PhononEngine(PhononPack.dir(context), voice).use {
                    val audio = it.samples("Clara abrió la ventana y escuchó la lluvia.") { false }.first()
                    check(audio.any { sample -> sample > .01f })
                    check(hashes.add(audio.contentHashCode()))
                }
            }
            check(hashes.size == 13)
        } finally {
            prefs.selectPhononVoice(old)
            prefs.updateUseNeuralTtsOnline(online)
        }
    }

    @Test fun endurance() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("phononEndurance") == "true")
        check(PhononPack.installed(context))
        val activity = InstrumentationRegistry.getInstrumentation().startActivitySync(
            android.content.Intent(context, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        withContext(Dispatchers.Main) {
            activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val playback = PhononPlayback()
            playback.rate(2f)
            val lines = listOf("Al caer la tarde, Clara abrió la ventana y escuchó la lluvia sobre los tejados.",
                "¿Te has fijado en el silencio que queda cuando pasa el último tren?",
                "En informática, la memoria caché reduce el tiempo de acceso a los datos.")
            val start = SystemClock.elapsedRealtime()
            var last = 0
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                playback.play(PhononPack.dir(context), "Iker", List(900) { lines[it % 3] }, 0) {
                    check(it == last + 1)
                    last = it
                }
            }
            try {
                val field = PhononPlayback::class.java.getDeclaredField("track").apply { isAccessible = true }
                val track = field.get(playback) as AudioTrack
                track.setVolume(0f)
                withTimeout(30000) { while (track.playbackHeadPosition == 0) delay(20) }
                Log.i("PhononQA", "startupMs="+(SystemClock.elapsedRealtime()-start))
                repeat(20) {
                    delay(60000)
                    Log.i("PhononQA", "min=${it+1} index=$last head=${track.playbackHeadPosition} underruns=${track.underrunCount}")
                }
                check(track.playbackHeadPosition > 56000000 && track.underrunCount == 0)
            } finally {
                activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                job.cancelAndJoin()
            }
        }
    }
}
