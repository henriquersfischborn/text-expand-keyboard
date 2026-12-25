package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.model.Idioma

/**
 * Cache da última consulta da faixa de sugestões.
 *
 * A digitação produz uma consulta diferente a cada tecla, mas o teclado pede mais de uma vez a
 * mesma (palavra, idioma, limite) — depois de mudar o shift, depois de a faixa ser reorganizada,
 * num re-render — e o apagamento caminha de volta por palavras que já calculou. O último espaço é
 * uma comparação simples de campos (nenhuma alocação de chave); o pequeno mapa por trás dele
 * cobre o caso do backspace.
 *
 * Não é seguro para threads: só a thread do IME o consulta.
 */
internal class CacheDeSugestoes(private val capacidade: Int = 8) {

    private data class Chave(
        val palavra: String,
        val idioma: Idioma,
        val limite: Int,
        val bilingue: Boolean,
        /** Chave do antecessor da regra de ambiguidade (ver [CorretorDeAmbiguidade]); "" quando não é usada. */
        val contexto: String
    )

    private var ultimaChave: Chave? = null
    private var ultimoResultado: List<Sugestao> = emptyList()

    private val mapa = object : LinkedHashMap<Chave, List<Sugestao>>(16, 0.75f, true) {
        override fun removeEldestEntry(maisAntiga: MutableMap.MutableEntry<Chave, List<Sugestao>>): Boolean =
            size > capacidade
    }

    fun buscar(
        palavra: String,
        idioma: Idioma,
        limite: Int,
        bilingue: Boolean,
        contexto: String = ""
    ): List<Sugestao>? {
        val anterior = ultimaChave
        if (anterior != null && anterior.palavra == palavra && anterior.idioma == idioma &&
            anterior.limite == limite && anterior.bilingue == bilingue && anterior.contexto == contexto
        ) {
            return ultimoResultado
        }
        val chave = Chave(palavra, idioma, limite, bilingue, contexto)
        val encontrado = mapa[chave] ?: return null
        ultimaChave = chave
        ultimoResultado = encontrado
        return encontrado
    }

    fun guardar(
        palavra: String,
        idioma: Idioma,
        limite: Int,
        bilingue: Boolean,
        resultado: List<Sugestao>,
        contexto: String = ""
    ) {
        val chave = Chave(palavra, idioma, limite, bilingue, contexto)
        ultimaChave = chave
        ultimoResultado = resultado
        mapa[chave] = resultado
    }

    /**
     * Descarta tudo; chame quando o léxico termina de carregar ou as palavras pessoais mudam.
     */
    fun limpar() {
        ultimaChave = null
        ultimoResultado = emptyList()
        mapa.clear()
    }
}
