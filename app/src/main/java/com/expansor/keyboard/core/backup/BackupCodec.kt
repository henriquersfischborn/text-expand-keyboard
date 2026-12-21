package com.expansor.keyboard.core.backup

import com.expansor.keyboard.core.expansion.TriggerValidator
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Settings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/**
 * The on-disk backup document.
 *
 * ```
 * {
 *   "format": "expansor-backup",
 *   "version": 1,
 *   "exportedAt": 1767225600000,
 *   "appVersion": "1.0.0",
 *   "commands": [ { "id": "...", "trigger": "bomdia", "name": "...", "body": "...", ... } ],
 *   "settings": { "themeMode": "SYSTEM", "accent": "MINT", ... },
 *   "personalDictionary": [ "henrique", "expansor" ]
 * }
 * ```
 *
 * A plain `commands.json` (just `version` + `commands`) is accepted too, so a hand-copied
 * command file can be imported without conversion.
 */
@Serializable
data class BackupDocument(
    val format: String = BackupCodec.FORMAT,
    val version: Int = BackupCodec.CURRENT_VERSION,
    val exportedAt: Long = 0L,
    val appVersion: String = "",
    val commands: List<Command> = emptyList(),
    val settings: Settings? = null,
    val personalDictionary: List<String> = emptyList()
)

/**
 * Pure JSON codec of the backup format: no Android types, so every rule below is covered by
 * JVM unit tests (`BackupCodecTest`).
 *
 * Parsing is deliberately forgiving in two directions and strict in one:
 *
 *  * **forgiving forward** — unknown keys of a newer app are ignored
 *    (`ignoreUnknownKeys`), unknown enum values fall back to their default
 *    (`coerceInputValues`), and a command that cannot be read is skipped instead of
 *    discarding the whole file;
 *  * **forgiving backward** — every field except `version` has a default, and a document
 *    with only `commands` (the old `commands.json`) is a valid backup;
 *  * **strict** — the `version` field is mandatory and a file from a *newer* format is
 *    refused with [BackupError.UNSUPPORTED_VERSION] rather than partially understood, and
 *    nothing is written to the device unless the whole document parses.
 */
object BackupCodec {

    /** Marker written into every file so a stray JSON file is easy to recognise. */
    const val FORMAT = "expansor-backup"

    /** Version of the format this build writes. See `docs/research/D-APP-notes.md`. */
    const val CURRENT_VERSION = 1

    /** Oldest version this build can still read. */
    const val MIN_SUPPORTED_VERSION = 1

    /** Hard ceiling for a backup document: 5 MiB. A real backup is a few kilobytes. */
    const val MAX_FILE_BYTES = 5 * 1024 * 1024

