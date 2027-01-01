package org.readera.openreadera

import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.readera.openreadera.tts.*

class NarrationDeviceTest {
    @Test fun backgroundNarration() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("narration") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(PhononPack.installed(context))
        withContext(Dispatchers.Main) {
            var words = 0
            var pages = 0
            val finished = CompletableDeferred<Unit>()
            lateinit var player: NaturalTtsPlayer
            val text = "Al caer la tarde, Clara abrió la ventana y escuchó la lluvia sobre los tejados. "
            fun page(number: Int) {
                player.metadata("Axiom QA", "Narración", number, null)
                player.start(text.repeat(if (number == 0) 2 else 9), continuing = number > 0)
            }
            player = NaturalTtsPlayer(context, { _, _ -> }, {}, { error(it) }, initialVoice = "Iker",
                onWord = { words++ }, onPageEnd = {
                    pages++
                    if (pages < 4) {
                        launch { yield(); page(pages) }
                        true
                    } else {
                        finished.complete(Unit)
                        false
                    }
                })
            fun field(obj: Any, name: String) = obj.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(obj)
            val mute = launch {
                var old: AudioTrack? = null
                while (isActive) {
                    val track = field(player, "phonon")?.let { field(it, "track") as? AudioTrack }
                    if (track != null && old !== track) {
                        track.setVolume(0f)
                        old = track
                    }
                    delay(30)
                }
            }
            try {
                page(0)
                val session = field(player, "mediaSession") as MediaSession
                val controller = session.controller
                withTimeout(30000) { while (words < 3) delay(50) }
                controller.transportControls.pause()
                delay(500)
                check(controller.playbackState?.state == PlaybackState.STATE_PAUSED)
                controller.transportControls.play()
                delay(500)
                check(controller.playbackState?.state == PlaybackState.STATE_PLAYING)
                controller.transportControls.skipToNext()
                withTimeout(30000) { while (pages < 1) delay(100) }
                withTimeout(10000) {
                    while (controller.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)?.endsWith("2") != true) delay(50)
                }
                withTimeout(210000) { finished.await() }
                check(pages == 4 && words > 350)
                check(!player.isActiveForPlayback)
            } finally {
                mute.cancel()
                player.release()
            }
        }
    }
}
