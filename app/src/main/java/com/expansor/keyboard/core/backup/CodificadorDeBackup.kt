package com.expansor.keyboard.core.backup

import com.expansor.keyboard.core.expansion.ValidadorDeGatilhos
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/**
 * O documento de backup gravado em disco.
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
 * Um `commands.json` puro (só `version` + `commands`) também é aceito, então um arquivo de
 * comandos copiado à mão pode ser importado sem conversão.
 *
 * As chaves JSON continuam em inglês (`@SerialName`): elas são o formato em disco já distribuído
 * para os usuários, não nomes de código. Só os nomes em Kotlin foram traduzidos.
 */
@Serializable
data class DocumentoDeBackup(
    @SerialName("format") val formato: String = CodificadorDeBackup.FORMATO,
    @SerialName("version") val versao: Int = CodificadorDeBackup.VERSAO_ATUAL,
    @SerialName("exportedAt") val exportadoEm: Long = 0L,
    @SerialName("appVersion") val versaoDoApp: String = "",
    @SerialName("commands") val comandos: List<Comando> = emptyList(),
    @SerialName("settings") val configuracoes: Configuracoes? = null,
    @SerialName("personalDictionary") val dicionarioPessoal: List<String> = emptyList()
)

/**
 * Codificador JSON puro do formato de backup: nenhum tipo Android, então cada regra abaixo é
 * coberta por testes unitários de JVM (`TesteDoCodificadorDeBackup`).
 *
 * A análise é deliberadamente tolerante em duas direções e rígida em uma:
 *
 *  * **tolerante para frente** — chaves desconhecidas de um app mais novo são ignoradas
 *    (`ignoreUnknownKeys`), valores de enum desconhecidos caem no padrão deles
 *    (`coerceInputValues`), e um comando que não pode ser lido é pulado em vez de descartar o
 *    arquivo inteiro;
 *  * **tolerante para trás** — todo campo exceto `version` tem padrão, e um documento com apenas
 *    `commands` (o antigo `commands.json`) é um backup válido;
 *  * **rígido** — o campo `version` é obrigatório e um arquivo de formato *mais novo* é recusado
 *    com [ErroDeBackup.VERSAO_NAO_SUPORTADA] em vez de ser entendido pela metade, e nada é
 *    gravado no aparelho a menos que o documento inteiro seja analisado com sucesso.
 */
object CodificadorDeBackup {

    /** Marcador gravado em todo arquivo, para que um JSON perdido seja fácil de reconhecer. */
    const val FORMATO = "expansor-backup"

    /** Versão do formato que esta build grava. Ver `docs/research/D-APP-notes.md`. */
    const val VERSAO_ATUAL = 1

    /** Versão mais antiga que esta build ainda consegue ler. */
    const val VERSAO_MINIMA_SUPORTADA = 1

    /** Teto rígido para um documento de backup: 5 MiB. Um backup real tem poucos kilobytes. */
    const val TAMANHO_MAXIMO_EM_BYTES = 5 * 1024 * 1024

