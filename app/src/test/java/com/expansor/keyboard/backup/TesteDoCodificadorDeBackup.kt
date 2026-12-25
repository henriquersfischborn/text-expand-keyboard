package com.expansor.keyboard.backup

import com.expansor.keyboard.core.backup.CodificadorDeBackup
import com.expansor.keyboard.core.backup.ErroDeBackup
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.ModoDeTema
import com.expansor.keyboard.core.model.PaletaDeDestaque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes de JVM puros do formato de backup. Cada caso listado no contrato da tela tem um
 * equivalente aqui: não-JSON, formato errado, duplicatas, arquivo vazio, arquivo enorme, gatilhos
 * inválidos e chaves desconhecidas de uma build mais nova.
 */
class TesteDoCodificadorDeBackup {

    private fun comando(
        gatilho: String,
        nome: String = gatilho,
        corpo: String = "texto de $gatilho",
        identificador: String = "id-$gatilho"
    ) = Comando(identificador = identificador, gatilho = gatilho, nome = nome, corpo = corpo)

    private fun certo(bruto: String): CodificadorDeBackup.Decodificado {
        val resultado = CodificadorDeBackup.decodificar(bruto)
        assertTrue("esperava sucesso, veio $resultado", resultado is CodificadorDeBackup.Resultado.Certo)
        return (resultado as CodificadorDeBackup.Resultado.Certo).decodificado
    }

    private fun erro(bruto: String): ErroDeBackup {
        val resultado = CodificadorDeBackup.decodificar(bruto)
        assertTrue("esperava erro, veio $resultado", resultado is CodificadorDeBackup.Resultado.Erro)
        return (resultado as CodificadorDeBackup.Resultado.Erro).erro
    }

    // ------------------------------------------------------------------ ida e volta

    @Test
    fun `codificar e depois decodificar preserva comandos configuracoes e palavras`() {
        val comandos = listOf(
            comando("bomdia", nome = "Bom dia"),
            comando("assinatura", corpo = "Atenciosamente,\n{{nome}}")
        )
        val configuracoes = Configuracoes(modoDeTema = ModoDeTema.ESCURO, paletaDeDestaque = PaletaDeDestaque.OCEANO)
        val palavras = setOf("expansor", "henrique")

        val codificado = CodificadorDeBackup.codificar(comandos, configuracoes, palavras, exportadoEm = 1_700_000_000_000L)
        val decodificado = certo(codificado)

        assertEquals(2, decodificado.comandos.size)
        assertEquals(listOf("bomdia", "assinatura"), decodificado.comandos.map { it.gatilho })
        assertEquals(ModoDeTema.ESCURO, decodificado.configuracoes?.modoDeTema)
        assertEquals(PaletaDeDestaque.OCEANO, decodificado.configuracoes?.paletaDeDestaque)
        assertEquals(listOf("expansor", "henrique"), decodificado.palavras)
        assertEquals(0, decodificado.comandosIgnorados)
        assertEquals(CodificadorDeBackup.VERSAO_ATUAL, decodificado.versao)
    }

    @Test
    fun `codificar grava uma versao explicita e um marcador de formato`() {
        val codificado = CodificadorDeBackup.codificar(emptyList(), null, emptyList(), exportadoEm = 1L)
        assertTrue(codificado.contains("\"version\": ${CodificadorDeBackup.VERSAO_ATUAL}"))
        assertTrue(codificado.contains("\"format\""))
        assertTrue(codificado.contains(CodificadorDeBackup.FORMATO))
    }

    // ------------------------------------------------------------------ documentos quebrados

    @Test
    fun `string vazia e reportada como arquivo vazio`() {
        assertEquals(ErroDeBackup.ARQUIVO_VAZIO, erro(""))
    }

    @Test
    fun `apenas espacos em branco e reportado como arquivo vazio`() {
        assertEquals(ErroDeBackup.ARQUIVO_VAZIO, erro("   \n\t  "))
    }

    @Test
    fun `texto aleatorio nao e json`() {
        assertEquals(ErroDeBackup.NAO_EH_JSON, erro("isto não é um backup"))
    }

