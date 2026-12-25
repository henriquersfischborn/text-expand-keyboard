package com.expansor.keyboard.core.text

import java.text.Normalizer
import java.util.Locale

/**
 * Comparação de texto insensível a acentos e a maiúsculas, usada pelas buscas de
 * comandos/área de transferência.
 *
 * "Coração" corresponde a "coracao", "SÃO" corresponde a "sao". Uma única implementação mantém
 * os painéis do teclado e o app de gerenciamento com o mesmo comportamento.
 */
object BuscaDeTexto {

    /** Converte para minúsculas e remove os sinais diacríticos. Barato o bastante para rodar sobre algumas centenas de comandos. */
    fun normalizar(entrada: String): String {
        val decomposto = Normalizer.normalize(entrada, Normalizer.Form.NFD)
        val construtor = StringBuilder(decomposto.length)
        for (c in decomposto) {
            if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) construtor.append(c)
        }
        return construtor.toString().lowercase(Locale.ROOT)
    }

    fun corresponde(agulha: String, vararg textos: String?): Boolean {
        val n = normalizar(agulha)
        if (n.isEmpty()) return true
        for (t in textos) {
            if (t != null && normalizar(t).contains(n)) return true
        }
        return false
    }
}
