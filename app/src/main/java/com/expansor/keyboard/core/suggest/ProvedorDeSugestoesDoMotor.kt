package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexico
import com.expansor.keyboard.core.lang.ModeloDeAmbiguidade
import com.expansor.keyboard.core.lang.ModeloDeFrasesPessoais
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.text.RegrasDeTexto
import java.util.Locale

/**
 * As chips acima do teclado, calculadas inteiramente em memória.
 *
 * Contrato (ver [ProvedorDeSugestoes]):
 * * campos seguros, `configuracoes.sugestoesAtivas = false`, palavras protegidas, contexto de
 *   URL/e-mail e tokens de comando produzem **nada**;
 * * com uma palavra sob o cursor, devolve candidatas do léxico mescladas com o dicionário pessoal,
 *   da melhor para a pior, limitadas a `pedido.limite`;
 * * quando a melhor candidata não é o que o usuário digitou, a própria palavra digitada vira a
 *   primeira chip ([TipoDeSugestao.PALAVRA_DIGITADA]) para que a correção possa ser recusada com
 *   um toque;
 * * com o cursor fechando uma palavra que já está no campo, devolve correções para *ela*
 *   ([TipoDeSugestao.PALAVRA_ANTERIOR]) — inclusive uma palavra que foi digitada minutos antes e
 *   que o usuário alcançou movendo o cursor;
 * * sem palavra sob o cursor nem palavra fechada por ele, prevê a próxima palavra a partir do
 *   modelo de bigramas, ou não devolve nada (nunca uma palavra aleatória);
 * * candidatas bilíngues só são acrescentadas quando o idioma principal ficou aquém e a palavra
 *   passa pelo [PortaoDeIdioma];
 * * nunca IO, nunca bloqueante. Meta: bem abaixo de 5 ms por chamada na thread do IME.
 *
 * A lista devolvida é imutável e pode ser compartilhada com [CacheDeSugestoes]; quem chama não
 * pode alterá-la.
 */
