package org.readera.openreadera.tts

import android.content.ComponentName
import android.content.Context
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** A scoped connection to the public Android Auto / MediaBrowser library. */
internal class ElevenLibrary(context: Context) : AutoCloseable {
    private val app = context.applicationContext
    private val ready = CompletableDeferred<Boolean>()
    private val browser = MediaBrowser(app,
        ComponentName(ElevenReader.PACKAGE, "io.elevenlabs.player.BackgroundPlayerService"),
        object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() { ready.complete(true) }
            override fun onConnectionFailed() { ready.complete(false) }
            override fun onConnectionSuspended() { ready.complete(false) }
        }, null)

    suspend fun open(): Boolean {
        browser.connect()
        return withTimeoutOrNull(4000) { ready.await() } == true && browser.isConnected
    }

    private suspend fun children(id: String): List<MediaBrowser.MediaItem> {
        val result = CompletableDeferred<List<MediaBrowser.MediaItem>>()
        val callback = object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                result.complete(children.toList())
            }
            override fun onError(parentId: String) { result.complete(emptyList()) }
        }
        browser.subscribe(id,callback)
        return try { withTimeoutOrNull(4000) { result.await() }.orEmpty() }
        finally { browser.unsubscribe(id,callback) }
    }

    suspend fun books(): List<MediaBrowser.MediaItem> {
        val root = children(browser.root)
        val sections = root.filter { it.isBrowsable }.take(4).flatMap { children(it.mediaId!!) }
        val nested = sections.filter { it.isBrowsable && !it.isPlayable }.takeLast(2)
            .flatMap { children(it.mediaId!!) }
        return (root + sections + nested).filter { it.isPlayable }.distinctBy { it.mediaId }
    }

    fun play(id: String) {
        MediaController(app,browser.sessionToken).transportControls.playFromMediaId(id,null)
    }
    override fun close() { browser.disconnect() }
}
