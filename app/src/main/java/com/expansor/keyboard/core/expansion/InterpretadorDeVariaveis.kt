package com.expansor.keyboard.core.expansion

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Uma `{{variavel}}` encontrada dentro do corpo de um comando.
 *
 * [chave] é a identidade insensível a maiúsculas usada para armazenamento/consulta,
 * [nomeDeExibicao] é a grafia da primeira ocorrência (o que o formulário mostra ao usuário) e
 * [valorPadrao] vem da sintaxe `{{nome=padrao}}`.
 */
data class EspecificacaoDeVariavel(
    val chave: String,
    val nomeDeExibicao: String,
    val valorPadrao: String? = null,
    val integrada: Boolean = false
)

/**
 * Interpretador/renderizador da linguagem de modelo `{{variavel}}`.
 *
 * Regras (deliberadamente simples, para que um não-programador consiga usar):
 *  * `{{nome}}`            -> valor fornecido pelo usuário.
 *  * `{{nome=Henrique}}`   -> valor fornecido pelo usuário, pré-preenchido com "Henrique".
 *  * `{{ nome }}`          -> espaços em volta do nome são ignorados.
 *  * `{{data}}`, `{{hora}}`, `{{ano}}`, `{{dia_semana}}`, `{{data_hora}}`, `{{saudacao}}`
 *                          -> resolvidas automaticamente pelo teclado, nunca perguntadas.
 *    Um nome reservado nunca é perguntado ao usuário; para ter uma saudação escolhida por ele,
 *    use outro nome (`{{tratamento=bom dia}}`).
 *  * Qualquer coisa que não case com a gramática de nome fica intocada, para que um `{{`
 *    literal no texto sobreviva.
 *
 * Nomes de variável podem conter letras (inclusive acentuadas), dígitos, `_` e `-`, precisam
 * começar por letra ou `_` e são limitados a 32 caracteres.
 */
object InterpretadorDeVariaveis {

    /** Variáveis integradas, na ordem em que são documentadas para o usuário. */
    val NOMES_INTEGRADOS: Set<String> = linkedSetOf(
        "data", "data_hora", "hora", "ano", "dia_semana", "saudacao"
    )

    private val PADRAO_DE_NOME = Regex("^[\\p{L}_][\\p{L}0-9_-]{0,31}$")

    /**
     * Extrai as variáveis de [modelo] na ordem da primeira aparição, sem repetição de acordo com
     * [EspecificacaoDeVariavel.chave]. As integradas são incluídas para que quem chama possa
     * decidir ocultá-las.
     */
    fun extrair(modelo: String): List<EspecificacaoDeVariavel> {
        val achadas = LinkedHashMap<String, EspecificacaoDeVariavel>()
        var i = 0
        while (i < modelo.length - 1) {
            if (modelo[i] != '{' || modelo[i + 1] != '{') {
                i++
                continue
            }
            val fechamento = modelo.indexOf("}}", i + 2)
            if (fechamento < 0) break
            val trecho = modelo.substring(i + 2, fechamento)
            val especificacao = interpretarInterno(trecho)
            if (especificacao == null) {
                i += 2
                continue
            }
            achadas.putIfAbsent(especificacao.chave, especificacao)
            i = fechamento + 2
        }
        return achadas.values.toList()
    }

    /** Apenas as variáveis que o usuário precisa preencher (as integradas ficam de fora). */
    fun extrairEntradas(modelo: String): List<EspecificacaoDeVariavel> =
        extrair(modelo).filter { !it.integrada }

    private fun interpretarInterno(trecho: String): EspecificacaoDeVariavel? {
        val aparado = trecho.trim()
        if (aparado.isEmpty()) return null
        val posicaoDoIgual = aparado.indexOf('=')
        val nomeBruto = if (posicaoDoIgual >= 0) aparado.substring(0, posicaoDoIgual).trim() else aparado
        val padraoBruto = if (posicaoDoIgual >= 0) aparado.substring(posicaoDoIgual + 1) else null
        if (!PADRAO_DE_NOME.matches(nomeBruto)) return null
        val chave = nomeBruto.lowercase(Locale.ROOT)
        return EspecificacaoDeVariavel(
            chave = chave,
            nomeDeExibicao = nomeBruto,
            valorPadrao = padraoBruto,
            integrada = chave in NOMES_INTEGRADOS
        )
    }

