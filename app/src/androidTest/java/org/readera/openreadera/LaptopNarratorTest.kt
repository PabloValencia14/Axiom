package org.readera.openreadera

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.readera.openreadera.tts.LaptopNarrator
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.File

class LaptopNarratorTest {
    @Test fun remote() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("remote") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        LaptopNarrator(context, "Serena").use { client ->
            listOf("En el pueblo, nadie se atrevía a hablar del faro.", "Su padre había muerto en el mar veinte años atrás.").forEachIndexed { i, text ->
                val t = System.nanoTime()
                val pcm = client.synthesize(text)
                check(pcm.size > 24000 && pcm.any { it > .01f })
                android.util.Log.i("AxiomRemoteQA", "wall=${(System.nanoTime()-t)/1e9} duration=${pcm.size/24000.0}")
                val b = ByteBuffer.allocate(pcm.size*4).order(ByteOrder.LITTLE_ENDIAN)
                b.asFloatBuffer().put(pcm)
                File(context.cacheDir, "qa$i.raw").writeBytes(b.array())
            }
        }
    }
}
