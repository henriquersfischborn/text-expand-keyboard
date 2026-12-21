package com.expansor.keyboard.backup

import com.expansor.keyboard.core.backup.BackupCodec
import com.expansor.keyboard.core.backup.BackupError
import com.expansor.keyboard.core.model.AccentPalette
import com.expansor.keyboard.core.model.Command
import com.expansor.keyboard.core.model.Settings
import com.expansor.keyboard.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests of the backup format. Every case listed in the screen contract has a
 * counterpart here: not-JSON, wrong shape, duplicates, empty file, huge file, invalid
 * triggers and unknown keys of a newer build.
 */
class BackupCodecTest {

    private fun command(
        trigger: String,
        name: String = trigger,
        body: String = "texto de $trigger",
        id: String = "id-$trigger"
    ) = Command(id = id, trigger = trigger, name = name, body = body)

    private fun ok(raw: String): BackupCodec.Decoded {
        val result = BackupCodec.decode(raw)
        assertTrue("esperava sucesso, veio $result", result is BackupCodec.Result.Ok)
        return (result as BackupCodec.Result.Ok).decoded
    }

    private fun error(raw: String): BackupError {
        val result = BackupCodec.decode(raw)
        assertTrue("esperava erro, veio $result", result is BackupCodec.Result.Error)
        return (result as BackupCodec.Result.Error).error
    }

    // ------------------------------------------------------------------ round trip

    @Test
    fun `encode then decode preserves commands settings and words`() {
        val commands = listOf(
            command("bomdia", name = "Bom dia"),
            command("assinatura", body = "Atenciosamente,\n{{nome}}")
        )
        val settings = Settings(themeMode = ThemeMode.DARK, accent = AccentPalette.OCEAN)
        val words = setOf("expansor", "henrique")

        val encoded = BackupCodec.encode(commands, settings, words, exportedAt = 1_700_000_000_000L)
        val decoded = ok(encoded)

        assertEquals(2, decoded.commands.size)
        assertEquals(listOf("bomdia", "assinatura"), decoded.commands.map { it.trigger })
        assertEquals(ThemeMode.DARK, decoded.settings?.themeMode)
        assertEquals(AccentPalette.OCEAN, decoded.settings?.accent)
        assertEquals(listOf("expansor", "henrique"), decoded.words)
        assertEquals(0, decoded.skippedCommands)
        assertEquals(BackupCodec.CURRENT_VERSION, decoded.version)
    }

    @Test
    fun `encode writes an explicit version and a format marker`() {
        val encoded = BackupCodec.encode(emptyList(), null, emptyList(), exportedAt = 1L)
        assertTrue(encoded.contains("\"version\": ${BackupCodec.CURRENT_VERSION}"))
        assertTrue(encoded.contains("\"format\""))
        assertTrue(encoded.contains(BackupCodec.FORMAT))
    }

    // ------------------------------------------------------------------ broken documents

    @Test
    fun `empty string is reported as empty file`() {
        assertEquals(BackupError.EMPTY_FILE, error(""))
    }

    @Test
    fun `whitespace only is reported as empty file`() {
        assertEquals(BackupError.EMPTY_FILE, error("   \n\t  "))
    }

    @Test
    fun `random text is not json`() {
        assertEquals(BackupError.NOT_JSON, error("isto não é um backup"))
    }

    @Test
    fun `truncated json is not json`() {
        assertEquals(BackupError.NOT_JSON, error("{\"version\": 1, \"commands\": ["))
    }

    @Test
    fun `a json array is the wrong shape`() {
        assertEquals(BackupError.WRONG_SHAPE, error("""[{"trigger":"bomdia"}]"""))
    }

    @Test
    fun `a json string is the wrong shape`() {
        assertEquals(BackupError.WRONG_SHAPE, error("\"backup\""))
    }

    @Test
    fun `missing version is the wrong shape`() {
        assertEquals(BackupError.WRONG_SHAPE, error("""{"commands":[]}"""))
    }

    @Test
    fun `version as a string is the wrong shape`() {
        assertEquals(BackupError.WRONG_SHAPE, error("""{"version":"1","commands":[]}"""))
    }

    @Test
    fun `a file from a newer app is refused instead of half understood`() {
        val newer = BackupCodec.CURRENT_VERSION + 1
        assertEquals(
            BackupError.UNSUPPORTED_VERSION,
            error("""{"version":$newer,"commands":[]}""")
        )
    }

    @Test
    fun `a document with only a version has no content`() {
        assertEquals(BackupError.NO_CONTENT, error("""{"version":1}"""))
    }

    @Test
    fun `commands must be a list`() {
        assertEquals(
            BackupError.WRONG_SHAPE,
            error("""{"version":1,"commands":{"trigger":"x"}}""")
        )
    }

    @Test
    fun `settings must be an object`() {
        assertEquals(
            BackupError.WRONG_SHAPE,
            error("""{"version":1,"settings":"dark"}""")
        )
    }

    @Test
    fun `a null settings field is tolerated`() {
        val decoded = ok("""{"version":1,"commands":[],"settings":null}""")
        assertNull(decoded.settings)
    }

    @Test
    fun `a huge document is refused before parsing`() {
        val huge = " " + "x".repeat(BackupCodec.MAX_FILE_BYTES)
        assertEquals(BackupError.TOO_LARGE, error(huge))
    }