    @Test
    fun `json truncado nao e json`() {
        assertEquals(ErroDeBackup.NAO_EH_JSON, erro("{\"version\": 1, \"commands\": ["))
    }

    @Test
    fun `um array json tem o formato errado`() {
        assertEquals(ErroDeBackup.FORMATO_INCORRETO, erro("""[{"trigger":"bomdia"}]"""))
    }

    @Test
    fun `uma string json tem o formato errado`() {
        assertEquals(ErroDeBackup.FORMATO_INCORRETO, erro("\"backup\""))
    }

    @Test
    fun `versao ausente e formato errado`() {
        assertEquals(ErroDeBackup.FORMATO_INCORRETO, erro("""{"commands":[]}"""))
    }

    @Test
    fun `versao como string e formato errado`() {
        assertEquals(ErroDeBackup.FORMATO_INCORRETO, erro("""{"version":"1","commands":[]}"""))
    }

    @Test
    fun `um arquivo de um app mais novo e recusado em vez de entendido pela metade`() {
        val maisNova = CodificadorDeBackup.VERSAO_ATUAL + 1
        assertEquals(
            ErroDeBackup.VERSAO_NAO_SUPORTADA,
            erro("""{"version":$maisNova,"commands":[]}""")
        )
    }

    @Test
    fun `um documento so com versao nao tem conteudo`() {
        assertEquals(ErroDeBackup.SEM_CONTEUDO, erro("""{"version":1}"""))
    }

    @Test
    fun `comandos precisam ser uma lista`() {
        assertEquals(
            ErroDeBackup.FORMATO_INCORRETO,
            erro("""{"version":1,"commands":{"trigger":"x"}}""")
        )
    }

    @Test
    fun `configuracoes precisam ser um objeto`() {
        assertEquals(
            ErroDeBackup.FORMATO_INCORRETO,
            erro("""{"version":1,"settings":"dark"}""")
        )
    }

    @Test
    fun `um campo de configuracoes nulo e tolerado`() {
        val decodificado = certo("""{"version":1,"commands":[],"settings":null}""")
        assertNull(decodificado.configuracoes)
    }

    @Test
    fun `um documento enorme e recusado antes da analise`() {
        val enorme = " " + "x".repeat(CodificadorDeBackup.TAMANHO_MAXIMO_EM_BYTES)
        assertEquals(ErroDeBackup.GRANDE_DEMAIS, erro(enorme))
    }

    @Test
    fun `decodificarBytes aplica o mesmo limite de tamanho`() {
        val bytes = ByteArray(CodificadorDeBackup.TAMANHO_MAXIMO_EM_BYTES + 1) { 'a'.code.toByte() }
        val resultado = CodificadorDeBackup.decodificarBytes(bytes)
        assertEquals(ErroDeBackup.GRANDE_DEMAIS, (resultado as CodificadorDeBackup.Resultado.Erro).erro)
    }

    // ------------------------------------------------------------------ saneamento de comandos