    /** Shortest/longest personal-dictionary word, mirroring `PersonalDictionaryRepository`. */
    private const val MIN_WORD = 2
    private const val MAX_WORD = 40

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }

    // ------------------------------------------------------------------ decode result

    /** A parsed and sanitized backup, ready to be applied. */
    data class Decoded(
        val version: Int,
        val commands: List<Command>,
        val settings: Settings?,
        val words: List<String>,
        /** Commands present in the file that were unreadable or had an invalid/duplicated trigger. */
        val skippedCommands: Int
    )

    sealed interface Result {
        data class Ok(val decoded: Decoded) : Result
        data class Error(val error: BackupError, val detail: String? = null) : Result
    }

    // ------------------------------------------------------------------ encode

    /**
     * Serializes a complete backup. [exportedAt] and [appVersion] are parameters (not read
     * from the clock/build) so tests get byte-stable output.
     */
    fun encode(
        commands: List<Command>,
        settings: Settings?,
        words: Collection<String>,
        exportedAt: Long = System.currentTimeMillis(),
        appVersion: String = ""
    ): String {
        val document = BackupDocument(
            format = FORMAT,
            version = CURRENT_VERSION,
            exportedAt = exportedAt,
            appVersion = appVersion,
            commands = commands,
            settings = settings,
            personalDictionary = words.toList().sorted()
        )
        return json.encodeToString(BackupDocument.serializer(), document)
    }

    // ------------------------------------------------------------------ decode

    fun decode(raw: String, maxBytes: Int = MAX_FILE_BYTES): Result {
        if (raw.length > maxBytes) {
            return Result.Error(BackupError.TOO_LARGE)
        }
        if (raw.isBlank()) {
            return Result.Error(BackupError.EMPTY_FILE)
        }
        val root = try {
            json.parseToJsonElement(raw)
        } catch (e: Throwable) {
            return Result.Error(BackupError.NOT_JSON, e.message)
        }
        if (root !is JsonObject) {
            return Result.Error(BackupError.WRONG_SHAPE, "not-a-json-object")
        }
        return decodeObject(root)
    }

    /** Same as [decode] but measuring the UTF-8 size, which is what the file actually weighs. */
    fun decodeBytes(bytes: ByteArray, maxBytes: Int = MAX_FILE_BYTES): Result {
        if (bytes.size > maxBytes) return Result.Error(BackupError.TOO_LARGE)
        if (bytes.isEmpty()) return Result.Error(BackupError.EMPTY_FILE)
        return decode(bytes.toString(Charsets.UTF_8), maxBytes)
    }

    private fun decodeObject(root: JsonObject): Result {
        val versionElement = root["version"]
            ?: return Result.Error(BackupError.WRONG_SHAPE, "missing-version")
        val version = (versionElement as? JsonPrimitive)?.let { primitive ->
            if (primitive.isString) null else primitive.content.toIntOrNull()
        } ?: return Result.Error(BackupError.WRONG_SHAPE, "bad-version")
        if (version <= 0) return Result.Error(BackupError.WRONG_SHAPE, "bad-version")
        if (version > CURRENT_VERSION) {
            return Result.Error(BackupError.UNSUPPORTED_VERSION, version.toString())
        }
        if (version < MIN_SUPPORTED_VERSION) {
            return Result.Error(BackupError.UNSUPPORTED_VERSION, version.toString())
        }

        val commandsElement = root[FIELD_COMMANDS]?.takeIf { it !is JsonNull }
        val wordsElement = root[FIELD_WORDS]?.takeIf { it !is JsonNull }
        val settingsElement = root[FIELD_SETTINGS]?.takeIf { it !is JsonNull }
        if (commandsElement == null && wordsElement == null && settingsElement == null) {
            return Result.Error(BackupError.NO_CONTENT)
        }
        // A field that is present but holds the wrong kind of value is a malformed document, not
        // an empty one: telling the user "wrong shape" is more useful than "no content".
        if (commandsElement != null && commandsElement !is JsonArray) {
            return Result.Error(BackupError.WRONG_SHAPE, "commands-not-a-list")
        }
        if (wordsElement != null && wordsElement !is JsonArray) {
            return Result.Error(BackupError.WRONG_SHAPE, "words-not-a-list")
        }

        // ---- commands: decoded one by one so a single broken entry cannot lose the rest
        var skipped = 0
        val seen = HashSet<String>()
        val commands = ArrayList<Command>()
        if (commandsElement != null) {
            for (element in commandsElement) {
                val command = readCommand(element)
                val trigger = command?.let { sanitizeTrigger(it.trigger) }
                if (command == null || trigger == null || !seen.add(trigger)) {
                    skipped++
                    continue
                }
                commands.add(command.copy(trigger = trigger))
            }
        }

        // ---- settings: an object we cannot read is dropped, never a reason to fail the import
        if (settingsElement != null && settingsElement !is JsonObject) {
            return Result.Error(BackupError.WRONG_SHAPE, "settings-not-an-object")
        }
        val settings = readSettings(settingsElement)

        // ---- personal dictionary
        val words = ArrayList<String>()
        if (wordsElement != null) {
            val seenWords = HashSet<String>()
            for (element in wordsElement) {
                val word = (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
                val clean = word.trim()
                if (!isUsableWord(clean)) continue
                if (seenWords.add(clean.lowercase(Locale.ROOT))) words.add(clean)
            }
        }

        return Result.Ok(Decoded(version, commands, settings, words, skipped))
    }

    private fun readCommand(element: JsonElement): Command? {
        if (element !is JsonObject) return null
        return try {
            json.decodeFromJsonElement(Command.serializer(), element)
        } catch (_: Throwable) {
            null
        }
    }

    private fun readSettings(element: JsonElement?): Settings? {
        if (element !is JsonObject) return null
        return try {
            json.decodeFromJsonElement(Settings.serializer(), element)
        } catch (_: Throwable) {
            // A newer app may have saved a value this build cannot represent. Falling back to
            // the defaults here would silently reset the user's configuration on REPLACE, so
            // the caller keeps the current settings by receiving null.
            null
        }
    }

    /**
     * Applies exactly the rule [TriggerValidator] enforces on the editor: prefix removed,
     * lower-case, `a-z 0-9 _ -`, 1..32 characters. Using the validator itself keeps a single
     * source of truth for the alphabet.
     */
    private fun sanitizeTrigger(raw: String): String? {
        if (raw.isBlank()) return null
        return when (val result = TriggerValidator.validate(raw, emptyList(), null, "/")) {
            is TriggerValidator.Result.Ok -> result.trigger
            is TriggerValidator.Result.Error -> null
        }
    }

    /** Mirrors the acceptance rule of `PersonalDictionaryRepository.add`. */
    private fun isUsableWord(word: String): Boolean {
        if (word.length !in MIN_WORD..MAX_WORD) return false
        if (word.any { it.isWhitespace() }) return false
        return word.any { it.isLetter() }
    }

    private const val FIELD_COMMANDS = "commands"
    private const val FIELD_SETTINGS = "settings"
    private const val FIELD_WORDS = "personalDictionary"
}
