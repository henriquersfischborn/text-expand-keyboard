package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.NivelDeAutocorrecao

/** De onde veio uma entrada da faixa de sugestões; define o estilo e o comportamento ao toque. */
enum class TipoDeSugestao {
    /** Complemento ou correção da palavra que está sendo digitada. */
    PALAVRA_ATUAL,

    /** A palavra exatamente como o usuário digitou (oferecida para que a autocorreção possa ser recusada). */
    PALAVRA_DIGITADA,

    /**
     * Correção para a palavra que já está no campo, imediatamente antes do cursor.
     *
     * Diferente de [PALAVRA_ATUAL], que compõe uma palavra nova, esta substitui texto que o editor
     * considera confirmado: o toque apaga a palavra que o cursor fecha e escreve a correção no
     * lugar dela.
     */
    PALAVRA_ANTERIOR,

    /** Previsão para a próxima palavra. */
    PROXIMA_PALAVRA,

    /** Um gatilho de comando, por exemplo `/bomdia`. */
    COMANDO,

    /** Uma expansão de texto em um toque, por exemplo o comando favorito do usuário. */
    COMANDO_FAVORITO
}

/** Uma única "chip" (pastilha) da faixa de sugestões. */
data class Sugestao(
    val texto: String,
    val tipo: TipoDeSugestao,
    val confianca: Double = 0.0
)

/** Entrada de uma consulta de sugestões. */
data class PedidoDeSugestao(
    /** Texto entre o início do campo e o cursor (limitado pelo chamador a ~200 caracteres). */
    val antes: CharSequence,
    /** A palavra que está sendo digitada no cursor (pode estar vazia). */
    val palavraAtual: String,
    /**
     * A palavra que o cursor acabou de fechar (`casa|`), já confirmada no campo — vazia quando não
     * há uma: palavra em composição, cursor depois de um espaço, no meio de uma palavra ou no
     * início do campo.
     *
     * É o que permite corrigir texto já escrito, e não só o que está sendo digitado.
     */
    val palavraAnterior: String = "",
    val idioma: Idioma,
    val configuracoes: Configuracoes,
    /** Verdadeiro quando o campo é de senha/campo seguro: nenhuma sugestão de espécie alguma. */
    val campoSeguro: Boolean = false,
    val limite: Int = 3
)

/** Resultado de uma consulta ao motor de autocorreção sobre uma palavra já finalizada. */
data class DecisaoDeAutocorrecao(
    val substituto: String?,
    val confianca: Double = 0.0,
    /** Explicação curta usada pela chip "desfazer" e pelos testes. */
    val motivo: String = ""
) {
    val ehCorrecao: Boolean get() = substituto != null

    companion object {
        val NENHUMA = DecisaoDeAutocorrecao(null)
    }
}

/**
 * Política de autocorreção, separada da geração de candidatas.
 *
 * O motor decide se o teclado pode substituir uma palavra silenciosamente. As implementações
 * jamais podem tocar em palavras protegidas (ver
 * [com.expansor.keyboard.core.text.RegrasDeTexto.ehPalavraProtegida]), em URLs, em e-mails ou em
 * gatilhos de comando, e precisam respeitar [NivelDeAutocorrecao].
 */
interface MotorDeAutocorrecao {
    fun avaliar(
        palavra: String,
        contextoAntes: CharSequence,
        idioma: Idioma,
        nivel: NivelDeAutocorrecao
    ): DecisaoDeAutocorrecao
}

/** Produz as chips exibidas acima do teclado. */
interface ProvedorDeSugestoes {
    fun sugerir(pedido: PedidoDeSugestao): List<Sugestao>

    /**
     * Descarta o que estiver em cache porque o mundo mudou: o léxico terminou de carregar ou o
     * dicionário pessoal ganhou (ou perdeu) palavras.
     *
     * Sem isso, uma resposta calculada antes — inclusive uma resposta vazia, com o léxico ainda
     * carregando — continuava valendo para a mesma palavra, e o corretor parecia "desligado às
     * vezes".
     */
    fun invalidar() {}
}