    @Test
    fun `gatilhos invalidos sao pulados e contados`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":"bomdia","name":"a","body":"b"},
              {"id":"2","trigger":"bom dia","name":"b","body":"b"},
              {"id":"3","trigger":"","name":"c","body":"b"},
              {"id":"4","trigger":"ok!","name":"d","body":"b"},
              {"id":"5","trigger":"${"x".repeat(40)}","name":"e","body":"b"}
            ]}
        """.trimIndent()
        val decodificado = certo(json)
        assertEquals(listOf("bomdia"), decodificado.comandos.map { it.gatilho })
        assertEquals(4, decodificado.comandosIgnorados)
    }

    @Test
    fun `gatilhos sao normalizados para minusculas e o prefixo e removido`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":" BomDia ","name":"a","body":"b"},
              {"id":"2","trigger":"/assinatura","name":"b","body":"b"}
            ]}
        """.trimIndent()
        val decodificado = certo(json)
        assertEquals(listOf("bomdia", "assinatura"), decodificado.comandos.map { it.gatilho })
        assertEquals(0, decodificado.comandosIgnorados)
    }

    @Test
    fun `gatilhos duplicados dentro do arquivo mantem o primeiro`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":"bomdia","name":"primeiro","body":"b"},
              {"id":"2","trigger":"BomDia","name":"segundo","body":"b"}
            ]}
        """.trimIndent()
        val decodificado = certo(json)
        assertEquals(1, decodificado.comandos.size)
        assertEquals("primeiro", decodificado.comandos.single().nome)
        assertEquals(1, decodificado.comandosIgnorados)
    }

    @Test
    fun `um comando sem campo obrigatorio e pulado sem perder os outros`() {
        val json = """
            {"version":1,"commands":[
              {"id":"1","trigger":"bomdia","name":"a","body":"b"},
              {"id":"2","trigger":"semcorpo"}
            ]}
        """.trimIndent()
        val decodificado = certo(json)
        assertEquals(listOf("bomdia"), decodificado.comandos.map { it.gatilho })
        assertEquals(1, decodificado.comandosIgnorados)
    }

    @Test
    fun `uma entrada que nao e objeto e pulada`() {
        val json = """{"version":1,"commands":["bomdia",{"id":"1","trigger":"bomdia","name":"a","body":"b"}]}"""
        val decodificado = certo(json)
        assertEquals(1, decodificado.comandos.size)
        assertEquals(1, decodificado.comandosIgnorados)
    }

    @Test
    fun `um comando com corpo vazio ainda e aceito`() {
        val json = """{"version":1,"commands":[{"id":"1","trigger":"limpar","name":"a","body":""}]}"""
        val decodificado = certo(json)
        assertEquals("", decodificado.comandos.single().corpo)
    }

    // ------------------------------------------------------------------ compatibilidade

    @Test
    fun `um arquivo json so de comandos e aceito como backup`() {
        val json = """{"version":1,"commands":[{"id":"1","trigger":"bomdia","name":"a","body":"b"}]}"""
        val decodificado = certo(json)
        assertEquals(1, decodificado.comandos.size)
        assertNull(decodificado.configuracoes)
        assertTrue(decodificado.palavras.isEmpty())
    }

    @Test
    fun `chaves desconhecidas de uma build mais nova sao ignoradas`() {
        val json = """
            {"version":1,"futureField":{"a":1},
             "commands":[{"id":"1","trigger":"bomdia","name":"a","body":"b","futureFlag":true}]}
        """.trimIndent()
        assertEquals(1, certo(json).comandos.size)
    }

    @Test
    fun `um valor de enum desconhecido cai no padrao`() {
        val json = """{"version":1,"settings":{"accent":"NEON","themeMode":"DARK"}}"""
        val decodificado = certo(json)
        // Comparado contra os próprios padrões: a paleta padrão pode mudar junto com o tema.
        assertEquals(Configuracoes().paletaDeDestaque, decodificado.configuracoes?.paletaDeDestaque)
        assertEquals(ModoDeTema.ESCURO, decodificado.configuracoes?.modoDeTema)
    }

    @Test
    fun `um objeto de configuracoes ilegivel e descartado e os comandos sobrevivem`() {
        val json = """{"version":1,"settings":{"commandPrefix":{"nested":true}},"commands":[{"id":"1","trigger":"bomdia","name":"a","body":"b"}]}"""
        val decodificado = certo(json)
        assertNull(decodificado.configuracoes)
        assertEquals(1, decodificado.comandos.size)
    }

    // ------------------------------------------------------------------ dicionário pessoal

    @Test
    fun `palavras inutilizaveis sao filtradas`() {
        val json = """
            {"version":1,"personalDictionary":["expansor","a","com espaço","123","","${"x".repeat(41)}","Henrique","henrique"]}
        """.trimIndent()
        val decodificado = certo(json)
        assertEquals(listOf("expansor", "Henrique"), decodificado.palavras)
    }

    @Test
    fun `o dicionario pessoal precisa ser uma lista`() {
        assertEquals(
            ErroDeBackup.FORMATO_INCORRETO,
            erro("""{"version":1,"personalDictionary":"expansor"}""")
        )
    }

    @Test
    fun `um backup so com dicionario pessoal e valido`() {
        val decodificado = certo("""{"version":1,"personalDictionary":["expansor"]}""")
        assertEquals(listOf("expansor"), decodificado.palavras)
        assertTrue(decodificado.comandos.isEmpty())
    }
}
