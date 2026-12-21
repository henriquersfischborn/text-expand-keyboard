package com.expansor.keyboard.core.store

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Crash-safe text file IO.
 *
 * Writes go to a unique sibling `.tmp` file which is fsync'ed and then atomically moved over the
 * target, so an interrupted write can never lose or truncate the user's data. All operations are
 * small (kilobytes) and only run on user-visible actions, never while typing.
 *
 * Two guarantees this file is responsible for:
 *  * **atomic replacement** — the target is never deleted first; on Linux the move replaces it
 *    in one step, so a crash leaves either the old file or the new one, never none;
 *  * **serialized writes per file** — two mutations fired at the same time cannot interleave
 *    inside the same JSON file, and they land in the order they were requested.
 */
object AtomicFiles {

    /** One monitor per target path, so concurrent writers take turns. */
    private val locks = ConcurrentHashMap<String, Any>()

    fun readText(file: File): String? = try {
        if (file.isFile) file.readText(StandardCharsets.UTF_8) else null
    } catch (_: Throwable) {
        null
    }

    /**
     * Writes [content] to [file] atomically.
     *
     * @param isStillWanted evaluated **inside** the per-file lock, just before writing: a caller
     *   can use it to refuse to write a snapshot a newer mutation already superseded. Checking
     *   outside the lock raced with the writer that was waiting for it.
     */
    fun writeText(
        file: File,
        content: String,
        isStillWanted: () -> Boolean = { true }
    ): Boolean {
        val parent = file.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false
        val lock = locks.getOrPut(file.absolutePath) { Any() }
        synchronized(lock) {
            if (!isStillWanted()) return false
            val tmp = try {
                File.createTempFile("${file.name}.", ".tmp", parent)
            } catch (_: Throwable) {
                return false
            }
            return try {
                FileOutputStream(tmp).use { out ->
                    out.write(content.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    out.fd.sync()
                }
                replace(tmp, file)
            } catch (_: Throwable) {
                tmp.delete()
                false
            }
        }
    }

    /** Moves [tmp] over [target] in one step, falling back to a plain rename. */
    private fun replace(tmp: File, target: File): Boolean {
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
            return true
        } catch (_: Throwable) {
            // Filesystems without atomic move support: a plain rename still replaces the target.
        }
        return tmp.renameTo(target)
    }
}
