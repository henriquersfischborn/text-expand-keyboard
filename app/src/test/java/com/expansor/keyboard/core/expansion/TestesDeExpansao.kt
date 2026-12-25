package com.expansor.keyboard.core.expansion

import com.expansor.keyboard.core.model.Comando
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TesteDoInterpretadorDeVariaveis {

    private val agora = LocalDateTime.of(2026, 3, 10, 14, 35) // uma terça-feira

    @Test
    fun `extrai uma unica variavel`() {
        val variaveis = InterpretadorDeVariaveis.extrair("Bom dia, {{nome}}!")
        assertEquals(1, variaveis.size)
        assertEquals("nome", variaveis[0].chave)
        assertEquals("nome", variaveis[0].nomeDeExibicao)
    }

    @Test
    fun `extrai varias variaveis em ordem e remove duplicatas`() {
        val variaveis = InterpretadorDeVariaveis.extrair("Olá {{cliente}}, sobre {{servico}}: {{cliente}}, {{valor}}")
        assertEquals(listOf("cliente", "servico", "valor"), variaveis.map { it.chave })
    }

    @Test
    fun `aceita valores padrao`() {
        val variaveis = InterpretadorDeVariaveis.extrair("Oi {{nome=Henrique}}, tudo bem?")
        assertEquals("Henrique", variaveis[0].valorPadrao)
    }

    @Test
    fun `ignora chaves que nao sao variaveis`() {
        val variaveis = InterpretadorDeVariaveis.extrair("Use {{ }} ou {{nome com espaço}} e {{1nome}}")
        assertTrue(variaveis.isEmpty())
    }

    @Test
    fun `reconhece as variaveis integradas e nao pede por elas`() {
        val todas = InterpretadorDeVariaveis.extrair("Hoje é {{dia_semana}}, {{data}} às {{hora}}.")
        assertEquals(3, todas.size)
        assertTrue(todas.all { it.integrada })
        assertTrue(InterpretadorDeVariaveis.extrairEntradas("Hoje é {{data}} e {{nome}}").map { it.chave } == listOf("nome"))
    }

    @Test
    fun `renderiza valores e variaveis integradas`() {
        val renderizado = InterpretadorDeVariaveis.renderizar(
            "Bom dia, {{nome}}! Hoje é {{data}}.",
            mapOf("nome" to "Henrique"),
            idioma = "pt_BR",
            agora = agora
        )
        assertEquals("Bom dia, Henrique! Hoje é 10/03/2026.", renderizado)
    }

    @Test
    fun `renderiza a mesma variavel varias vezes`() {
        val renderizado = InterpretadorDeVariaveis.renderizar(
            "{{x}} e {{x}} e {{x}}",
            mapOf("x" to "7"),
            agora = agora
        )
        assertEquals("7 e 7 e 7", renderizado)
    }

    @Test
    fun `mantem acentos emojis e quebras de linha intocados`() {
        val texto = "Café ☕\nAção {{nome}}\nFim 🎉"
        val renderizado = InterpretadorDeVariaveis.renderizar(texto, mapOf("nome" to "José"), agora = agora)
        assertEquals("Café ☕\nAção José\nFim 🎉", renderizado)
    }

    @Test
    fun `valor ausente cai no padrao e depois no vazio`() {
        assertEquals("Oi !", InterpretadorDeVariaveis.renderizar("Oi {{nome}}!", emptyMap(), agora = agora))
        assertEquals("Oi Ana!", InterpretadorDeVariaveis.renderizar("Oi {{nome=Ana}}!", emptyMap(), agora = agora))
        assertEquals("Oi Bia!", InterpretadorDeVariaveis.renderizar("Oi {{nome=Ana}}!", mapOf("nome" to "Bia"), agora = agora))
    }

    @Test
    fun `um valor esvaziado explicitamente vence o padrao`() {
        // A revisão encontrou que um valor que o usuário limpou no formulário voltava como o
        // padrão; uma resposta vazia é uma resposta (o formulário envia a chave que possui, vazia
        // ou não).
        assertEquals("Oi !", InterpretadorDeVariaveis.renderizar("Oi {{nome=Ana}}!", mapOf("nome" to ""), agora = agora))
        assertEquals("Oi Ana!", InterpretadorDeVariaveis.renderizar("Oi {{nome=Ana}}!", emptyMap(), agora = agora))
    }

    @Test
    fun `o nome do dia e a saudacao sao localizados`() {
        val pt = InterpretadorDeVariaveis.valoresIntegradosPara(agora, "pt_BR")
        assertEquals("Terça-feira", pt["dia_semana"])
        assertEquals("boa tarde", pt["saudacao"])
        val en = InterpretadorDeVariaveis.valoresIntegradosPara(agora, "en_US")
        assertEquals("Tuesday", en["dia_semana"])
        assertEquals("good afternoon", en["saudacao"])
    }

    @Test
    fun `a saudacao automatica sai em caixa baixa nos tres periodos`() {
        // A saudação é um fragmento que o autor do comando encaixa onde quiser; o uso mais comum
        // é no meio da frase ("Oi, {{saudacao}}!"). Com maiúscula fixa, "Oi, Boa tarde!" só podia
        // ser escrito à mão, sem a variável automática.
        val porHora = listOf(6 to "bom dia", 14 to "boa tarde", 22 to "boa noite")
        for ((hora, esperado) in porHora) {
            val valores = InterpretadorDeVariaveis.valoresIntegradosPara(
                LocalDateTime.of(2026, 3, 10, hora, 0),
                "pt_BR"
            )
            assertEquals("às $hora", esperado, valores["saudacao"])
        }
        val emIngles = InterpretadorDeVariaveis.valoresIntegradosPara(
            LocalDateTime.of(2026, 3, 10, 14, 0),
            "en_US"
        )
        assertEquals("good afternoon", emIngles["saudacao"])
    }

    @Test
    fun `nomes de variavel ignoram maiusculas mas guardam a primeira grafia`() {
        val variaveis = InterpretadorDeVariaveis.extrair("{{Nome}} {{nome}}")
        assertEquals(1, variaveis.size)
        assertEquals("Nome", variaveis[0].nomeDeExibicao)
    }
}

