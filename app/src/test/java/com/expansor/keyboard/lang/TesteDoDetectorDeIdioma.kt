package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.DetectorDeIdioma
import com.expansor.keyboard.core.lang.Lexico
import com.expansor.keyboard.core.model.Idioma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O roteador bilingue: uma unica palavra nao pode virar o teclado, uma frase inteira deve. */
class TesteDoDetectorDeIdioma {

    private val lexico: Lexico = DadosDeTesteDeLexico.ptBr

    @Test
    fun `palavras em portugues pontuam positivo e palavras em ingles, negativo`() {
        val detector = DetectorDeIdioma(Idioma.PT_BR, Idioma.EN)
        assertTrue(detector.pontuar("não", null) > 0)
        assertTrue(detector.pontuar("coração", null) > 0)
        assertTrue(detector.pontuar("informação", null) > 0)
        assertTrue(detector.pontuar("the", null) < 0)
        assertTrue(detector.pontuar("keyboard", null) < 0)
        assertTrue(detector.pontuar("programming", null) < 0)
    }

    @Test
    fun `palavras isoladas sao encaminhadas para o seu idioma`() {
        val detector = DetectorDeIdioma(Idioma.PT_BR, Idioma.EN)
        assertEquals(Idioma.PT_BR, detector.detectarPalavra("não", null))
        assertEquals(Idioma.EN, detector.detectarPalavra("the", null))
    }

    @Test
    fun `acertos no dicionario desempatam palavras ambiguas`() {
        val detector = DetectorDeIdioma(Idioma.PT_BR, Idioma.EN)
        // "casa" esta nos dados de teste de portugues e nao nos de ingles.
        assertEquals(Idioma.PT_BR, detector.detectarPalavra("casa", lexico))
    }

    @Test
    fun `a estimativa deslizante precisa de mais de uma palavra`() {
        val detector = DetectorDeIdioma(Idioma.PT_BR, Idioma.EN)
        assertEquals(Idioma.PT_BR, detector.atual)

        detector.observar("the", lexico)
        detector.observar("keyboard", lexico)
        assertEquals(Idioma.EN, detector.atual)

        detector.observar("não", lexico)
        detector.observar("coração", lexico)
        detector.observar("informação", lexico)
        detector.observar("não", lexico)
        detector.observar("coração", lexico)
        assertEquals(Idioma.PT_BR, detector.atual)
    }

    @Test
    fun `numeros e palavras vazias sao ignorados`() {
        val detector = DetectorDeIdioma(Idioma.PT_BR, Idioma.EN)
        detector.observar("12345", lexico)
        detector.observar("", lexico)
        assertEquals(Idioma.PT_BR, detector.atual)
    }

    @Test
    fun `reiniciar volta ao idioma principal`() {
        val detector = DetectorDeIdioma(Idioma.PT_BR, Idioma.EN)
        detector.observar("the", lexico)
        detector.observar("keyboard", lexico)
        assertEquals(Idioma.EN, detector.atual)
        detector.reiniciar()
        assertEquals(Idioma.PT_BR, detector.atual)
    }

    @Test
    fun `funciona tambem com o lexico de ingles`() {
        val detector = DetectorDeIdioma(Idioma.EN, Idioma.PT_BR)
        detector.observar("the", DadosDeTesteDeLexico.en)
        detector.observar("keyboard", DadosDeTesteDeLexico.en)
        assertEquals(Idioma.EN, detector.atual)
    }
}
