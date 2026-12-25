package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexico
import com.expansor.keyboard.core.lang.ModeloDeAmbiguidade
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.text.RegrasDeTexto
import java.util.Locale

/**
 * A política de autocorreção: decide se o teclado pode substituir silenciosamente uma palavra que
 * o usuário acabou de confirmar.
 *
 * A ordem das guardas em [decidir] *é* a política, e ela não é negociável:
 *
 *  1. nível `DESLIGADA`, formas protegidas, contexto de URL/e-mail, tokens de comando;
 *  2. uma palavra do dicionário pessoal;
 *  3. **desambiguação por contexto, para palavras que se escrevem de duas formas** (`e`/`é`,
 *     `esta`/`está`): a única regra autorizada a tocar uma palavra que o dicionário já aceita, e a
 *     única que pode agir sobre uma palavra de uma letra. Ver [CorretorDeAmbiguidade];
 *  4. palavras de um caractere;
 *  5. **uma palavra que o léxico conhece — a regra mais importante de todas**: uma palavra
 *     conhecida nunca é substituída, e é isso que evita a falha clássica "o teclado corrigiu uma
 *     palavra correta";
 *  6. restauração de acentos (sempre permitida, em todos os níveis acima de `DESLIGADA`);
 *  7. correções de distância 1 em `MODERADA`, distância 2 e erros de toque também em `AGRESSIVA`;
 *  8. abreviações (`hj` -> `hoje`), que exigem uma margem de frequência muito maior.
 *
 * Toda guarda falha *fechada*: quando o léxico não está carregado, ou um valor parece estranho, a
 * palavra é confirmada intacta.
 */
