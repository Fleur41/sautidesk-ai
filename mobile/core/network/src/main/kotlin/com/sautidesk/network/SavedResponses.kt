package com.sautidesk.network

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/**
 * The server's last answers, to show while it cannot be reached. They hold customers' details, so
 * [folder] must be private to the app and left out of backups. Old ones are removed by themselves.
 */
class SavedResponses(
    private val folder: File,
    private val keepFor: Duration = Duration.ofDays(7),
    private val limit: Int = 200,
) {
    class Saved(val text: String, val at: Instant)

    /** Changes when everything is erased, so an answer that was still on its way is not saved after that. */
    var round = 0
        @Synchronized get
        private set

    @Synchronized
    fun write(key: String, text: String, round: Int) {
        if (round != this.round) return
        try {
            folder.mkdirs()
            val new = File(folder, "new") // Renamed when complete, so a crash cannot leave half an answer.
            new.writeText(text)
            new.renameTo(file(key))
            prune()
        } catch (_: IOException) {
            // The phone may be full. The app works without a saved copy.
        }
    }

    @Synchronized
    fun read(key: String): Saved? {
        val file = file(key)
        val at = Instant.ofEpochMilli(file.lastModified())
        if (at < Instant.now() - keepFor) return null
        return try {
            Saved(file.readText(), at)
        } catch (_: IOException) {
            null
        }
    }

    /** Also run at start-up, so that old copies go even when nothing new is saved. */
    @Synchronized
    fun prune() {
        val oldest = (Instant.now() - keepFor).toEpochMilli()
        folder.listFiles().orEmpty().sortedByDescending(File::lastModified)
            .forEachIndexed { index, file -> if (index >= limit || file.lastModified() < oldest) file.delete() }
    }

    @Synchronized
    fun clear() {
        round++
        folder.listFiles()?.forEach(File::delete)
    }

    private fun file(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(folder, hash.joinToString("") { "%02x".format(it) })
    }
}