    @Test
    fun `decodeBytes applies the same size cap`() {
        val bytes = ByteArray(BackupCodec.MAX_FILE_BYTES + 1) { 'a'.code.toByte() }
        val result = BackupCodec.decodeBytes(bytes)
        assertEquals(BackupError.TOO_LARGE, (result as BackupCodec.Result.Error).error)
    }

    // ------------------------------------------------------------------ command sanitizing

    @Test
    fun `invalid triggers are skipped and counted`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":"bomdia","name":"a","body":"b"},
              {"id":"2","trigger":"bom dia","name":"b","body":"b"},
              {"id":"3","trigger":"","name":"c","body":"b"},
              {"id":"4","trigger":"ok!","name":"d","body":"b"},
              {"id":"5","trigger":"${"x".repeat(40)}","name":"e","body":"b"}
            ]}
        """.trimIndent()
        val decoded = ok(json)
        assertEquals(listOf("bomdia"), decoded.commands.map { it.trigger })
        assertEquals(4, decoded.skippedCommands)
    }

    @Test
    fun `triggers are normalized to lower case and the prefix is removed`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":" BomDia ","name":"a","body":"b"},
              {"id":"2","trigger":"/assinatura","name":"b","body":"b"}
            ]}
        """.trimIndent()
        val decoded = ok(json)
        assertEquals(listOf("bomdia", "assinatura"), decoded.commands.map { it.trigger })
        assertEquals(0, decoded.skippedCommands)
    }

    @Test
    fun `duplicate triggers inside the file keep the first one`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":"bomdia","name":"primeiro","body":"b"},
              {"id":"2","trigger":"BomDia","name":"segundo","body":"b"}
            ]}
        """.trimIndent()
        val decoded = ok(json)
        assertEquals(1, decoded.commands.size)
        assertEquals("primeiro", decoded.commands.single().name)
        assertEquals(1, decoded.skippedCommands)
    }

    @Test
    fun `a command missing a required field is skipped without losing the others`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":"bomdia","name":"a","body":"b"},
              {"id":"2","trigger":"semcorpo"}
            ]}
        """.trimIndent()
        val decoded = ok(json)
        assertEquals(listOf("bomdia"), decoded.commands.map { it.trigger })
        assertEquals(1, decoded.skippedCommands)
    }

    @Test
    fun `a non object entry is skipped`() {
        val json = """{"version":1,"commands":["bomdia",{"id":"1","trigger":"bomdia","name":"a","body":"b"}]}"""
        val decoded = ok(json)
        assertEquals(1, decoded.commands.size)
        assertEquals(1, decoded.skippedCommands)
    }

    @Test
    fun `a command with an empty body is still accepted`() {
        val json = """{"version":1,"commands":[{"id":"1","trigger":"limpar","name":"a","body":""}]}"""
        val decoded = ok(json)
        assertEquals("", decoded.commands.single().body)
    }

    // ------------------------------------------------------------------ compatibility

    @Test
    fun `a plain commands json file is accepted as a backup`() {
        val json = """{"version":1,"commands":[{"id":"1","trigger":"bomdia","name":"a","body":"b"}]}"""
        val decoded = ok(json)
        assertEquals(1, decoded.commands.size)
        assertNull(decoded.settings)
        assertTrue(decoded.words.isEmpty())
    }

    @Test
    fun `unknown keys of a newer build are ignored`() {
        val json = """
            {"version":1,"futureField":{"a":1},
             "commands":[{"id":"1","trigger":"bomdia","name":"a","body":"b","futureFlag":true}]}
        """.trimIndent()
        assertEquals(1, ok(json).commands.size)
    }

    @Test
    fun `an unknown enum value falls back to the default`() {
        val json = """{"version":1,"settings":{"accent":"NEON","themeMode":"DARK"}}"""
        val decoded = ok(json)
        // Asserted against the defaults themselves: the default accent may change with the theme.
        assertEquals(Settings().accent, decoded.settings?.accent)
        assertEquals(ThemeMode.DARK, decoded.settings?.themeMode)
    }

    @Test
    fun `an unreadable settings object is dropped, the commands survive`() {
        val json = """{"version":1,"settings":{"commandPrefix":{"nested":true}},"commands":[{"id":"1","trigger":"bomdia","name":"a","body":"b"}]}"""
        val decoded = ok(json)
        assertNull(decoded.settings)
        assertEquals(1, decoded.commands.size)
    }

    // ------------------------------------------------------------------ personal dictionary

    @Test
    fun `unusable words are filtered out`() {
        val json = """
            {"version":1,"personalDictionary":["expansor","a","com espaço","123","","${"x".repeat(41)}","Henrique","henrique"]}
        """.trimIndent()
        val decoded = ok(json)
        assertEquals(listOf("expansor", "Henrique"), decoded.words)
    }

    @Test
    fun `the personal dictionary must be a list`() {
        assertEquals(
            BackupError.WRONG_SHAPE,
            error("""{"version":1,"personalDictionary":"expansor"}""")
        )
    }

    @Test
    fun `a backup with only a personal dictionary is valid`() {
        val decoded = ok("""{"version":1,"personalDictionary":["expansor"]}""")
        assertEquals(listOf("expansor"), decoded.words)
        assertTrue(decoded.commands.isEmpty())
    }
}
