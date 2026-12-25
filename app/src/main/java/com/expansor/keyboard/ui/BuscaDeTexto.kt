package com.expansor.keyboard.ui

import java.text.Normalizer
import java.util.Locale

/**
 * Busca insensível a acentos e a maiúsculas usada pela lista de comandos e pelo dicionário
 * pessoal.
 *
 * "BomDia", "bomdia" e "bomdiá" normalizam todos para `bomdia`, então o usuário não precisa
 * lembrar se um comando foi escrito com acento — gatilhos não podem conter acentos, mas nomes e
 * corpos podem.
 */
object BuscaDeTexto {

    private val DIACRITICOS = Regex("\\p{M}+")

    fun normalizar(texto: String): String =
        Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(DIACRITICOS, "")
            .lowercase(Locale.ROOT)

    /** Verdadeiro quando cada termo de [consulta], separado por espaço, aparece em [texto]. */
    fun corresponde(texto: String, consulta: String): Boolean {
        val agulha = normalizar(consulta).trim()
        if (agulha.isEmpty()) return true
        val textoNormalizado = normalizar(texto)
        return agulha.split(' ').filter { it.isNotEmpty() }.all { textoNormalizado.contains(it) }
    }
}
