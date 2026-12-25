package com.expansor.keyboard.core.expansion

import com.expansor.keyboard.core.model.Comando
import java.util.Locale

/**
 * Normaliza e valida gatilhos de comando.
 *
 * Política (previsível e documentada no guia do usuário):
 *  * o prefixo não faz parte do gatilho — digitar `/bomdia` grava `bomdia`;
 *  * espaços no início/fim são removidos, espaços internos são proibidos;
 *  * a correspondência ignora maiúsculas/minúsculas: tudo é gravado em minúsculas;
 *  * o alfabeto aceito é `a-z 0-9 _ -`, de 1 a 32 caracteres, começando por letra ou dígito;
 *  * duplicatas (ignorando maiúsculas/minúsculas) são rejeitadas, para que `/bom` e `/BOM` não
 *    coexistam.
 */
object ValidadorDeGatilhos {

    const val COMPRIMENTO_MAXIMO = 32

    private val PERMITIDOS = Regex("^[a-z0-9_\\-]{1,$COMPRIMENTO_MAXIMO}$")

    sealed interface Resultado {
        data class Valido(val gatilho: String) : Resultado
        data class Invalido(val motivo: Motivo) : Resultado
    }

    enum class Motivo { VAZIO, COM_ESPACOS, CARACTERES_INVALIDOS, LONGO_DEMAIS, DUPLICADO, SOMENTE_PREFIXO }

    /** Converte para minúsculas, remove espaços nas pontas e tira um prefixo à esquerda digitado por engano. */
    fun normalizar(bruto: String, prefixo: String = "/"): String {
        var t = bruto.trim()
        if (prefixo.isNotEmpty() && t.startsWith(prefixo)) t = t.removePrefix(prefixo)
        t = t.trim()
        return t.lowercase(Locale.ROOT)
    }

    /**
     * Valida [bruto] contra os comandos [existentes]. [identificadorIgnorado] permite que um
     * comando em edição mantenha o próprio gatilho.
     */
    fun validar(
        bruto: String,
        existentes: List<Comando>,
        identificadorIgnorado: String? = null,
        prefixo: String = "/"
    ): Resultado {
        val gatilho = normalizar(bruto, prefixo)
        if (gatilho.isEmpty()) return Resultado.Invalido(Motivo.VAZIO)
        if (gatilho.any { it.isWhitespace() }) return Resultado.Invalido(Motivo.COM_ESPACOS)
        if (gatilho.length > COMPRIMENTO_MAXIMO) return Resultado.Invalido(Motivo.LONGO_DEMAIS)
        if (!PERMITIDOS.matches(gatilho)) return Resultado.Invalido(Motivo.CARACTERES_INVALIDOS)
        val conflito = existentes.any { it.identificador != identificadorIgnorado && it.gatilho.lowercase(Locale.ROOT) == gatilho }
        if (conflito) return Resultado.Invalido(Motivo.DUPLICADO)
        return Resultado.Valido(gatilho)
    }

    fun descrever(motivo: Motivo): String = when (motivo) {
        Motivo.VAZIO -> "Informe um comando."
        Motivo.COM_ESPACOS -> "O comando não pode conter espaços."
        Motivo.CARACTERES_INVALIDOS -> "Use apenas letras sem acento, números, _ e -."
        Motivo.LONGO_DEMAIS -> "O comando deve ter no máximo $COMPRIMENTO_MAXIMO caracteres."
        Motivo.DUPLICADO -> "Já existe um comando com esse nome."
        Motivo.SOMENTE_PREFIXO -> "Digite algo depois do prefixo."
    }

    /** Sugere um gatilho livre derivado de [base] (`bomdia`, `bomdia-2`, ...). */
    fun unicoAPartirDe(base: String, existentes: List<Comando>): String {
        val raiz = normalizar(base.ifBlank { "comando" }).ifEmpty { "comando" }
            .let { candidato ->
                if (PERMITIDOS.matches(candidato)) candidato else candidato.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                    .ifEmpty { "comando" }
            }
        val tomados = existentes.mapTo(HashSet()) { it.gatilho.lowercase(Locale.ROOT) }
        if (raiz !in tomados) return raiz
        var n = 2
        while ("$raiz-$n" in tomados) n++
        return "$raiz-$n"
    }
}
