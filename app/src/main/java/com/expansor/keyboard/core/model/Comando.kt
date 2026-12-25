package com.expansor.keyboard.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Uma expansão de texto definida pelo usuário.
 *
 * [gatilho] é gravado SEM o prefixo do usuário (o prefixo padrão `/` mora nas configurações),
 * sempre em minúsculas e já validado por
 * [com.expansor.keyboard.core.expansion.ValidadorDeGatilhos].
 * Exemplo: digitar `/bomdia` grava `gatilho = "bomdia"`.
 *
 * [corpo] é o texto que substitui o comando. Pode conter marcadores `{{variavel}}` e
 * `{{variavel=padrao}}`; veja [com.expansor.keyboard.core.expansion.InterpretadorDeVariaveis].
 */
@Serializable
data class Comando(
    @SerialName("id") val identificador: String,
    @SerialName("trigger") val gatilho: String,
    @SerialName("name") val nome: String,
    @SerialName("body") val corpo: String,
    @SerialName("description") val descricao: String = "",
    @SerialName("enabled") val ativo: Boolean = true,
    @SerialName("favorite") val favorito: Boolean = false,
    /** Quando verdadeiro, o IME pede confirmação antes de substituir o comando digitado. */
    @SerialName("confirmBeforeExpand") val confirmarAntesDeExpandir: Boolean = true,
    @SerialName("createdAt") val criadoEm: Long = 0L,
    @SerialName("updatedAt") val atualizadoEm: Long = 0L
) {
    val nomeDeExibicao: String get() = nome.ifBlank { gatilho }
}

/** Envelope serializado do arquivo de comandos e dos backups. */
@Serializable
data class ArquivoDeComandos(
    @SerialName("version") val versao: Int = VERSAO_ATUAL,
    @SerialName("commands") val comandos: List<Comando> = emptyList()
) {
    companion object {
        const val VERSAO_ATUAL = 1
    }
}
