package com.expansor.keyboard.core.expansion

import com.expansor.keyboard.core.model.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class VariableParserTest {

    private val now = LocalDateTime.of(2026, 3, 10, 14, 35) // a Tuesday

    @Test
    fun `extracts a single variable`() {
        val vars = VariableParser.extract("Bom dia, {{nome}}!")
        assertEquals(1, vars.size)
        assertEquals("nome", vars[0].key)
        assertEquals("nome", vars[0].displayName)
    }

    @Test
    fun `extracts several variables in order and removes duplicates`() {
        val vars = VariableParser.extract("Olá {{cliente}}, sobre {{servico}}: {{cliente}}, {{valor}}")
        assertEquals(listOf("cliente", "servico", "valor"), vars.map { it.key })
    }

    @Test
    fun `supports default values`() {
        val vars = VariableParser.extract("Oi {{nome=Henrique}}, tudo bem?")
        assertEquals("Henrique", vars[0].defaultValue)
    }

    @Test
    fun `ignores braces that are not variables`() {
        val vars = VariableParser.extract("Use {{ }} ou {{nome com espaço}} e {{1nome}}")
        assertTrue(vars.isEmpty())
    }

    @Test
    fun `recognises builtin variables and does not ask for them`() {
        val all = VariableParser.extract("Hoje é {{dia_semana}}, {{data}} às {{hora}}.")
        assertEquals(3, all.size)
        assertTrue(all.all { it.builtin })
        assertTrue(VariableParser.extractInputs("Hoje é {{data}} e {{nome}}").map { it.key } == listOf("nome"))
    }

    @Test
    fun `renders values and builtins`() {
        val rendered = VariableParser.render(
            "Bom dia, {{nome}}! Hoje é {{data}}.",
            mapOf("nome" to "Henrique"),
            language = "pt_BR",
            now = now
        )
        assertEquals("Bom dia, Henrique! Hoje é 10/03/2026.", rendered)
    }

    @Test
    fun `renders the same variable many times`() {
        val rendered = VariableParser.render(
            "{{x}} e {{x}} e {{x}}",
            mapOf("x" to "7"),
            now = now
        )
        assertEquals("7 e 7 e 7", rendered)
    }

    @Test
    fun `keeps accents emojis and newlines untouched`() {
        val text = "Café ☕\nAção {{nome}}\nFim 🎉"
        val rendered = VariableParser.render(text, mapOf("nome" to "José"), now = now)
        assertEquals("Café ☕\nAção José\nFim 🎉", rendered)
    }

    @Test
    fun `missing value falls back to the default then to empty`() {
        assertEquals("Oi !", VariableParser.render("Oi {{nome}}!", emptyMap(), now = now))
        assertEquals("Oi Ana!", VariableParser.render("Oi {{nome=Ana}}!", emptyMap(), now = now))
        assertEquals("Oi Bia!", VariableParser.render("Oi {{nome=Ana}}!", mapOf("nome" to "Bia"), now = now))
    }

    @Test
    fun `an explicitly emptied value wins over the default`() {
        // The review found that a value the user cleared in the form came back as the default;
        // an empty answer is an answer (the form sends the key it owns, empty or not).
        assertEquals("Oi !", VariableParser.render("Oi {{nome=Ana}}!", mapOf("nome" to ""), now = now))
        assertEquals("Oi Ana!", VariableParser.render("Oi {{nome=Ana}}!", emptyMap(), now = now))
    }

    @Test
    fun `day name and greeting are localized`() {
        val pt = VariableParser.builtinsFor(now, "pt_BR")
        assertEquals("Terça-feira", pt["dia_semana"])
        assertEquals("Boa tarde", pt["saudacao"])
        val en = VariableParser.builtinsFor(now, "en_US")
        assertEquals("Tuesday", en["dia_semana"])
        assertEquals("Good afternoon", en["saudacao"])
    }

    @Test
    fun `variable names are case insensitive but keep the first spelling`() {
        val vars = VariableParser.extract("{{Nome}} {{nome}}")
        assertEquals(1, vars.size)
        assertEquals("Nome", vars[0].displayName)
    }
}

class TriggerValidatorTest {

    private fun existing(vararg triggers: String) = triggers.mapIndexed { index, t ->
        Command(id = "id$index", trigger = t, name = t, body = "x")
    }

    @Test
    fun `normalizes prefix case and spaces`() {
        assertEquals("bomdia", TriggerValidator.normalize("  /BomDia  "))
    }

