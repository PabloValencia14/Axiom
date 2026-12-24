package org.readera.openreadera.ui

import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readera.openreadera.ui.reader.ReaderEventBus
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ReaderVolumeKeysTest {
    @After fun reset() { ReaderEventBus.volumeKeysTurnPages = false }

    @Test fun volumeKeysAreOnlyConsumedWhenEnabled() {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)
        val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)
        assertFalse(ReaderEventBus.dispatchKeyEvent(down))
        ReaderEventBus.volumeKeysTurnPages = true
        assertTrue(ReaderEventBus.dispatchKeyEvent(down))
        assertTrue(ReaderEventBus.dispatchKeyEvent(up))
    }
}