class TesteDoValidadorDeGatilhos {

    private fun existentes(vararg gatilhos: String) = gatilhos.mapIndexed { indice, g ->
        Comando(identificador = "id$indice", gatilho = g, nome = g, corpo = "x")
    }

    @Test
    fun `normaliza prefixo caixa e espacos`() {
        assertEquals("bomdia", ValidadorDeGatilhos.normalizar("  /BomDia  "))
    }

    @Test
    fun `aceita um gatilho valido`() {
        val resultado = ValidadorDeGatilhos.validar("bomdia", emptyList())
        assertTrue(resultado is ValidadorDeGatilhos.Resultado.Valido)
        assertEquals("bomdia", (resultado as ValidadorDeGatilhos.Resultado.Valido).gatilho)
    }

    @Test
    fun `recusa um gatilho vazio`() {
        val resultado = ValidadorDeGatilhos.validar("   ", emptyList())
        assertEquals(ValidadorDeGatilhos.Motivo.VAZIO, (resultado as ValidadorDeGatilhos.Resultado.Invalido).motivo)
    }

    @Test
    fun `recusa espacos`() {
        val resultado = ValidadorDeGatilhos.validar("bom dia", emptyList())
        assertEquals(ValidadorDeGatilhos.Motivo.COM_ESPACOS, (resultado as ValidadorDeGatilhos.Resultado.Invalido).motivo)
    }

    @Test
    fun `recusa acentos e simbolos`() {
        assertEquals(
            ValidadorDeGatilhos.Motivo.CARACTERES_INVALIDOS,
            (ValidadorDeGatilhos.validar("café", emptyList()) as ValidadorDeGatilhos.Resultado.Invalido).motivo
        )
        assertEquals(
            ValidadorDeGatilhos.Motivo.CARACTERES_INVALIDOS,
            (ValidadorDeGatilhos.validar("a/b", emptyList()) as ValidadorDeGatilhos.Resultado.Invalido).motivo
        )
    }

