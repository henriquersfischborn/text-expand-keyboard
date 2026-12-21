package com.expansor.keyboard.core.store

import android.content.Context
import com.expansor.keyboard.core.expansion.TriggerValidator
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.CommandFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Source of truth for the user's commands.
 *
 * Storage: a single JSON file in the app's private storage, loaded once when the process
 * starts (it is a few kilobytes even with hundreds of commands) and kept in memory as an
 * immutable list behind a [StateFlow]. Both the IME and the management UI observe the same
 * flow, so editing a command is reflected in the keyboard immediately.
 */
class CommandRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val json: Json = DEFAULT_JSON
) {
    private val file = File(context.filesDir, FILE_NAME)
    private val _commands = MutableStateFlow<List<Command>>(emptyList())
    val commands: StateFlow<List<Command>> = _commands.asStateFlow()

    /** Serializes read-modify-write cycles so two quick edits cannot lose each other. */
    private val writeLock = Any()

    /** Monotonic snapshot counter: only the newest write may reach the disk (see [persist]). */
    @Volatile
    private var writeRevision = 0

    init {
        // Read off the main thread: this object is built while the IME is starting, and a
        // blocking file read there delays the first frame of the keyboard.
        scope.launch {
            val loaded = load()
            synchronized(writeLock) {
                // If an edit already happened, its file is newer than what we just read.
                if (writeRevision == 0) _commands.value = loaded
            }
        }
    }

    // ---------------------------------------------------------------- mutations

    fun add(command: Command): Command {
        val stored = command.copy(
            id = command.id.ifEmpty { UUID.randomUUID().toString() },
            createdAt = if (command.createdAt == 0L) System.currentTimeMillis() else command.createdAt,
            updatedAt = System.currentTimeMillis()
        )
        mutate { it + stored }
        return stored
    }

    fun update(command: Command): Command {
        val updated = command.copy(updatedAt = System.currentTimeMillis())
        mutate { list -> list.map { if (it.id == updated.id) updated else it } }
        return updated
    }

    fun delete(id: String) = mutate { list -> list.filterNot { it.id == id } }

    fun duplicate(id: String): Command? {
        val source = _commands.value.firstOrNull { it.id == id } ?: return null
        val trigger = TriggerValidator.uniqueFrom(source.trigger, _commands.value)
        return add(
            source.copy(
                id = UUID.randomUUID().toString(),
                trigger = trigger,
                name = "${source.displayName} (cópia)",
                createdAt = 0L
            )
        )
    }

    fun setEnabled(id: String, enabled: Boolean) = mutate { list ->
        list.map { if (it.id == id) it.copy(enabled = enabled, updatedAt = System.currentTimeMillis()) else it }
    }

    fun setFavorite(id: String, favorite: Boolean) = mutate { list ->
        list.map { if (it.id == id) it.copy(favorite = favorite, updatedAt = System.currentTimeMillis()) else it }
    }

    /**
     * Replaces the whole list (used by backup import). Commands whose trigger collides
     * case-insensitively are dropped, keeping the first occurrence, so an import can never
     * leave the index in an ambiguous state.
     */
    fun replaceAll(commands: List<Command>): List<Command> {
        val seen = HashSet<String>()
        val clean = commands.filter { c ->
            val t = c.trigger.lowercase()
            t.isNotEmpty() && seen.add(t)
        }
        mutate { clean }
        return clean
    }

    fun mergeImported(imported: List<Command>): List<Command> {
        val byTrigger = _commands.value.associateBy { it.trigger.lowercase() }.toMutableMap()
        val added = ArrayList<Command>()
        for (c in imported) {
            val key = c.trigger.lowercase()
            if (key.isEmpty() || byTrigger.containsKey(key)) continue
            val copy = c.copy(id = UUID.randomUUID().toString())
            byTrigger[key] = copy
            added.add(copy)
        }
        if (added.isNotEmpty()) mutate { it + added }
        return added
    }

    // ---------------------------------------------------------------- io

    private fun mutate(transform: (List<Command>) -> List<Command>) {
        synchronized(writeLock) {
            val next = transform(_commands.value)
            _commands.value = next
            persist(next)
        }
    }

    private fun persist(list: List<Command>) {
        val payload = json.encodeToString(CommandFile.serializer(), CommandFile(commands = list))
        // Writes are asynchronous, so only the newest snapshot is allowed to land. The test runs
        // inside the file lock: checking it before the lock let a stale write overtake a newer one.
        val revision = ++writeRevision
        scope.launch {
            val wrote = AtomicFiles.writeText(file, payload) { revision >= writeRevision }
            if (!wrote) {
                // Either superseded (fine) or the write failed: retry once if still the newest.
                AtomicFiles.writeText(file, payload) { revision >= writeRevision }
            }
        }
    }

    private fun load(): List<Command> {
        val raw = AtomicFiles.readText(file) ?: return emptyList()
        return try {
            json.decodeFromString(CommandFile.serializer(), raw).commands
        } catch (_: Throwable) {
            // A corrupted file must not brick the keyboard: keep the bad file for inspection
            // and start from an empty list.
            runCatching { file.renameTo(File(file.parentFile, "$FILE_NAME.corrupt")) }
            emptyList()
        }
    }

    companion object {
        private const val FILE_NAME = "commands.json"
        val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
