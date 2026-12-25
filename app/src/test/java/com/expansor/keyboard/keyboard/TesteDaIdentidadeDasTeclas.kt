package com.expansor.keyboard.keyboard

import com.expansor.keyboard.ime.keyboard.AcaoDaTecla
import com.expansor.keyboard.ime.keyboard.LayoutsDoTeclado
import com.expansor.keyboard.ime.keyboard.ModoDoTeclado
import com.expansor.keyboard.ime.keyboard.TeclaEspecial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A identidade de uma tecla não pode depender do layout em que ela está.
 *
 * `VistaDoTeclado` guarda a tecla do dedo pelo valor de `DefinicaoDeTecla` e a procura de novo no
 * `UP`, porque a grade pode ser reconstruída no meio do gesto. Enquanto as páginas de símbolos
 * desenhavam o `⌫` com peso 1,575 e as letras com 1,58, os dois valores não eram `==`: trocar de
 * página com o dedo ainda na tecla fazia o toque terminar sem apagar nada — em silêncio, sem som e
 * sem vibração, que é exatamente o "o apagar às vezes não clica" relatado.
 *
 * O `⌫` é a tecla que mais importa nessa promessa: é a única que o usuário aperta repetidamente e
 * às cegas.
 */
class TesteDaIdentidadeDasTeclas {

    private fun definicoesDoApagar() = ModoDoTeclado.values()
        .flatMap { modo -> LayoutsDoTeclado.disposicao(modo).flatten().map { modo to it } }
        .filter { (_, tecla) -> tecla.acao == AcaoDaTecla.Especial(TeclaEspecial.BACKSPACE) }

    @Test
    fun `o apagar tem a mesma definicao em todas as disposicoes`() {
        val definicoes = definicoesDoApagar()
        assertTrue("esperava o apagar em pelo menos tres layouts, veio ${definicoes.size}", definicoes.size >= 3)

        val referencia = definicoes.first().second
        for ((modo, tecla) in definicoes) {
            assertEquals("o apagar de $modo difere do de ${definicoes.first().first}", referencia, tecla)
        }
    }

    @Test
    fun `o apagar existe em toda tela que digita texto`() {
        for (modo in listOf(ModoDoTeclado.ALPHA, ModoDoTeclado.SYMBOLS_1, ModoDoTeclado.SYMBOLS_2, ModoDoTeclado.NUMERIC)) {
            assertTrue(
                "$modo não tem tecla de apagar: sem ela o campo fica sem correção",
                definicoesDoApagar().any { it.first == modo }
            )
        }
    }
}
