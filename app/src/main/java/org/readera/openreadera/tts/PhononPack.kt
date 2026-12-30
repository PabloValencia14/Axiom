package org.readera.openreadera.tts

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

object PhononPack {
    val voices = listOf("Noa", "Lucia-Sol", "Candela", "Celia", "Alba", "Alicia", "Nerea",
        "Marcos", "Borja", "Iker", "Nuno", "Izan", "Guillermo")
    fun label(id: String) = if (id == "Lucia-Sol") "Lucía-Sol" else id
    fun dir(context: Context) = File(context.noBackupFilesDir, "phonon-v1")
    private val lock = Mutex()
    private val client by lazy { OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build() }

    private fun manifest(context: Context) = context.assets.open("phonon.tsv").bufferedReader().useLines {
        lines -> lines.map { it.split('\t') }.toList()
    }

    fun installed(context: Context) = manifest(context).all { (name, size) ->
        File(dir(context), name).length() == size.toLong()
    }

    suspend fun install(context: Context, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val root = dir(context).apply { mkdirs() }
            val files = manifest(context)
            val total = files.sumOf { it[1].toLong() }
            var completed = 0L
            for ((name, size, hash, url) in files) {
                ensureActive()
                val target = File(root, name)
                val temp = File(root, "$name.part")
                val digest = MessageDigest.getInstance("SHA-256")
                fun valid(file: File): Boolean {
                    if (file.length() != size.toLong()) return false
                    file.inputStream().use { input ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                        }
                    }
                    return digest.digest().joinToString("") { "%02x".format(it) } == hash
                }
                if (!valid(target)) {
                    try {
                        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                            check(response.isSuccessful)
                            response.body!!.byteStream().use { input ->
                                temp.outputStream().use { output ->
                                    val buffer = ByteArray(65536)
                                    var written = 0L
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        written += n
                                        check(written <= size.toLong())
                                        output.write(buffer, 0, n)
                                        progress(((completed + written) * 100 / total).toInt())
                                    }
                                }
                            }
                        }
                        check(valid(temp) && temp.renameTo(target))
                    } finally {
                        temp.delete()
                    }
                }
                completed += size.toLong()
            }
        }
    }
}
