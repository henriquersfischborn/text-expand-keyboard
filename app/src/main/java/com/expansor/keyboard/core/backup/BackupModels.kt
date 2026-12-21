package com.expansor.keyboard.core.backup

/**
 * How an import should combine the file with what is already on the device.
 *
 *  * [MERGE]   — keeps everything the user has and only adds the commands/words whose triggers
 *                do not exist yet. Appearance and behavioural settings are left untouched.
 *  * [REPLACE] — wipes the current commands, personal dictionary and settings and writes the
 *                file's content in their place.
 */
enum class ImportMode { MERGE, REPLACE }

/**
 * Why a file could not be imported.
 *
 * The value is stable and unit-testable; the screens map it to a localized, human sentence
 * (see `BackupScreen`), so the codec never has to know about Android resources.
 */
enum class BackupError {
    /** The picked file has zero bytes or only whitespace. */
    EMPTY_FILE,

    /** Bigger than [BackupCodec.MAX_FILE_BYTES]. Refused before parsing, so we never allocate
     *  an unbounded amount of memory for a file the user did not mean to import. */
    TOO_LARGE,

    /** Not valid JSON at all (truncated download, a photo, a PDF). */
    NOT_JSON,

    /** Valid JSON, but not an Expansor backup: not an object, or missing the `version` field. */
    WRONG_SHAPE,

    /** Written by a newer Expansor. We refuse rather than silently drop fields we cannot read. */
    UNSUPPORTED_VERSION,

    /** A backup document that contains no commands, no settings and no words. */
    NO_CONTENT,

    /** The content resolver refused to open the stream. */
    PERMISSION_DENIED,

    /** Reading the picked document failed. */
    READ_FAILED,

    /** Writing the picked document failed (storage full, document deleted meanwhile). */
    WRITE_FAILED
}

/**
 * Outcome of [BackupService.exportTo] / [BackupService.importFrom].
 *
 * `added`, `replaced` and `skipped` always refer to **commands**; the personal dictionary and
 * the settings are reported through [Exported] when exporting and are applied silently on
 * import (the counts would only add noise to the confirmation message).
 */
sealed interface BackupResult {

    /** Export finished: [commands] and [words] items, [bytes] bytes written. */
    data class Exported(val commands: Int, val words: Int, val bytes: Int) : BackupResult

    /**
     * Import finished.
     *
     * @param added    commands that did not exist before (MERGE) or 0 (REPLACE).
     * @param replaced commands now in place from the file (REPLACE) or 0 (MERGE).
     * @param skipped  commands the file contained but whose trigger was invalid or duplicated
     *                 inside the file itself; they were dropped instead of failing the import.
     */
    data class Success(
        val added: Int = 0,
        val replaced: Int = 0,
        val skipped: Int = 0
    ) : BackupResult

    /** The document was readable but is not a usable backup. */
    data class InvalidFile(
        val reason: BackupError,
        val detail: String? = null
    ) : BackupResult

    /** The document could not be read or written. */
    data class IoError(
        val reason: BackupError,
        val detail: String? = null
    ) : BackupResult
}
