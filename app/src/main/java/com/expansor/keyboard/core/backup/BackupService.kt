package com.expansor.keyboard.core.backup

import android.content.Context
import android.net.Uri
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.store.CommandRepository
import com.expansor.keyboard.core.store.PersonalDictionaryRepository
import com.expansor.keyboard.core.store.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID

/**
 * Export/import of everything the user created, through the Storage Access Framework.
 *
 * The screens hand over a `content://` [Uri] obtained from
 * `ActivityResultContracts.CreateDocument` / `OpenDocument`; this class never touches a path
 * and never asks for a storage permission. All parsing lives in [BackupCodec] (pure, unit
 * tested); this file only does IO and applies the result.
 *
 * **Atomicity.** Each repository is written in one shot — `CommandRepository.replaceAll` and
 * `PersonalDictionaryRepository.replaceAll` swap the whole list under a lock and persist
 * through a temp-file rename, and `SettingsRepository.write` is a single DataStore edit. The
 * three are applied dictionary → settings → commands (the user's typing data last) and, if a
 * write fails, the previous snapshot is written back, so the device is never left with half a
 * backup applied.
 */
class BackupService(
    context: Context,
    private val commands: CommandRepository,
    private val settings: SettingsRepository,
    private val personalDictionary: PersonalDictionaryRepository,
    private val appVersion: String = ""
) {

    private val appContext: Context = context.applicationContext

    // ------------------------------------------------------------------ export

    suspend fun exportTo(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        val commandList = commands.commands.value
        val words = personalDictionary.words.value
        val payload = BackupCodec.encode(
            commands = commandList,
            settings = settings.current,
            words = words,
            appVersion = appVersion
        )
        val bytes = payload.toByteArray(Charsets.UTF_8)
        try {
            val stream = appContext.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext BackupResult.IoError(BackupError.WRITE_FAILED, "no-stream")
            stream.use {
                it.write(bytes)
                it.flush()
            }
        } catch (e: SecurityException) {
            return@withContext BackupResult.IoError(BackupError.PERMISSION_DENIED, e.message)
        } catch (e: IOException) {
            return@withContext BackupResult.IoError(BackupError.WRITE_FAILED, e.message)
        } catch (e: RuntimeException) {
            return@withContext BackupResult.IoError(BackupError.WRITE_FAILED, e.message)
        }
        BackupResult.Exported(
            commands = commandList.size,
            words = words.size,
            bytes = bytes.size
        )
    }

    // ------------------------------------------------------------------ import

    suspend fun importFrom(uri: Uri, mode: ImportMode): BackupResult = withContext(Dispatchers.IO) {
        val bytes = when (val read = readCapped(uri)) {
            is Read.Ok -> read.bytes
            is Read.Failed -> return@withContext read.result
        }
        val decoded = when (val result = BackupCodec.decodeBytes(bytes)) {
            is BackupCodec.Result.Error ->
                return@withContext BackupResult.InvalidFile(result.error, result.detail)
            is BackupCodec.Result.Ok -> result.decoded
        }
        apply(decoded, mode)
    }

    private suspend fun apply(decoded: BackupCodec.Decoded, mode: ImportMode): BackupResult {
        // Snapshot everything before touching anything: this is the rollback point.
        val previousCommands = commands.commands.value
        val previousWords = personalDictionary.words.value
        val previousSettings = settings.current

        val nextCommands: List<Command>
        val nextWords: List<String>
        val settingsToWrite: Settings?
        val added: Int
        val replaced: Int

        when (mode) {
            ImportMode.MERGE -> {
                val taken = previousCommands.mapTo(HashSet()) { it.trigger.lowercase(Locale.ROOT) }
                val additions = ArrayList<Command>(decoded.commands.size)
                for (command in decoded.commands) {
                    // Always mint a fresh id: ids come from another device and could collide.
                    if (taken.add(command.trigger.lowercase(Locale.ROOT))) {
                        additions.add(command.copy(id = UUID.randomUUID().toString()))
                    }
                }
                val knownWords = previousWords.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
                val newWords = decoded.words.filter { knownWords.add(it.lowercase(Locale.ROOT)) }
                nextCommands = previousCommands + additions
                nextWords = previousWords.toList() + newWords
                // MERGE is explicitly "do not touch my appearance/behaviour"; the UI says so.
                settingsToWrite = null
                added = additions.size
                replaced = 0
            }

            ImportMode.REPLACE -> {
                nextCommands = decoded.commands.map { command ->
                    if (command.id.isBlank()) command.copy(id = UUID.randomUUID().toString()) else command
                }
                nextWords = decoded.words
                settingsToWrite = decoded.settings
                added = 0
                replaced = nextCommands.size
            }
        }

        return try {
            if (nextWords.size != previousWords.size || nextWords.any { !previousWords.contains(it) }) {
                personalDictionary.replaceAll(nextWords)
            }
            settingsToWrite?.let { settings.write(it) }
            commands.replaceAll(nextCommands)
            BackupResult.Success(added = added, replaced = replaced, skipped = decoded.skippedCommands)
        } catch (e: Throwable) {
            rollback(previousCommands, previousWords, previousSettings)
            BackupResult.IoError(BackupError.WRITE_FAILED, e.message)
        }
    }

    /** Best effort: put back the snapshot taken before [apply] started. */
    private suspend fun rollback(
        previousCommands: List<Command>,
        previousWords: Set<String>,
        previousSettings: Settings
    ) {
        runCatching { personalDictionary.replaceAll(previousWords) }
        runCatching { commands.replaceAll(previousCommands) }
        runCatching { settings.write(previousSettings) }
    }

    // ------------------------------------------------------------------ io helpers

    private sealed interface Read {
        class Ok(val bytes: ByteArray) : Read
        class Failed(val result: BackupResult) : Read
    }

    /**
     * Reads at most [BackupCodec.MAX_FILE_BYTES] + 1 bytes so a mistakenly picked 2 GB video
     * is refused without allocating it.
     */
    private fun readCapped(uri: Uri): Read {
        val stream = try {
            appContext.contentResolver.openInputStream(uri)
        } catch (e: SecurityException) {
            return Read.Failed(BackupResult.IoError(BackupError.PERMISSION_DENIED, e.message))
        } catch (e: IOException) {
            return Read.Failed(BackupResult.IoError(BackupError.READ_FAILED, e.message))
        } catch (e: RuntimeException) {
            return Read.Failed(BackupResult.IoError(BackupError.READ_FAILED, e.message))
        } ?: return Read.Failed(BackupResult.IoError(BackupError.READ_FAILED, "no-stream"))

        return try {
            stream.use { input ->
                val buffer = ByteArrayOutputStream(16 * 1024)
                val chunk = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > BackupCodec.MAX_FILE_BYTES) {
                        return Read.Failed(
                            BackupResult.InvalidFile(
                                BackupError.TOO_LARGE,
                                total.toString()
                            )
                        )
                    }
                    buffer.write(chunk, 0, read)
                }
                Read.Ok(buffer.toByteArray())
            }
        } catch (e: IOException) {
            Read.Failed(BackupResult.IoError(BackupError.READ_FAILED, e.message))
        } catch (e: RuntimeException) {
            Read.Failed(BackupResult.IoError(BackupError.READ_FAILED, e.message))
        }
    }
}