class ProvedorDeSugestoesDoMotor(
    private val lexico: () -> Lexico?,
    /** Instantâneo do dicionário pessoal, já em minúsculas (ver RepositorioDeDicionarioPessoal). */
    private val palavrasPessoais: () -> Set<String> = { emptySet() },
    /** Costura para um detector de idioma de verdade; por padrão usa a heurística do léxico. */
    portaoDeIdioma: PortaoDeIdioma? = null,
    /**
     * As sequências que **este** usuário escreve (`oi` -> `bom`), aprendidas no aparelho. Elas vêm
     * antes do corpus: o que a pessoa escreve vale mais que a média da língua. Ver
     * [com.expansor.keyboard.core.lang.ModeloDeFrasesPessoais].
     */
    private val frasesPessoais: () -> ModeloDeFrasesPessoais? = { null }
) : ProvedorDeSugestoes {

    private val cache = CacheDeSugestoes()
    private val ambiguidade = CorretorDeAmbiguidade()
    private val portaoExplicito: PortaoDeIdioma? = portaoDeIdioma
    private var lexicoEmCache: Lexico? = null
    private var portaoHeuristico: PortaoDeIdioma = PortaoDeIdioma.NENHUM

    /** Instantâneo do dicionário pessoal usado na última consulta (ver [sugerir]). */
    private var pessoaisEmCache: Set<String>? = null

    /** Versão do modelo de frases da última consulta (ver [invalidarSeOsPessoaisMudaram]). */
    private var versaoDasFrases: Long = -1

    override fun sugerir(pedido: PedidoDeSugestao): List<Sugestao> {
        if (pedido.campoSeguro) return NENHUMA_SUGESTAO
        val configuracoes = pedido.configuracoes
        if (!configuracoes.sugestoesAtivas) return NENHUMA_SUGESTAO
        val limite = pedido.limite.coerceIn(0, MAXIMO_DE_CHIPS)
        if (limite == 0) return NENHUMA_SUGESTAO
        invalidarSeOsPessoaisMudaram()
        val dicionario = lexico() ?: return NENHUMA_SUGESTAO
        val idioma = pedido.idioma
        if (!dicionario.estaCarregado(idioma)) return NENHUMA_SUGESTAO
        val palavra = pedido.palavraAtual
        return when {
            palavra.isNotEmpty() -> palavraAtual(pedido, dicionario, limite)
            pedido.palavraAnterior.isNotEmpty() -> {
                // Uma palavra já confirmada que o dicionário conhece não tem o que corrigir: nesse
                // caso a faixa continua sendo da previsão, como sempre foi.
                val correcoes = correcaoDaPalavraAnterior(pedido, dicionario, limite)
                if (correcoes.isEmpty()) prever(pedido, dicionario, limite) else correcoes
            }
            else -> prever(pedido, dicionario, limite)
        }
    }

    /**
     * Descarta o cache: chame depois que o léxico termina de carregar ou que uma palavra pessoal é
     * acrescentada.
     */
    override fun invalidar() {
        cache.limpar()
    }

    /**
     * Uma palavra pessoal nova muda a resposta para a mesma consulta (ela deixa de ser corrigível e
     * passa a contar como conhecida), e a chave do cache não sabe disso. A identidade do conjunto é
     * o sinal: `RepositorioDeDicionarioPessoal` substitui o `Set` inteiro a cada mudança.
     *
     * O modelo de frases tem o mesmo problema por outro motivo — aprender `oi -> bom` muda a
     * continuação de `oi b` —, e ele resolve com um contador de versão.
     */
    private fun invalidarSeOsPessoaisMudaram() {
        val pessoais = palavrasPessoais()
        val versao = frasesPessoais()?.versao ?: -1L
        if (pessoais === pessoaisEmCache && versao == versaoDasFrases) return
        pessoaisEmCache = pessoais
        versaoDasFrases = versao
        cache.limpar()
    }

    // --------------------------------------------------------------- próxima palavra

    private fun prever(pedido: PedidoDeSugestao, dicionario: Lexico, limite: Int): List<Sugestao> {
        if (!pedido.configuracoes.previsaoDeProximaPalavra) return NENHUMA_SUGESTAO
        val anterior = FormaDaPalavra.ultimaPalavraAntesDe(pedido.antes) ?: return NENHUMA_SUGESTAO
        val proximas = seguidoresDe(anterior, dicionario, pedido.idioma, limite)
        if (proximas.isEmpty()) return NENHUMA_SUGESTAO
        val capitalizar = RegrasDeTexto.deveCapitalizarProxima(pedido.antes)
        val saida = ArrayList<Sugestao>(minOf(proximas.size, limite))
        for (bruta in proximas) {
            if (saida.size >= limite) break
            val texto = bruta.trim()
            if (texto.isEmpty() || texto.equals(anterior, ignoreCase = true)) continue
            if (ehDuplicada(saida, texto)) continue
            val renderizado = if (capitalizar) {
                FormaDaPalavra.aplicarEm(texto, PadraoDeCaixa.TITULO)
            } else {
                texto
            }
            saida.add(
                Sugestao(renderizado, TipoDeSugestao.PROXIMA_PALAVRA, confianca = 0.8 - 0.05 * saida.size)
            )
        }
        return if (saida.isEmpty()) NENHUMA_SUGESTAO else saida
    }

    /**
     * As palavras que costumam vir depois de [anterior], somando as duas fontes nesta ordem: o que
     * o usuário escreve (modelo pessoal) e o corpus do idioma.
     *
     * A ordem importa. Depois de `oi`, o corpus oferece `para`; quem escreve `bom` está dizendo ao
     * teclado que, para *ele*, a frase é `bom dia`. O aprendizado pessoal é o único sinal de que o
     * teclado dispõe sobre a vida do dono, e ele vence a média da língua.
     */
    private fun seguidoresDe(anterior: String, dicionario: Lexico, idioma: Idioma, limite: Int): List<String> {
        val pessoais = frasesPessoais()?.preverDepois(anterior, limite).orEmpty()
        val doCorpus = try {
            dicionario.preverProxima(anterior.lowercase(Locale.ROOT), idioma, limite)
        } catch (_: Throwable) {
            emptyList()
        }
        if (pessoais.isEmpty()) return doCorpus
        if (doCorpus.isEmpty()) return pessoais
        val saida = ArrayList<String>(minOf(limite, pessoais.size + doCorpus.size))
        for (palavra in pessoais) {
            if (saida.size >= limite) return saida
            saida.add(palavra)
        }
        for (palavra in doCorpus) {
            if (saida.size >= limite) return saida
            var repetida = false
            for (existente in saida) {
                if (existente.equals(palavra, ignoreCase = true)) {
                    repetida = true
                    break
                }
            }
            if (!repetida) saida.add(palavra)
        }
        return saida
    }

    /**
     * Continuação de uma frase que o usuário já começou: com `oi b` no cursor, `bom` — porque `oi`
     * costuma ser seguido de `bom` no que esta pessoa escreve (ou no corpus).
     *
     * É o mesmo mecanismo do Gboard que o dono pediu: as primeiras letras bastam para o teclado
     * reconhecer a frase e completá-la. A comparação é sem acento e sem caixa (`B` casa com `bom`),
     * e a pastilha vem com a caixa que o usuário está usando.
     */
    private fun acrescentarContinuacaoDeFrase(
        saida: MutableList<Sugestao>,
        pedido: PedidoDeSugestao,
        dicionario: Lexico,
        palavra: String,
        anterior: String,
        limite: Int
    ) {
        if (!pedido.configuracoes.previsaoDeProximaPalavra) return
        if (saida.size >= limite) return
        if (anterior.isEmpty()) return
        val digitado = FormaDaPalavra.normalizar(palavra)
        if (digitado.length < MINIMO_PARA_CONTINUAR_FRASE) return
        val seguidores = seguidoresDe(anterior, dicionario, pedido.idioma, LIMITE_DE_SEGUIDORES_DA_FRASE)
        if (seguidores.isEmpty()) return
        val padrao = FormaDaPalavra.padraoDe(palavra)
        var acrescentadas = 0
        for (seguidor in seguidores) {
            if (saida.size >= limite || acrescentadas >= MAXIMO_DE_CONTINUACOES) return
            val normalizado = FormaDaPalavra.normalizar(seguidor)
            // Só completa o que o usuário começou a digitar, e nunca devolve o que já está lá.
            if (normalizado.length <= digitado.length) continue
            if (!normalizado.startsWith(digitado)) continue
            val renderizado = FormaDaPalavra.aplicarEm(seguidor, padrao)
            if (ehDuplicada(saida, renderizado)) continue
            saida.add(Sugestao(renderizado, TipoDeSugestao.PALAVRA_ATUAL, confianca = 0.9 - 0.05 * saida.size))
            acrescentadas++
        }
    }

    // --------------------------------------------------------------- palavra atual

    private fun palavraAtual(pedido: PedidoDeSugestao, dicionario: Lexico, limite: Int): List<Sugestao> {
        val configuracoes = pedido.configuracoes
        val palavra = pedido.palavraAtual
        val idioma = pedido.idioma

        if (ehTokenDeComando(palavra, configuracoes)) return NENHUMA_SUGESTAO
        if (ehIntocavel(palavra)) return NENHUMA_SUGESTAO
        if (RegrasDeTexto.dentroDeUrlOuEmail(pedido.antes)) return NENHUMA_SUGESTAO

        // Palavras que se escrevem de duas formas (`e`/`é`, `esta`/`está`) dependem da palavra
        // anterior, então a resposta delas faz parte da chave do cache; palavras não ambíguas passam
        // "" e mantêm o caminho antigo.
        val modelo = buscarAmbiguidade(dicionario, idioma)
        val contexto = if (modelo == null) null else antesDaPalavra(pedido.antes, palavra)
        val antecessor = if (modelo == null || contexto == null) {
            ""
        } else {
            ambiguidade.chaveDoAntecessor(contexto).orEmpty()
        }
        val sugestaoDeContexto = if (modelo == null || contexto == null) {
            null
        } else {
            ambiguidade.sugerir(palavra, contexto, modelo)
        }
        // A palavra que veio antes também decide a faixa (a continuação de frase depende dela), então
        // ela é parte da chave do cache — sem isso, a mesma palavra digitada depois de outra palavra
        // recebia as pastilhas da anterior.
        val textoAntesDaPalavra = contexto ?: antesDaPalavra(pedido.antes, palavra)
        val anterior = FormaDaPalavra.ultimaPalavraAntesDe(textoAntesDaPalavra).orEmpty()

        cache.buscar(palavra, idioma, limite, configuracoes.sugestoesBilingues, antecessor, anterior)
            ?.let { return it }

        val portao = portaoPara(dicionario)
        val normalizada = FormaDaPalavra.normalizar(palavra)
        val padrao = FormaDaPalavra.padraoDe(palavra)
        val pessoais = palavrasPessoais()
        val acertoPessoal = pessoalExata(pessoais, palavra)
        val conhecida = acertoPessoal != null || contemComSeguranca(dicionario, palavra, idioma)

        // Uma palavra que os dicionários já conhecem não precisa de busca difusa: a faixa mostra a
        // própria palavra, então toda a varredura da árvore de palavras era paga e depois jogada
        // fora — a cada tecla, na thread de UI.
        val classificadas: List<Candidata> = if (conhecida) {
            emptyList()
        } else {
            ColetorDeCandidatas.coletar(
                dicionario,
                palavra,
                normalizada,
                idioma,
                LIMITE_DE_BUSCA,
                DISTANCIA_MAXIMA
            ).also { it.sortWith(Candidata.ORDEM) }
        }

        val saida = ArrayList<Sugestao>(limite)
        if (conhecida) {
            // O usuário digitou uma palavra real: ela fica na faixa, primeiro, exatamente como foi
            // digitada.
            saida.add(Sugestao(palavra, TipoDeSugestao.PALAVRA_ATUAL, confianca = 1.0))
        } else if (classificadas.isNotEmpty() && FormaDaPalavra.ehPalavraSimples(palavra)) {
            // Oferece a palavra exata para que um toque recuse a correção.
            saida.add(Sugestao(palavra, TipoDeSugestao.PALAVRA_DIGITADA, confianca = 0.0))
        }
        // A outra grafia de uma palavra ambígua, quando a palavra anterior não deixa dúvida
        // (`ele e` -> `é`). Vem logo depois da própria palavra, então recusá-la custa um toque só.
        if (sugestaoDeContexto != null) {
            val substituto = sugestaoDeContexto.substituto
            if (substituto != null && saida.size < limite && !ehDuplicada(saida, substituto)) {
                saida.add(
                    Sugestao(substituto, TipoDeSugestao.PALAVRA_ATUAL, confianca = sugestaoDeContexto.confianca)
                )
            }
        }
        // Completar a frase que o usuário começou vem antes de uma correção ortográfica de
        // distância duvidosa: `oi b` -> `bom` é uma previsão de contexto, enquanto as candidatas
        // para um fragmento de duas letras (`bo` -> `com`) são um palpite sobre o que ele quis
        // digitar. As duas cabem na faixa quando há espaço.
        acrescentarContinuacaoDeFrase(saida, pedido, dicionario, palavra, anterior, limite)
        // A palavra que está sendo digitada como começo de outra (`descul` -> `desculpa`) é a
        // pergunta mais frequente de todas enquanto se digita, e a busca por distância de edição
        // não a responde (as letras que faltam seriam "erros"). Sem isto, a faixa ficava vazia no
        // meio de palavras comuns.
        if (!conhecida) acrescentarCompletacoes(saida, dicionario, palavra, idioma, padrao, limite)
        acrescentarCandidatas(saida, classificadas, padrao, limite)

        if (configuracoes.sugestoesBilingues && saida.size < limite && !conhecida) {
            acrescentarBilingues(saida, dicionario, portao, palavra, normalizada, idioma, padrao, limite)
        }

        val resultado: List<Sugestao> = if (saida.isEmpty()) NENHUMA_SUGESTAO else saida
        cache.guardar(palavra, idioma, limite, configuracoes.sugestoesBilingues, resultado, antecessor, anterior)
        return resultado
    }

    /**
     * O texto de [antes] que vem antes da palavra sendo digitada: [antes] termina com essa palavra,
     * então ela é cortada antes de a palavra anterior ser procurada.
     */
    private fun antesDaPalavra(antes: CharSequence, palavra: String): CharSequence {
        var fim = antes.length
        var removidos = 0
        while (fim > 0 && removidos < palavra.length && RegrasDeTexto.ehCaractereInternoDePalavra(antes[fim - 1])) {
            fim--
            removidos++
        }
        return antes.subSequence(0, fim)
    }

    /**
     * A palavra que está sendo digitada como começo de uma palavra do léxico (`descul` ->
     * `desculpa`, `ningu` -> `ninguém`, `realme` -> `realmente`).
     *
     * São as candidatas de **completude**, não de correção: nenhuma letra foi digitada errado, e a
     * ordem é a da frequência no corpus — completar com a palavra mais comum é o que o usuário
     * espera. A caixa digitada é espelhada, como em todas as chips.
     */
    private fun acrescentarCompletacoes(
        saida: MutableList<Sugestao>,
        dicionario: Lexico,
        palavra: String,
        idioma: Idioma,
        padrao: PadraoDeCaixa,
        limite: Int
    ) {
        if (!FormaDaPalavra.ehPalavraSimples(palavra)) return
        val completacoes = try {
            dicionario.completar(palavra, idioma, LIMITE_DE_COMPLETACOES)
        } catch (_: Throwable) {
            emptyList()
        }
        for (completacao in completacoes) {
            if (saida.size >= limite) return
            if (completacao.length <= palavra.length) continue
            if (!completacao.regionMatches(0, palavra, 0, palavra.length, ignoreCase = true)) continue
            val texto = FormaDaPalavra.aplicarEm(completacao, padrao)
            if (ehDuplicada(saida, texto)) continue
            saida.add(Sugestao(texto, TipoDeSugestao.PALAVRA_ATUAL, confianca = 0.98 - 0.05 * saida.size))
        }
    }

    private fun acrescentarCandidatas(
        saida: MutableList<Sugestao>,
        classificadas: List<Candidata>,
        padrao: PadraoDeCaixa,
        limite: Int
    ) {
        for (candidata in classificadas) {
            if (saida.size >= limite) return
            val texto = FormaDaPalavra.aplicarEm(candidata.texto, padrao)
            if (ehDuplicada(saida, texto)) continue
            saida.add(
                Sugestao(texto, TipoDeSugestao.PALAVRA_ATUAL, confianca = 0.95 - 0.08 * saida.size)
            )
        }
    }

    /**
     * Candidatas do segundo idioma, acrescentadas depois das principais.
     *
     * Duas condições, ambas necessárias: a palavra precisa ser plausível para o outro idioma e o
     * idioma principal precisa ter ficado aquém. Uma palavra que o léxico principal já conhece
     * nunca recebe correção estrangeira (`casa` não pode virar `cash`).
     */
    private fun acrescentarBilingues(
        saida: MutableList<Sugestao>,
        dicionario: Lexico,
        portao: PortaoDeIdioma,
        palavra: String,
        normalizada: String,
        idioma: Idioma,
        padrao: PadraoDeCaixa,
        limite: Int
    ) {
        val outro = if (idioma == Idioma.PT_BR) Idioma.EN else Idioma.PT_BR
        if (!estaCarregadoComSeguranca(dicionario, outro)) return
        if (!portao.ehPlausivel(palavra, outro)) return
        val candidatas = ColetorDeCandidatas.coletar(
            dicionario,
            palavra,
            normalizada,
            outro,
            LIMITE_DE_BUSCA,
            DISTANCIA_MAXIMA
        )
        candidatas.sortWith(Candidata.ORDEM)
        for (candidata in candidatas) {
            if (saida.size >= limite) return
            val texto = FormaDaPalavra.aplicarEm(candidata.texto, padrao)
            // nunca "corrigir" para dentro do outro idioma
            if (contemComSeguranca(dicionario, texto, idioma)) continue
            if (ehDuplicada(saida, texto)) continue
            saida.add(
                Sugestao(texto, TipoDeSugestao.PALAVRA_ATUAL, confianca = 0.5 - 0.05 * saida.size)
            )
        }
    }

    // --------------------------------------------------------------- palavra anterior

    /**
     * Correções para a palavra que o cursor está fechando, que o editor já considera confirmada.
     *
     * A diferença de contrato com [palavraAtual] é o que o toque faz: aqui a correção substitui
     * texto existente, então a faixa **não** oferece a própria palavra como chip de recusa (não há
     * correção pendente para recusar) nem a repetição de uma palavra conhecida (não há o que
     * fazer). Se a palavra já é conhecida — ou pessoal, protegida, ou sintaxe de endereço — a
     * resposta é vazia, e quem chamou volta para a previsão.
     *
     * Candidatas do segundo idioma ficam de fora de propósito: em texto já escrito, trocar `pai`
     * por `pay` porque o outro léxico também o conhece é exatamente a correção que ninguém pediu.
     */
    private fun correcaoDaPalavraAnterior(
        pedido: PedidoDeSugestao,
        dicionario: Lexico,
        limite: Int
    ): List<Sugestao> {
        val palavra = pedido.palavraAnterior
        if (ehTokenDeComando(palavra, pedido.configuracoes)) return NENHUMA_SUGESTAO
        if (ehIntocavel(palavra)) return NENHUMA_SUGESTAO
        if (!FormaDaPalavra.ehPalavraSimples(palavra)) return NENHUMA_SUGESTAO
        if (RegrasDeTexto.dentroDeUrlOuEmail(pedido.antes)) return NENHUMA_SUGESTAO
        if (pessoalExata(palavrasPessoais(), palavra) != null) return NENHUMA_SUGESTAO
        if (contemComSeguranca(dicionario, palavra, pedido.idioma)) return NENHUMA_SUGESTAO

        val candidatas = ColetorDeCandidatas.coletar(
            dicionario,
            palavra,
            FormaDaPalavra.normalizar(palavra),
            pedido.idioma,
            LIMITE_DE_BUSCA,
            DISTANCIA_MAXIMA
        )
        candidatas.sortWith(Candidata.ORDEM)
        val padrao = FormaDaPalavra.padraoDe(palavra)
        val saida = ArrayList<Sugestao>(minOf(limite, candidatas.size))
        for (candidata in candidatas) {
            if (saida.size >= limite) break
            val texto = FormaDaPalavra.aplicarEm(candidata.texto, padrao)
            if (ehDuplicada(saida, texto)) continue
            saida.add(
                Sugestao(texto, TipoDeSugestao.PALAVRA_ANTERIOR, confianca = 0.95 - 0.08 * saida.size)
            )
        }
        return if (saida.isEmpty()) NENHUMA_SUGESTAO else saida
    }

    // --------------------------------------------------------------- auxiliares

    private fun portaoPara(dicionario: Lexico): PortaoDeIdioma {
        portaoExplicito?.let { return it }
        if (lexicoEmCache !== dicionario) {
            lexicoEmCache = dicionario
            portaoHeuristico = PortaoDeIdiomaDoLexico { dicionario }
        }
        return portaoHeuristico
    }

    /**
     * Palavras para as quais não publicamos chip alguma: dígitos, pontuação de URL, camel case
     * deliberado.
     */
    private fun ehIntocavel(palavra: String): Boolean {
        var letras = 0
        for (c in palavra) {
            when {
                c.isDigit() -> return true
                c == '@' || c == '/' || c == '.' || c == ':' || c == '\\' -> return true
                c.isLetter() -> letras++
            }
        }
        if (letras == 0) return true
        return FormaDaPalavra.padraoDe(palavra) == PadraoDeCaixa.MISTO
    }

    private fun ehTokenDeComando(palavra: String, configuracoes: Configuracoes): Boolean {
        val prefixo = configuracoes.prefixoDeComando
        return prefixo.isNotEmpty() && palavra.startsWith(prefixo)
    }

    private fun ehDuplicada(saida: List<Sugestao>, texto: String): Boolean {
        for (existente in saida) {
            if (existente.texto.equals(texto, ignoreCase = true)) return true
        }
        return false
    }

    private fun pessoalExata(pessoais: Set<String>, palavra: String): String? {
        if (pessoais.isEmpty()) return null
        val chave = palavra.lowercase(Locale.ROOT)
        return if (pessoais.contains(chave)) chave else null
    }

    private fun contemComSeguranca(dicionario: Lexico, palavra: String, idioma: Idioma): Boolean = try {
        dicionario.contem(palavra, idioma)
    } catch (_: Throwable) {
        false
    }

    private fun estaCarregadoComSeguranca(dicionario: Lexico, idioma: Idioma): Boolean = try {
        dicionario.estaCarregado(idioma)
    } catch (_: Throwable) {
        false
    }

    private fun buscarAmbiguidade(dicionario: Lexico, idioma: Idioma): ModeloDeAmbiguidade? = try {
        dicionario.ambiguidade(idioma)
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val MAXIMO_DE_CHIPS = 6
        const val DISTANCIA_MAXIMA = 3
        const val LIMITE_DE_BUSCA = 12

        /** Letras digitadas que já bastam para o teclado reconhecer o começo da próxima palavra. */
        const val MINIMO_PARA_CONTINUAR_FRASE = 2

        /** Seguidores consultados ao completar uma frase (o dobro dos que cabem na faixa). */
        const val LIMITE_DE_SEGUIDORES_DA_FRASE = 8

        /** Teto de pastilhas de continuação de frase: as outras pertencem à correção da palavra. */
        const val MAXIMO_DE_CONTINUACOES = 2

        /** Completudes consultadas por tecla: o dobro do que cabe na faixa. */
        const val LIMITE_DE_COMPLETACOES = 6
    }
}

/**
 * Resultado vazio compartilhado: a faixa pede por ele o tempo todo, então nunca o aloque duas
 * vezes.
 */
internal val NENHUMA_SUGESTAO: List<Sugestao> = emptyList()