    @Test
    fun `accepts a valid trigger`() {
        val result = TriggerValidator.validate("bomdia", emptyList())
        assertTrue(result is TriggerValidator.Result.Ok)
        assertEquals("bomdia", (result as TriggerValidator.Result.Ok).trigger)
    }

    @Test
    fun `rejects empty`() {
        val result = TriggerValidator.validate("   ", emptyList())
        assertEquals(TriggerValidator.Reason.EMPTY, (result as TriggerValidator.Result.Error).reason)
    }

    @Test
    fun `rejects spaces`() {
        val result = TriggerValidator.validate("bom dia", emptyList())
        assertEquals(TriggerValidator.Reason.HAS_SPACES, (result as TriggerValidator.Result.Error).reason)
    }

    @Test
    fun `rejects accents and symbols`() {
        assertEquals(
            TriggerValidator.Reason.BAD_CHARACTERS,
            (TriggerValidator.validate("café", emptyList()) as TriggerValidator.Result.Error).reason
        )
        assertEquals(
            TriggerValidator.Reason.BAD_CHARACTERS,
            (TriggerValidator.validate("a/b", emptyList()) as TriggerValidator.Result.Error).reason
        )
    }

    @Test
    fun `rejects duplicates case insensitively`() {
        val result = TriggerValidator.validate("BomDia", existing("bomdia"))
        assertEquals(TriggerValidator.Reason.DUPLICATE, (result as TriggerValidator.Result.Error).reason)
    }

    @Test
    fun `allows a command to keep its own trigger while editing`() {
        val result = TriggerValidator.validate("bomdia", existing("bomdia"), ignoreId = "id0")
        assertTrue(result is TriggerValidator.Result.Ok)
    }

    @Test
    fun `suggests a free trigger when the wanted one is taken`() {
        assertEquals("bomdia-2", TriggerValidator.uniqueFrom("bomdia", existing("bomdia")))
        assertEquals("bomdia-3", TriggerValidator.uniqueFrom("bomdia", existing("bomdia", "bomdia-2")))
    }
}

class CommandTokenDetectorTest {

    @Test
    fun `detects a token at the start of the field`() {
        val token = CommandTokenDetector.detect("/bomdia", "/")
        assertNotNull(token)
        assertEquals("bomdia", token!!.trigger)
        assertEquals(0, token.startIndex)
    }

    @Test
    fun `detects a token after a space`() {
        val token = CommandTokenDetector.detect("oi /bomdia", "/")
        assertEquals("bomdia", token?.trigger)
    }

    @Test
    fun `does not treat a url path as a command`() {
        assertNull(CommandTokenDetector.detect("https://site.com/bomdia", "/"))
        assertNull(CommandTokenDetector.detect("and/or", "/"))
    }

    @Test
    fun `ignores a token that contains a dot`() {
        assertNull(CommandTokenDetector.detect("/bom.dia", "/"))
    }

    @Test
    fun `supports a custom prefix`() {
        val token = CommandTokenDetector.detect("texto :bomdia", ":")
        assertEquals("bomdia", token?.trigger)
    }

    @Test
    fun `returns nothing when the prefix is alone`() {
        assertNull(CommandTokenDetector.detect("/", "/"))
    }
}

class CommandIndexTest {

    private val commands = listOf(
        Command("1", "bom", "Bom", "Bom!"),
        Command("2", "bomdia", "Bom dia", "Bom dia!"),
        Command("3", "email", "E-mail", "contato@x.com"),
        Command("4", "off", "Desligado", "x", enabled = false),
        Command("5", "bomdia2", "Favorito", "y", favorite = true)
    )

    @Test
    fun `exact match is case insensitive and ignores disabled commands`() {
        val index = CommandIndex(commands, "/")
        assertNotNull(index.exact("BomDia"))
        assertNull(index.exact("off"))
        assertNull(index.exact("naoexiste"))
    }

    @Test
    fun `prefix matches prefer favourites and longer triggers`() {
        val index = CommandIndex(commands, "/")
        val matches = index.prefixMatches("bom", limit = 5)
        assertEquals("bomdia2", matches.first().trigger)
        assertTrue(matches.map { it.trigger }.containsAll(listOf("bom", "bomdia")))
    }

    @Test
    fun `a typed trigger that is a prefix of a longer command is flagged`() {
        val index = CommandIndex(commands, "/")
        assertTrue(index.isPrefixOfLonger("bom"))
        assertFalse(index.isPrefixOfLonger("email"))
    }
}