class MotorDeAutocorrecaoPorPolitica(
    private val lexico: () -> Lexico?,
    /** Instantâneo do dicionário pessoal, em minúsculas. Essas palavras são sempre aceitas como digitadas. */
    private val palavrasPessoais: () -> Set<String> = { emptySet() },
    /**
     * Prefixo de gatilho; um token que comece com ele é um comando, nunca uma palavra. Um
     * provedor, não um valor: o motor é construído uma vez e o usuário pode mudar o prefixo nas
     * Configurações depois.
     */
    private val prefixoDeComando: () -> String = { "/" },
    /**
     * Se a regra de contexto pode rodar (`ele e` -> `ele é`). Um provedor, não um valor, pelo mesmo
     * motivo de [prefixoDeComando]: o motor é construído uma vez e o usuário pode mudar o
     * interruptor nas Configurações depois.
     */
    private val contextoAtivo: () -> Boolean = { true },
    /** Frequência mínima no corpus de uma candidata em `MODERADA`. */
    private val frequenciaMinimaModerada: Int = 100,
    /** Frequência mínima no corpus de uma candidata em `AGRESSIVA`. */
    private val frequenciaMinimaAgressiva: Int = 20,
    /** Uma candidata em distância 2 precisa ser esta quantidade de vezes mais frequente que a segunda colocada. */
    private val margemDistante: Int = 20,
    /** Um erro de toque (`qasa` -> `casa` num teclado QWERTY) só precisa desta margem menor. */
    private val margemDeToque: Int = 4
) : MotorDeAutocorrecao {

    /** Regra de contexto para as palavras que se escrevem de duas formas; não guarda estado. */
    private val ambiguidade = CorretorDeAmbiguidade()

    override fun avaliar(
        palavra: String,
        contextoAntes: CharSequence,
        idioma: Idioma,
        nivel: NivelDeAutocorrecao
    ): DecisaoDeAutocorrecao =
        decidir(palavra, contextoAntes, idioma, nivel, prefixoDeComando(), contextoAtivo())

    /**
     * Sobrecarga de conveniência para chamadores que têm o objeto [Configuracoes] inteiro: respeita
     * `autocorrecaoAtiva`, `nivelDeAutocorrecao`, `correcaoPeloContexto` e `prefixoDeComando` numa
     * única chamada.
     */
    fun avaliar(
        palavra: String,
        contextoAntes: CharSequence,
        idioma: Idioma,
        configuracoes: Configuracoes
    ): DecisaoDeAutocorrecao {
        if (!configuracoes.autocorrecaoAtiva) return DecisaoDeAutocorrecao.NENHUMA
        return decidir(
            palavra,
            contextoAntes,
            idioma,
            configuracoes.nivelDeAutocorrecao,
            configuracoes.prefixoDeComando,
            configuracoes.correcaoPeloContexto
        )
    }

    // ------------------------------------------------------------------ política

    private fun decidir(
        palavra: String,
        contextoAntes: CharSequence,
        idioma: Idioma,
        nivel: NivelDeAutocorrecao,
        prefixo: String,
        contexto: Boolean
    ): DecisaoDeAutocorrecao {
        if (nivel == NivelDeAutocorrecao.DESLIGADA) return DecisaoDeAutocorrecao.NENHUMA
        // TUDO EM MAIÚSCULAS, CamelCase, dígitos, "."/"/"/"@" dentro do token.
        if (RegrasDeTexto.ehPalavraProtegida(palavra)) return DecisaoDeAutocorrecao.NENHUMA
        if (RegrasDeTexto.dentroDeUrlOuEmail(contextoAntes)) return DecisaoDeAutocorrecao.NENHUMA
        if (prefixo.isNotEmpty() && palavra.startsWith(prefixo)) return DecisaoDeAutocorrecao.NENHUMA
        if (FormaDaPalavra.padraoDe(palavra) == PadraoDeCaixa.MISTO) return DecisaoDeAutocorrecao.NENHUMA

        val pessoais = palavrasPessoais()
        if (pessoais.isNotEmpty() && pessoais.contains(palavra.lowercase(Locale.ROOT))) {
            return DecisaoDeAutocorrecao.NENHUMA
        }

        val dicionario = lexico() ?: return DecisaoDeAutocorrecao.NENHUMA
        if (!estaCarregadoComSeguranca(dicionario, idioma)) return DecisaoDeAutocorrecao.NENHUMA

        // A EXCEÇÃO de "palavra conhecida nunca é tocada": palavras que existem nas duas grafias
        // (`e`/`é`, `esta`/`está`). Só o contexto decide essas, e o corretor se abstém a menos que a
        // palavra anterior seja decisiva. Roda antes da guarda de tamanho porque o caso mais
        // importante da regra é uma palavra de uma letra. O interruptor desliga só a metade do
        // contexto: uma grafia que não é palavra continua sendo corrigida com ele desligado.
        ambiguidade.decidir(palavra, contextoAntes, ambiguidadeComSeguranca(dicionario, idioma), nivel, contexto)
            ?.let { return it }

        if (palavra.length < 2) return DecisaoDeAutocorrecao.NENHUMA

        // A SALVAGUARDA: uma palavra que o idioma *principal* conhece é palavra, ponto final.
        if (contemComSeguranca(dicionario, palavra, idioma)) return DecisaoDeAutocorrecao.NENHUMA

        val normalizada = FormaDaPalavra.normalizar(palavra)
        val padrao = FormaDaPalavra.padraoDe(palavra)

        // 1. Acentos: a correção mais barata, mais segura e mais comum ("nao" -> "não").
        //
        // Isto roda *antes* da guarda bilíngue de propósito. O corpus de inglês carrega ruído
        // estrangeiro ("nao", "voce", "porque"), e uma palavra que é erro puro no idioma principal
        // não pode ficar abrigada por esse ruído: se o idioma principal tem a grafia acentuada
        // dessa mesma forma, o acento é a resposta. Uma palavra inglesa real ("house") não tem
        // irmã acentuada em português, então ela ainda chega à guarda bilíngue abaixo.
        candidataComAcento(palavra, normalizada, idioma, dicionario)?.let { acentuada ->
            val substituto = FormaDaPalavra.aplicarEm(acentuada, padrao)
            if (substituto != palavra) {
                return DecisaoDeAutocorrecao(
                    substituto,
                    CONFIANCA_DIACRITICOS,
                    MOTIVO_DIACRITICOS
                )
            }
        }

        // Guarda bilíngue: uma palavra que o *outro* idioma conhece é deixada em paz.
        val outro = if (idioma == Idioma.PT_BR) Idioma.EN else Idioma.PT_BR
        if (estaCarregadoComSeguranca(dicionario, outro) && contemComSeguranca(dicionario, palavra, outro)) {
            return DecisaoDeAutocorrecao.NENHUMA
        }

        // 2. Erros de digitação.
        val candidatas = ColetorDeCandidatas.coletar(
            dicionario,
            palavra,
            normalizada,
            idioma,
            LIMITE_DE_CANDIDATAS,
            2
        )
        candidatas.sortWith(Candidata.ORDEM)
        val distanciaMaxima = if (nivel == NivelDeAutocorrecao.AGRESSIVA) 2 else 1
        val frequenciaMinima = if (nivel == NivelDeAutocorrecao.AGRESSIVA) {
            frequenciaMinimaAgressiva
        } else {
            frequenciaMinimaModerada
        }

        val utilizaveis = ArrayList<Candidata>(candidatas.size)
        for (candidata in candidatas) {
            if (candidata.distancia > distanciaMaxima) continue
            if (candidata.frequencia < frequenciaMinima) continue
            utilizaveis.add(candidata)
        }
        if (utilizaveis.isNotEmpty()) {
            val melhor = utilizaveis[0]
            val aceita = if (melhor.distancia <= 1) {
                true
            } else {
                passaNaMargemDistante(melhor, utilizaveis, normalizada)
            }
            if (aceita) {
                val substituto = FormaDaPalavra.aplicarEm(melhor.texto, padrao)
                if (substituto != palavra) {
                    val ehToque = CalculoDeErros.ehErroDeToque(normalizada, FormaDaPalavra.normalizar(melhor.texto))
                    return when {
                        melhor.distancia <= 1 -> DecisaoDeAutocorrecao(
                            substituto,
                            CONFIANCA_ERRO_1,
                            MOTIVO_ERRO_1
                        )
                        ehToque -> DecisaoDeAutocorrecao(
                            substituto,
                            CONFIANCA_ERRO_2_TOQUE,
                            MOTIVO_ERRO_2
                        )
                        else -> DecisaoDeAutocorrecao(
                            substituto,
                            CONFIANCA_ERRO_2,
                            MOTIVO_ERRO_2
                        )
                    }
                }
            }
        }

        // 3. Abreviações ("hj" -> "hoje", "vc" -> "você"): evidência pura de frequência.
        abreviacao(palavra, normalizada, candidatas, padrao, frequenciaMinima)?.let { return it }

        return DecisaoDeAutocorrecao.NENHUMA
    }

    /**
     * Candidatas em distância 2 precisam de evidência: uma candidata `margemDistante` vezes mais
     * frequente que a alternativa mais próxima vence, e um erro de vizinhança de QWERTY
     * (`qasa` -> `casa`) precisa apenas de `margemDeToque`.
     */
    private fun passaNaMargemDistante(
        melhor: Candidata,
        utilizaveis: List<Candidata>,
        normalizada: String
    ): Boolean {
        val segunda = utilizaveis.getOrNull(1)?.frequencia ?: 0
        if (segunda == 0) return true
        val margem = if (CalculoDeErros.ehErroDeToque(normalizada, FormaDaPalavra.normalizar(melhor.texto))) {
            margemDeToque
        } else {
            margemDistante
        }
        return melhor.frequencia.toLong() >= margem.toLong() * segunda.toLong()
    }

    /**
     * `hj` -> `hoje`, `vc` -> `você`, `pq` -> `porque`.
     *
     * Só candidatas que literalmente contêm as letras digitadas em ordem competem aqui, então este
     * caminho não pode ser "ganho" por uma palavra não relacionada que apenas tenha alta
     * frequência.
     */
    private fun abreviacao(
        palavra: String,
        normalizada: String,
        candidatas: List<Candidata>,
        padrao: PadraoDeCaixa,
        frequenciaMinima: Int
    ): DecisaoDeAutocorrecao? {
        var melhor: Candidata? = null
        var segunda = 0
        for (candidata in candidatas) {
            if (!candidata.abreviacao) continue
            if (candidata.distancia < 2) continue
            if (candidata.frequencia < frequenciaMinima) continue
            val atual = melhor
            when {
                atual == null -> melhor = candidata
                candidata.frequencia > atual.frequencia -> {
                    segunda = maxOf(segunda, atual.frequencia)
                    melhor = candidata
                }
                else -> segunda = maxOf(segunda, candidata.frequencia)
            }
        }
        val vencedora = melhor ?: return null
        if (vencedora.frequencia.toLong() < margemDistante.toLong() * segunda.toLong()) return null
        val substituto = FormaDaPalavra.aplicarEm(vencedora.texto, padrao)
        if (substituto == palavra) return null
        return DecisaoDeAutocorrecao(substituto, CONFIANCA_ABREVIACAO, MOTIVO_FREQUENCIA)
    }

    // ------------------------------------------------------------------ acentos

    /**
     * A grafia acentuada de uma palavra sem acento, quando o léxico a confirma.
     *
     * Duas fontes, nesta ordem: o que o próprio léxico oferece (funciona para qualquer idioma) e
     * [TabelaDeAcentos] (um piso para os erros mais frequentes do português). Nos dois casos a
     * forma acentuada precisa ser uma palavra que o léxico conhece — a tabela nunca consegue
     * inventar uma.
     */
    private fun candidataComAcento(
        palavra: String,
        normalizada: String,
        idioma: Idioma,
        dicionario: Lexico
    ): String? {
        if (FormaDaPalavra.temAcentos(palavra)) return null
        val oferecidas = try {
            dicionario.sugerir(normalizada, idioma, BUSCA_DE_ACENTO)
        } catch (_: Throwable) {
            emptyList()
        }
        for (candidata in oferecidas) {
            val chaveDaCandidata = FormaDaPalavra.normalizar(candidata)
            if (chaveDaCandidata != normalizada || candidata == normalizada) continue
            if (contemComSeguranca(dicionario, candidata, idioma)) return candidata
        }
        if (idioma != Idioma.PT_BR) return null
        val restaurada = TabelaDeAcentos.restaurada(normalizada) ?: return null
        return if (contemComSeguranca(dicionario, restaurada, idioma)) restaurada else null
    }

    // ------------------------------------------------------------------ auxiliares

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

    private fun ambiguidadeComSeguranca(dicionario: Lexico, idioma: Idioma): ModeloDeAmbiguidade? = try {
        dicionario.ambiguidade(idioma)
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val LIMITE_DE_CANDIDATAS = 10
        const val BUSCA_DE_ACENTO = 12

        const val MOTIVO_DIACRITICOS = "diacritics"
        const val MOTIVO_ERRO_1 = "typo-1"
        const val MOTIVO_ERRO_2 = "typo-2"
        const val MOTIVO_FREQUENCIA = "frequency"

        const val CONFIANCA_DIACRITICOS = 0.97
        const val CONFIANCA_ERRO_1 = 0.90
        const val CONFIANCA_ERRO_2 = 0.82
        const val CONFIANCA_ERRO_2_TOQUE = 0.86
        const val CONFIANCA_ABREVIACAO = 0.78
    }
}
