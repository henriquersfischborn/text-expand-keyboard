package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.Lexico
import com.expansor.keyboard.core.model.Idioma
import java.util.Locale

/**
 * Portão usado pelas sugestões bilíngues: [palavra] seria uma palavra plausível de [idioma]?
 *
 * Esta é a costura onde um detector de idioma de verdade se encaixa. `core/lang/DetectorDeIdioma`
 * (de responsabilidade do pacote `lang`) pode ser embrulhado em uma linha:
 *
 * ```
 * PortaoDeIdioma { palavra, idioma -> detector.detect(palavra, lexico) == idioma }
 * ```
 *
 * A implementação padrão, [PortaoDeIdiomaDoLexico], é deliberadamente *conservadora*: ela só
 * mistura o outro idioma quando há evidência positiva para ele, porque o modo de falha dos
 * teclados bilíngues é misturar idiomas ao acaso.
 */
fun interface PortaoDeIdioma {
    fun ehPlausivel(palavra: String, idioma: Idioma): Boolean

    companion object {
        /** Nunca mistura. Usado quando nenhum léxico está disponível. */
        val NENHUM: PortaoDeIdioma = PortaoDeIdioma { _, _ -> false }
    }
}

/**
 * [PortaoDeIdioma] heurístico: uma palavra é plausível para um idioma quando é uma palavra
 * conhecida desse idioma, ou quando carrega as marcas de grafia desse idioma e nenhuma do outro.
 */
class PortaoDeIdiomaDoLexico(private val lexico: () -> Lexico?) : PortaoDeIdioma {

    override fun ehPlausivel(palavra: String, idioma: Idioma): Boolean {
        if (palavra.isEmpty()) return false
        val dicionario = lexico()
        if (dicionario != null && dicionario.estaCarregado(idioma) && dicionario.contem(palavra, idioma)) {
            return true
        }
        val normalizada = FormaDaPalavra.normalizar(palavra)
        if (normalizada.length < 2) return false
        val outro = outro(idioma)
        val evidencia = MarcadoresDeIdioma.pontuar(palavra, normalizada, idioma)
        if (evidencia <= 0) return false
        // Rejeita quando a palavra parece mais com o idioma *principal* do que com o candidato.
        return evidencia > MarcadoresDeIdioma.pontuar(palavra, normalizada, outro)
    }

    /** O idioma com que as sugestões bilíngues complementam [idioma]. */
    private fun outro(idioma: Idioma): Idioma =
        if (idioma == Idioma.PT_BR) Idioma.EN else Idioma.PT_BR
}

/**
 * Marcas de grafia dos dois idiomas suportados.
 *
 * Os diacríticos são verificados na palavra crua (normalizar apagaria `ã`, `ç`, `ê`); as marcas de
 * letra e de bigrama são verificadas na forma normalizada, para que `Você` e `voce` pontuem igual.
 */
object MarcadoresDeIdioma {

    private val CARACTERES_PT = "ãõçáâêôàéíóú"
    private val LETRAS_EN = "wky"
    private val BIGRAMAS_PT = arrayOf("nh", "lh", "ão", "õe", "ões", "ção")
    private val BIGRAMAS_EN = arrayOf("th", "wh", "gh", "ck", "sh", "tion", "ing", "kn", "wr", "ght")

    /** Contagem de evidência positiva. 0 significa "sem opinião". */
    fun pontuar(bruta: String, normalizada: String, idioma: Idioma): Int {
        val minusculaCrua = bruta.lowercase(Locale.ROOT)
        return when (idioma) {
            Idioma.PT_BR -> {
                var pontos = 0
                for (c in minusculaCrua) if (CARACTERES_PT.indexOf(c) >= 0) pontos += 2
                for (bigrama in BIGRAMAS_PT) if (normalizada.contains(bigrama) || minusculaCrua.contains(bigrama)) pontos += 2
                pontos
            }
            Idioma.EN -> {
                var pontos = 0
                for (c in normalizada) if (LETRAS_EN.indexOf(c) >= 0) pontos += 2
                for (bigrama in BIGRAMAS_EN) if (normalizada.contains(bigrama)) pontos += 2
                // Uma consoante dobrada que o português não usa ("tt", "ll" dentro da palavra).
                if (normalizada.length > 2) {
                    for (i in 1 until normalizada.length - 1) {
                        if (normalizada[i] == normalizada[i - 1] && normalizada[i] in "tbdlps") pontos += 1
                    }
                }
                pontos
            }
        }
    }
}