    @Test
    fun `recusa duplicatas ignorando maiusculas`() {
        val resultado = ValidadorDeGatilhos.validar("BomDia", existentes("bomdia"))
        assertEquals(ValidadorDeGatilhos.Motivo.DUPLICADO, (resultado as ValidadorDeGatilhos.Resultado.Invalido).motivo)
    }

    @Test
    fun `permite que um comando mantenha o proprio gatilho durante a edicao`() {
        val resultado = ValidadorDeGatilhos.validar("bomdia", existentes("bomdia"), identificadorIgnorado = "id0")
        assertTrue(resultado is ValidadorDeGatilhos.Resultado.Valido)
    }

    @Test
    fun `sugere um gatilho livre quando o desejado ja existe`() {
        assertEquals("bomdia-2", ValidadorDeGatilhos.unicoAPartirDe("bomdia", existentes("bomdia")))
        assertEquals("bomdia-3", ValidadorDeGatilhos.unicoAPartirDe("bomdia", existentes("bomdia", "bomdia-2")))
    }
}

class TesteDoDetectorDeTokenDeComando {

    @Test
    fun `detecta um token no inicio do campo`() {
        val token = DetectorDeTokenDeComando.detectar("/bomdia", "/")
        assertNotNull(token)
        assertEquals("bomdia", token!!.gatilho)
        assertEquals(0, token.indiceDeInicio)
    }

    @Test
    fun `detecta um token depois de um espaco`() {
        val token = DetectorDeTokenDeComando.detectar("oi /bomdia", "/")
        assertEquals("bomdia", token?.gatilho)
    }

    @Test
    fun `nao trata o caminho de uma url como comando`() {
        assertNull(DetectorDeTokenDeComando.detectar("https://site.com/bomdia", "/"))
        assertNull(DetectorDeTokenDeComando.detectar("and/or", "/"))
    }

    @Test
    fun `ignora um token que contem ponto`() {
        assertNull(DetectorDeTokenDeComando.detectar("/bom.dia", "/"))
    }

    @Test
    fun `aceita um prefixo personalizado`() {
        val token = DetectorDeTokenDeComando.detectar("texto :bomdia", ":")
        assertEquals("bomdia", token?.gatilho)
    }

    @Test
    fun `nao devolve nada quando so existe o prefixo`() {
        assertNull(DetectorDeTokenDeComando.detectar("/", "/"))
    }
}

class TesteDoIndiceDeComandos {

    private val comandos = listOf(
        Comando("1", "bom", "Bom", "Bom!"),
        Comando("2", "bomdia", "Bom dia", "Bom dia!"),
        Comando("3", "email", "E-mail", "contato@x.com"),
        Comando("4", "off", "Desligado", "x", ativo = false),
        Comando("5", "bomdia2", "Favorito", "y", favorito = true)
    )

    @Test
    fun `a correspondencia exata ignora maiusculas e ignora comandos desativados`() {
        val indice = IndiceDeComandos(comandos, "/")
        assertNotNull(indice.exato("BomDia"))
        assertNull(indice.exato("off"))
        assertNull(indice.exato("naoexiste"))
    }

    @Test
    fun `correspondencias por prefixo preferem favoritos e gatilhos mais longos`() {
        val indice = IndiceDeComandos(comandos, "/")
        val correspondencias = indice.correspondenciasDePrefixo("bom", limite = 5)
        assertEquals("bomdia2", correspondencias.first().gatilho)
        assertTrue(correspondencias.map { it.gatilho }.containsAll(listOf("bom", "bomdia")))
    }

    @Test
    fun `um gatilho digitado que e prefixo de um comando maior e sinalizado`() {
        val indice = IndiceDeComandos(comandos, "/")
        assertTrue(indice.ehPrefixoDeMaior("bom"))
        assertFalse(indice.ehPrefixoDeMaior("email"))
    }
}
