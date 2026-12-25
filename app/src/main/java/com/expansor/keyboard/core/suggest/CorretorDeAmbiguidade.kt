package com.expansor.keyboard.core.suggest

import com.expansor.keyboard.core.lang.ModeloDeAmbiguidade
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.text.RegrasDeTexto
import java.util.Locale

/**
 * Correção dependente de contexto: as regras que podem reescrever uma palavra que **o dicionário
 * já aceita**.
 *
 * Toda outra correção de [MotorDeAutocorrecaoPorPolitica] parte de "o usuário digitou algo que não
 * é palavra". Estas partem da situação oposta — `e`/`é`, `esta`/`está`, `pais`/`país` estão todas
 * escritas corretamente — então o dicionário fica calado e dois tipos de evidência assumem, nesta
 * ordem:
 *
 *  1. **a palavra anterior** ([ModeloDeAmbiguidade.Familia.contagensDepoisDe]). `ele está` é escrito
 *     100× mais vezes que `ele esta`, `o país` 48× mais que `o pais`. Exige que esse antecessor
 *     esteja na tabela do modelo, e nunca chuta quando não está;
 *  2. **a frequência da própria grafia**, só para os membros que a curadoria **não** marcou como
 *     palavras de verdade. `familia`, `policia`, `voçê` não são português: estão no dicionário
 *     porque metade do corpus foi digitada sem acento, então uma diferença de 15× contra `família`,
 *     `polícia`, `você` basta mesmo quando a palavra anterior não diz nada.
 *
 * Uma grafia que a curadoria declarou legítima (`esta`, `e`, `pais`) recebe uma barra duas vezes
 * mais alta que uma que não recebeu (`têm`, `nâo`), e quatro freios deixam intactos os casos
 * perigosos — `uma séria dúvida`, `eu e ela`, `esta casa`, `vou à praia`:
 *
 *  * uma grafia protegida nunca perde o acento, porque o corpus relata digitação sem acento, não
 *    gramática;
 *  * o contexto tem de ser mais desequilibrado que a média do corpus em [fatorInformativo], para
 *    que um contexto que apenas repete "esta palavra é mais rara" não decida nada;
 *  * pluralidade não basta (`melhorContagem × 2 > total`);
 *  * e o vencedor precisa de [evidenciaMinima] ocorrências do antecessor.
 */
