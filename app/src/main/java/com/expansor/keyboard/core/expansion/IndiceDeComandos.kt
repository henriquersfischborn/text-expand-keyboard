package com.expansor.keyboard.core.expansion

import com.expansor.keyboard.core.model.Comando
import java.util.Locale

/**
 * Detecta o token de comando que o usuário está digitando e o resolve contra a lista de comandos.
 *
 * Regras de detecção:
 *  * o token precisa começar com o prefixo configurado (padrão `/`);
 *  * o caractere antes do prefixo precisa ser um limite (início do campo, espaço em branco, ou um
 *    de `(`, `[`, `{`, `"`, `'`, `-`, `:` seguido de espaço) — assim `https://x/bomdia` e
 *    `and/or` nunca são tratados como comandos;
 *  * o corpo do token só pode conter `a-z 0-9 _ -`;
 *  * a correspondência ignora maiúsculas/minúsculas.
 *
 * Política de ambiguidade: um comando mais curto (`/bom`) nunca bloqueia um mais longo
 * (`/bomdia`). O detector devolve todas as correspondências por prefixo e marca à parte a
 * correspondência exata; o IME só expande quando há correspondência exata e completa.
 */
object DetectorDeTokenDeComando {

    data class TokenDeComando(
        /** Texto sem o prefixo, com a caixa original. */
        val gatilho: String,
        /** Índice, no texto inspecionado, onde o prefixo começa. */
        val indiceDeInicio: Int
    ) {
        /** Comprimento da cadeia `/comando` inteira. */
        val comprimentoTotal: Int get() = gatilho.length + 1
    }

    private val CARACTERES_DO_TOKEN = Regex("[\\p{L}0-9_-]+$")

    /**
     * Extrai o token de comando que termina no cursor de [textoAntesDoCursor].
     * Retorna null quando o cursor não está dentro de um comando plausível.
     */
    fun detectar(textoAntesDoCursor: CharSequence, prefixo: String): TokenDeComando? {
        if (prefixo.isEmpty()) return null
        if (textoAntesDoCursor.length < prefixo.length + 1) return null
        val fim = textoAntesDoCursor.length
        // Encontra o início da sequência final de caracteres permitidos.
        var inicio = fim
        while (inicio > 0 && ehCaractereDeGatilho(textoAntesDoCursor[inicio - 1])) inicio--
        if (inicio == fim) return null
        val inicioDoPrefixo = inicio - prefixo.length
        if (inicioDoPrefixo < 0) return null
        if (!textoAntesDoCursor.startsWith(prefixo, inicioDoPrefixo)) {
            // O usuário pode ter digitado o prefixo colado a uma palavra ("x/bomdia"),
            // que é um caminho de URL, não um comando.
            return null
        }
        if (inicioDoPrefixo > 0) {
            val anterior = textoAntesDoCursor[inicioDoPrefixo - 1]
            if (!ehLimite(anterior)) return null
        }
        val gatilho = textoAntesDoCursor.subSequence(inicio, fim).toString()
        if (gatilho.isEmpty()) return null
        return TokenDeComando(gatilho, inicioDoPrefixo)
    }

    /**
     * Caracteres que um gatilho pode conter: exatamente o conjunto que `ValidadorDeGatilhos`
     * aceita, para que um token que nunca poderá casar com um comando (`/não`) nunca seja
     * tratado como comando enquanto está sendo digitado.
     */
    private fun ehCaractereDeGatilho(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-'

    private fun ehLimite(c: Char): Boolean =
        c.isWhitespace() || c == '(' || c == '[' || c == '{' || c == '"' || c == '\''

    /**
     * Dado o texto bruto digitado, devolve o gatilho completamente digitado (`/bomdia` -> `bomdia`)
     * ou null quando os caracteres digitados não podem ser um gatilho (por exemplo, contêm acento).
     */
    fun gatilhoDigitado(textoAntesDoCursor: CharSequence, prefixo: String): String? =
        detectar(textoAntesDoCursor, prefixo)
            ?.gatilho
            ?.lowercase(Locale.ROOT)
            ?.takeIf { t -> t.isNotEmpty() && t.all { ehCaractereDeGatilho(it) } }
}

/**
 * Índice sobre os comandos do usuário, reconstruído apenas quando a lista de comandos ou o
 * prefixo muda. As consultas são O(1) para a correspondência exata e O(k) para as sugestões por
 * prefixo.
 */
class IndiceDeComandos(
    comandos: List<Comando>,
    prefixo: String
) {
    private val porGatilho: Map<String, Comando>
    private val ordenados: List<Comando>
    val prefixo: String = prefixo

    init {
        val ativos = comandos.filter { it.ativo }
        porGatilho = ativos.associateBy { it.gatilho.lowercase(Locale.ROOT) }
        // Gatilhos mais longos primeiro, para que a correspondência por prefixo seja estável e a
        // lista seja determinística.
        ordenados = ativos.sortedWith(
            compareByDescending<Comando> { it.favorito }
                .thenByDescending { it.gatilho.length }
                .thenBy { it.gatilho }
        )
    }

    val tamanho: Int get() = porGatilho.size

    fun exato(gatilhoDigitado: String): Comando? =
        porGatilho[gatilhoDigitado.lowercase(Locale.ROOT)]

    /** Comandos cujo gatilho começa com [gatilhoDigitado], do melhor para o pior. */
    fun correspondenciasDePrefixo(gatilhoDigitado: String, limite: Int = 6): List<Comando> {
        if (gatilhoDigitado.isEmpty()) return emptyList()
        val agulha = gatilhoDigitado.lowercase(Locale.ROOT)
        val saida = ArrayList<Comando>(limite)
        for (c in ordenados) {
            if (c.gatilho.startsWith(agulha)) {
                saida.add(c)
                if (saida.size >= limite) break
            }
        }
        return saida
    }

    /**
     * Se o token digitado é um prefixo estrito de algum comando mais longo — usado para evitar
     * expandir ou autocorrigir enquanto o usuário ainda está digitando um comando maior.
     */
    fun ehPrefixoDeMaior(gatilhoDigitado: String): Boolean {
        val agulha = gatilhoDigitado.lowercase(Locale.ROOT)
        if (agulha.isEmpty()) return false
        return ordenados.any { it.gatilho.length > agulha.length && it.gatilho.startsWith(agulha) }
    }
}