    /**
     * Renderiza [modelo] com [valores] (indexados por [EspecificacaoDeVariavel.chave]; uma
     * consulta pelo nome de exibição cru também funciona) mais as variáveis integradas de [agora].
     *
     * Valores ausentes caem no padrão declarado e, depois, em uma cadeia vazia. O modelo original
     * nunca é modificado e acentos/emojis/quebras de linha são preservados byte a byte.
     */
    fun renderizar(
        modelo: String,
        valores: Map<String, String>,
        idioma: String = "pt_BR",
        agora: LocalDateTime = LocalDateTime.now()
    ): String {
        val integrados = valoresIntegradosPara(agora, idioma)
        val normalizados = valores.mapKeys { it.key.trim().lowercase(Locale.ROOT) }
        val construtor = StringBuilder(modelo.length + 32)
        var i = 0
        while (i < modelo.length) {
            if (i < modelo.length - 1 && modelo[i] == '{' && modelo[i + 1] == '{') {
                val fechamento = modelo.indexOf("}}", i + 2)
                if (fechamento >= 0) {
                    val especificacao = interpretarInterno(modelo.substring(i + 2, fechamento))
                    if (especificacao != null) {
                        // Um valor que o usuário limpou explicitamente é um valor: ele vence o
                        // padrão com que o comando foi escrito (`{{nome=Ana}}` + campo vazio
                        // costumava voltar como "Ana").
                        val chaveDeExibicao = especificacao.nomeDeExibicao.lowercase(Locale.ROOT)
                        val chaveFornecida = when {
                            normalizados.containsKey(especificacao.chave) -> especificacao.chave
                            normalizados.containsKey(chaveDeExibicao) -> chaveDeExibicao
                            else -> null
                        }
                        val substituto = when {
                            chaveFornecida != null -> normalizados[chaveFornecida].orEmpty()
                            else -> integrados[especificacao.chave] ?: especificacao.valorPadrao ?: ""
                        }
                        construtor.append(substituto)
                        i = fechamento + 2
                        continue
                    }
                }
            }
            construtor.append(modelo[i])
            i++
        }
        return construtor.toString()
    }

    /** Valores das variáveis automáticas em [agora], localizados por [idioma]. */
    fun valoresIntegradosPara(agora: LocalDateTime, idioma: String): Map<String, String> {
        val localidade = if (idioma.startsWith("en")) Locale.US else Locale.forLanguageTag("pt-BR")
        val data = DateTimeFormatter.ofPattern("dd/MM/yyyy", localidade).format(agora)
        val dataEmIngles = DateTimeFormatter.ofPattern("MM/dd/yyyy", localidade).format(agora)
        val horaFormatada = DateTimeFormatter.ofPattern("HH:mm", localidade).format(agora)
        val nomeDoDia = agora.dayOfWeek.getDisplayName(TextStyle.FULL, localidade)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(localidade) else it.toString() }
        // Saudação em caixa baixa de propósito: ela é um fragmento que o autor do comando encaixa
        // onde quiser, e o uso mais comum é no meio da frase ("Oi, {{saudacao}}!"). Com maiúscula
        // fixa, o comando só ficava correto no começo do texto; quem precisa de "Bom dia" no
        // início da frase capitaliza no próprio corpo do comando.
        val saudacao = when (agora.hour) {
            in 5..11 -> if (localidade == Locale.US) "good morning" else "bom dia"
            in 12..17 -> if (localidade == Locale.US) "good afternoon" else "boa tarde"
            else -> if (localidade == Locale.US) "good evening" else "boa noite"
        }
        val dataPrincipal = if (localidade == Locale.US) dataEmIngles else data
        return mapOf(
            "data" to dataPrincipal,
            "data_hora" to "$dataPrincipal $horaFormatada",
            "hora" to horaFormatada,
            "ano" to agora.year.toString(),
            "dia_semana" to nomeDoDia,
            "saudacao" to saudacao
        )
    }
}
