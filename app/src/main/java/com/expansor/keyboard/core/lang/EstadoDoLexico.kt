package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Idioma

/**
 * Ciclo de vida da base de conhecimento de palavras, como o IME o vê.
 *
 * O IME só precisa de dois fatos: "já posso pedir sugestões" ([Pronto]) e "o teclado está
 * degradado porque um léxico está inutilizável" ([Falhou]). Todo o resto é diagnóstico.
 */
sealed interface EstadoDoLexico {

    /** Nada foi solicitado ainda. */
    data object Ocioso : EstadoDoLexico

    /** Pelo menos um idioma solicitado está sendo lido dos assets do APK. */
    data class Carregando(val idioma: Idioma) : EstadoDoLexico

    /** Todo idioma solicitado está carregado. [quantidadeDePalavras] é o total entre os idiomas. */
    data class Pronto(val quantidadeDePalavras: Int) : EstadoDoLexico

    /**
     * Um idioma solicitado não pôde ser carregado (asset ausente ou corrompido, falta de memória…).
     * O teclado continua funcionando: sugestões e autocorreção simplesmente ficam indisponíveis
     * para aquele idioma, e [com.expansor.keyboard.core.lang.ProvedorDeLexico.lexico] continua null
     * para ele.
     */
    data class Falhou(val motivo: String) : EstadoDoLexico
}