    /** Palavra mais curta/longa do dicionário pessoal, espelhando `RepositorioDeDicionarioPessoal`. */
    private const val TAMANHO_MINIMO_DA_PALAVRA = 2
    private const val TAMANHO_MAXIMO_DA_PALAVRA = 40

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }

    // ------------------------------------------------------------------ resultado da decodificação

    /** Um backup analisado e saneado, pronto para ser aplicado. */
    data class Decodificado(
        val versao: Int,
        val comandos: List<Comando>,
        val configuracoes: Configuracoes?,
        val palavras: List<String>,
        /** Comandos presentes no arquivo que estavam ilegíveis ou tinham gatilho inválido/duplicado. */
        val comandosIgnorados: Int
    )

    sealed interface Resultado {
        data class Certo(val decodificado: Decodificado) : Resultado
        data class Erro(val erro: ErroDeBackup, val detalhe: String? = null) : Resultado
    }

    // ------------------------------------------------------------------ codificação

    /**
     * Serializa um backup completo. [exportadoEm] e [versaoDoApp] são parâmetros (não lidos do
     * relógio nem do build) para que os testes obtenham uma saída estável byte a byte.
     */
    fun codificar(
        comandos: List<Comando>,
        configuracoes: Configuracoes?,
        palavras: Collection<String>,
        exportadoEm: Long = System.currentTimeMillis(),
        versaoDoApp: String = ""
    ): String {
        val documento = DocumentoDeBackup(
            formato = FORMATO,
            versao = VERSAO_ATUAL,
            exportadoEm = exportadoEm,
            versaoDoApp = versaoDoApp,
            comandos = comandos,
            configuracoes = configuracoes,
            dicionarioPessoal = palavras.toList().sorted()
        )
        return json.encodeToString(DocumentoDeBackup.serializer(), documento)
    }

    // ------------------------------------------------------------------ decodificação

    fun decodificar(bruto: String, maximoDeBytes: Int = TAMANHO_MAXIMO_EM_BYTES): Resultado {
        if (bruto.length > maximoDeBytes) {
            return Resultado.Erro(ErroDeBackup.GRANDE_DEMAIS)
        }
        if (bruto.isBlank()) {
            return Resultado.Erro(ErroDeBackup.ARQUIVO_VAZIO)
        }
        val raiz = try {
            json.parseToJsonElement(bruto)
        } catch (e: Throwable) {
            return Resultado.Erro(ErroDeBackup.NAO_EH_JSON, e.message)
        }
        if (raiz !is JsonObject) {
            return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "not-a-json-object")
        }
        return decodificarObjeto(raiz)
    }

    /** Igual a [decodificar], mas medindo o tamanho em UTF-8, que é o que o arquivo pesa de fato. */
    fun decodificarBytes(bytes: ByteArray, maximoDeBytes: Int = TAMANHO_MAXIMO_EM_BYTES): Resultado {
        if (bytes.size > maximoDeBytes) return Resultado.Erro(ErroDeBackup.GRANDE_DEMAIS)
        if (bytes.isEmpty()) return Resultado.Erro(ErroDeBackup.ARQUIVO_VAZIO)
        return decodificar(bytes.toString(Charsets.UTF_8), maximoDeBytes)
    }

    private fun decodificarObjeto(raiz: JsonObject): Resultado {
        val elementoDeVersao = raiz["version"]
            ?: return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "missing-version")
        val versao = (elementoDeVersao as? JsonPrimitive)?.let { primitivo ->
            if (primitivo.isString) null else primitivo.content.toIntOrNull()
        } ?: return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "bad-version")
        if (versao <= 0) return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "bad-version")
        if (versao > VERSAO_ATUAL) {
            return Resultado.Erro(ErroDeBackup.VERSAO_NAO_SUPORTADA, versao.toString())
        }
        if (versao < VERSAO_MINIMA_SUPORTADA) {
            return Resultado.Erro(ErroDeBackup.VERSAO_NAO_SUPORTADA, versao.toString())
        }

        val elementoDeComandos = raiz[CAMPO_COMANDOS]?.takeIf { it !is JsonNull }
        val elementoDePalavras = raiz[CAMPO_PALAVRAS]?.takeIf { it !is JsonNull }
        val elementoDeConfiguracoes = raiz[CAMPO_CONFIGURACOES]?.takeIf { it !is JsonNull }
        if (elementoDeComandos == null && elementoDePalavras == null && elementoDeConfiguracoes == null) {
            return Resultado.Erro(ErroDeBackup.SEM_CONTEUDO)
        }
        // Um campo presente mas com o tipo errado de valor é um documento malformado, não um
        // documento vazio: dizer "formato incorreto" ao usuário é mais útil que "sem conteúdo".
        if (elementoDeComandos != null && elementoDeComandos !is JsonArray) {
            return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "commands-not-a-list")
        }
        if (elementoDePalavras != null && elementoDePalavras !is JsonArray) {
            return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "words-not-a-list")
        }

        // ---- comandos: decodificados um a um, para que uma única entrada quebrada não perca o resto
        var ignorados = 0
        val vistos = HashSet<String>()
        val comandos = ArrayList<Comando>()
        if (elementoDeComandos != null) {
            for (elemento in elementoDeComandos) {
                val comando = lerComando(elemento)
                val gatilho = comando?.let { sanitizarGatilho(it.gatilho) }
                if (comando == null || gatilho == null || !vistos.add(gatilho)) {
                    ignorados++
                    continue
                }
                comandos.add(comando.copy(gatilho = gatilho))
            }
        }

        // ---- configurações: um objeto que não conseguimos ler é descartado, nunca motivo para
        //      fazer a importação falhar
        if (elementoDeConfiguracoes != null && elementoDeConfiguracoes !is JsonObject) {
            return Resultado.Erro(ErroDeBackup.FORMATO_INCORRETO, "settings-not-an-object")
        }
        val configuracoes = lerConfiguracoes(elementoDeConfiguracoes)

        // ---- dicionário pessoal
        val palavras = ArrayList<String>()
        if (elementoDePalavras != null) {
            val palavrasVistas = HashSet<String>()
            for (elemento in elementoDePalavras) {
                val palavra = (elemento as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
                val limpa = palavra.trim()
                if (!ehPalavraUtilizavel(limpa)) continue
                if (palavrasVistas.add(limpa.lowercase(Locale.ROOT))) palavras.add(limpa)
            }
        }

        return Resultado.Certo(Decodificado(versao, comandos, configuracoes, palavras, ignorados))
    }

    private fun lerComando(elemento: JsonElement): Comando? {
        if (elemento !is JsonObject) return null
        return try {
            json.decodeFromJsonElement(Comando.serializer(), elemento)
        } catch (_: Throwable) {
            null
        }
    }

    private fun lerConfiguracoes(elemento: JsonElement?): Configuracoes? {
        if (elemento !is JsonObject) return null
        return try {
            json.decodeFromJsonElement(Configuracoes.serializer(), elemento)
        } catch (_: Throwable) {
            // Um app mais novo pode ter gravado um valor que esta build não sabe representar.
            // Cair nos padrões aqui resetaria a configuração do usuário em silêncio na
            // operação de SUBSTITUIR, então o chamador mantém a configuração atual recebendo null.
            null
        }
    }

    /**
     * Aplica exatamente a regra que [ValidadorDeGatilhos] impõe no editor: prefixo removido,
     * minúsculas, `a-z 0-9 _ -`, de 1 a 32 caracteres. Usar o próprio validador mantém uma única
     * fonte da verdade para o alfabeto.
     */
    private fun sanitizarGatilho(bruto: String): String? {
        if (bruto.isBlank()) return null
        return when (val resultado = ValidadorDeGatilhos.validar(bruto, emptyList(), null, "/")) {
            is ValidadorDeGatilhos.Resultado.Valido -> resultado.gatilho
            is ValidadorDeGatilhos.Resultado.Invalido -> null
        }
    }

    /** Espelha a regra de aceitação de `RepositorioDeDicionarioPessoal.adicionar`. */
    private fun ehPalavraUtilizavel(palavra: String): Boolean {
        if (palavra.length !in TAMANHO_MINIMO_DA_PALAVRA..TAMANHO_MAXIMO_DA_PALAVRA) return false
        if (palavra.any { it.isWhitespace() }) return false
        return palavra.any { it.isLetter() }
    }

    private const val CAMPO_COMANDOS = "commands"
    private const val CAMPO_CONFIGURACOES = "settings"
    private const val CAMPO_PALAVRAS = "personalDictionary"
}