internal class CorretorDeAmbiguidade(
    /** Razão exigida em `MODERADA` quando a grafia digitada é o membro raro da família. */
    private val razaoModerada: Double = 10.0,
    /** Razão exigida em `AGRESSIVA` na mesma situação. */
    private val razaoAgressiva: Double = 5.0,
    /** Razão exigida quando a grafia digitada tem peso próprio (ver a documentação da classe). */
    private val multiplicadorRigoroso: Double = 2.0,
    /** Vantagem que, sozinha, é decisiva para uma grafia não protegida (`familia` -> `família`). */
    private val razaoDeFrequencia: Double = 15.0,
    /**
     * Quanto mais desequilibrado que a média do corpus um contexto precisa ser antes de poder
     * sobrepor uma grafia que a curadoria declarou legítima.
     */
    private val fatorInformativo: Double = 3.0,
    /** Contagem bruta que o vencedor precisa antes de reescrever uma palavra escrita corretamente. */
    private val evidenciaMinima: Int = 8
) {

    /**
     * A decisão de contexto para [palavra], ou null quando a palavra não é ambígua, quando a
     * evidência é fina demais ou quando a família já prefere o que o usuário digitou.
     *
     * @param contextoAntes texto entre o início do campo e a palavra sendo decidida (a própria
     *   palavra **não** está incluída), limitado por quem chamou
     */
    fun decidir(
        palavra: String,
        contextoAntes: CharSequence,
        modelo: ModeloDeAmbiguidade?,
        nivel: NivelDeAutocorrecao,
        usarContexto: Boolean = true
    ): DecisaoDeAutocorrecao? {
        if (modelo == null || nivel == NivelDeAutocorrecao.DESLIGADA || palavra.isEmpty()) return null

        val minuscula = palavra.lowercase(Locale.ROOT)
        val familia = modelo.familiaDe(minuscula) ?: return null
        val indiceDigitado = familia.indiceDe(minuscula)
        if (indiceDigitado < 0) return null

        if (usarContexto) {
            peloContexto(familia, indiceDigitado, palavra, contextoAntes, nivel)?.let { return it }
        }
        // Continua valendo com a regra de contexto desligada: `familia` não é palavra, é uma
        // entrada de dicionário que só existe porque o corpus digita sem acento.
        return pelaFrequencia(familia, indiceDigitado, palavra)
    }

    /**
     * A outra grafia que o contexto prefere, com uma barra bem mais baixa que [decidir]: isto só
     * monta uma pastilha que o usuário pode tocar, então errar custa um olhar em vez de uma edição
     * silenciosa.
     */
    fun sugerir(
        palavra: String,
        contextoAntes: CharSequence,
        modelo: ModeloDeAmbiguidade?,
        nivel: NivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA
    ): DecisaoDeAutocorrecao? {
        if (modelo == null || palavra.isEmpty()) return null
        val minuscula = palavra.lowercase(Locale.ROOT)
        val familia = modelo.familiaDe(minuscula) ?: return null
        val indiceDigitado = familia.indiceDe(minuscula)
        if (indiceDigitado < 0) return null
        val folgada = peloContexto(familia, indiceDigitado, palavra, contextoAntes, nivel, razaoDaSugestao)
        if (folgada != null) return folgada
        return pelaFrequencia(familia, indiceDigitado, palavra, razaoDaSugestao)
    }

    // ------------------------------------------------------------------ evidência de contexto

    private fun peloContexto(
        familia: ModeloDeAmbiguidade.Familia,
        indiceDigitado: Int,
        palavra: String,
        contextoAntes: CharSequence,
        nivel: NivelDeAutocorrecao,
        multiplicadorDaRazao: Double = 1.0
    ): DecisaoDeAutocorrecao? {
        val antecessor = chaveDoAntecessor(contextoAntes) ?: return null
        val contagens = familia.contagensDepoisDe(antecessor) ?: return null

        var melhorIndice = -1
        var melhorContagem = 0
        var total = 0
        for (i in contagens.indices) {
            val contagem = contagens[i]
            total += contagem
            if (contagem > melhorContagem) {
                melhorContagem = contagem
                melhorIndice = i
            }
        }
        if (melhorIndice < 0 || melhorIndice == indiceDigitado) return null
        if (melhorContagem < evidenciaMinima) return null
        // Uma pluralidade que é só um terço de uma família de quatro membros não decide nada.
        if (melhorContagem * 2 <= total) return null

        // Perder acento nunca é correção de palavra escrita corretamente. O corpus está cheio de
        // digitação sem acento, então ele relata `está a` muito mais que `está à` e `por que` muito
        // mais que `por quê`: essas contagens descrevem como as pessoas digitam, não o que é certo.
        // Tirar o acento de uma palavra dessas "consertaria" texto correto — exatamente a falha que
        // este motor existe para evitar. Uma grafia que a curadoria não declarou (`têm`, `nâo`) não
        // tem essa proteção: essas são erros de verdade, nos dois sentidos.
        if (familia.ehProtegida(indiceDigitado) &&
            FormaDaPalavra.temAcentos(palavra) &&
            !FormaDaPalavra.temAcentos(familia.variantes[melhorIndice])
        ) {
            return null
        }

        val contagemDigitada = contagens[indiceDigitado]
        val base = if (nivel == NivelDeAutocorrecao.AGRESSIVA) razaoAgressiva else razaoModerada
        val razao = razaoExigida(familia, indiceDigitado, base) * multiplicadorDaRazao
        val dominancia = melhorContagem.toDouble() / maxOf(1, contagemDigitada).toDouble()
        if (dominancia < razao) return null

        // O contexto tem de dizer algo que a frequência da palavra já não diga. "lã" é 300× mais
        // rara que "lá" no corpus inteiro e em todo contexto, então esse antecessor não prova nada
        // novo; só um contexto *muito* mais desequilibrado que a média do corpus é evidência de que
        // o usuário quis a outra grafia aqui.
        if (familia.ehProtegida(indiceDigitado)) {
            val baseDaFamilia =
                familia.frequenciaBaseEm(melhorIndice).toDouble() /
                    maxOf(1, familia.frequenciaBaseEm(indiceDigitado)).toDouble()
            if (dominancia < fatorInformativo * baseDaFamilia) return null
        }

        return decisao(familia, melhorIndice, palavra, confianca(melhorContagem, contagemDigitada))
    }

    /**
     * Uma grafia que a curadoria declarou (`esta`, `e`, `pais`) precisa do dobro da evidência de
     * contexto de uma que ela não declarou (`têm`, `nâo`), porque é no segundo grupo que os erros
     * de digitação moram.
     */
    private fun razaoExigida(
        familia: ModeloDeAmbiguidade.Familia,
        indiceDigitado: Int,
        base: Double
    ): Double =
        if (familia.ehProtegida(indiceDigitado)) base * multiplicadorRigoroso else base

    // ------------------------------------------------------------------ evidência de frequência

    /**
     * `familia` -> `família`, `policia` -> `polícia`, `voçê` -> `você`.
     *
     * Só para os membros que a curadoria se recusou a marcar como palavras legítimas (ver
     * `tools/context-families.txt`): uma grafia que nunca aparece certa no corpus não pode ser o que
     * o usuário quis, então a diferença de frequência sozinha decide.
     */
    private fun pelaFrequencia(
        familia: ModeloDeAmbiguidade.Familia,
        indiceDigitado: Int,
        palavra: String,
        multiplicadorDaRazao: Double = 1.0
    ): DecisaoDeAutocorrecao? {
        if (familia.ehProtegida(indiceDigitado)) return null
        val maisFrequente = familia.maisFrequente()
        if (maisFrequente == indiceDigitado) return null
        val vencedora = familia.frequenciaBaseEm(maisFrequente).toDouble()
        val digitada = familia.frequenciaBaseEm(indiceDigitado).toDouble()
        if (vencedora < razaoDeFrequencia * multiplicadorDaRazao * maxOf(1.0, digitada)) return null
        val confianca = (0.80 + 0.15 * (1.0 - digitada / (vencedora + 1.0))).coerceIn(0.80, 0.95)
        return decisao(familia, maisFrequente, palavra, confianca)
    }

    // ------------------------------------------------------------------ auxiliares

    /**
     * A chave sob a qual o modelo guarda as contagens do texto antes da palavra: a palavra
     * anterior, ou [ModeloDeAmbiguidade.INICIO_DE_FRASE] quando a palavra sendo decidida abre uma
     * frase.
     *
     * Aceita as duas convenções de quem chama: texto que termina antes da palavra sendo decidida e
     * texto que já a inclui.
     */
    fun chaveDoAntecessor(contextoAntes: CharSequence): String? {
        val anterior = RegrasDeTexto.palavraAntesDaUltima(contextoAntes)
            ?: return ModeloDeAmbiguidade.INICIO_DE_FRASE
        if (anterior.isEmpty()) return ModeloDeAmbiguidade.INICIO_DE_FRASE
        val inicio = FormaDaPalavra.inicioDaPalavraAnterior(contextoAntes)
        if (inicio > 0 && RegrasDeTexto.deveCapitalizarProxima(contextoAntes.subSequence(0, inicio))) {
            return ModeloDeAmbiguidade.INICIO_DE_FRASE
        }
        return anterior.lowercase(Locale.ROOT)
    }

    private fun decisao(
        familia: ModeloDeAmbiguidade.Familia,
        indice: Int,
        palavra: String,
        confianca: Double
    ): DecisaoDeAutocorrecao? {
        val substituto = FormaDaPalavra.aplicarEm(
            familia.variantes[indice],
            FormaDaPalavra.padraoDe(palavra)
        )
        if (substituto == palavra) return null
        return DecisaoDeAutocorrecao(substituto, confianca, MOTIVO_CONTEXTO)
    }

    private fun confianca(melhorContagem: Int, contagemDigitada: Int): Double {
        // 0,60 quando a variante digitada nunca apareceu nesse contexto, subindo para 0,95 conforme
        // a dominância do vencedor cresce. Nunca 1,0: isto é um palpite estatístico, não um fato.
        val dominancia =
            melhorContagem.toDouble() / (melhorContagem.toDouble() + maxOf(1, contagemDigitada).toDouble())
        return (0.55 + 0.4 * dominancia).coerceIn(0.55, 0.95)
    }

    companion object {
        /** Rótulo de motivo usado pela pastilha de desfazer e pelos testes. */
        const val MOTIVO_CONTEXTO = "context"

        /** Quanto a faixa é mais fácil que a correção silenciosa. */
        private const val razaoDaSugestao = 0.4
    }
}
