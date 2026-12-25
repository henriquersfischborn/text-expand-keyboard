package com.expansor.keyboard.lang

import com.expansor.keyboard.core.lang.CarregadorDeLexico
import com.expansor.keyboard.core.lang.LexicoDeDicionario
import com.expansor.keyboard.core.model.Idioma
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * Medicoes reais, feitas com [System.nanoTime] na maquina de build.
 *
 * Os numeros sao impressos, nao asseridos (exceto por um teto de latencia muito generoso), para que
 * `docs/research/D-LEX-notes.md` registre o que de fato aconteceu em vez de uma estimativa. Quando
 * os assets gerados nao estao acessiveis a partir do diretorio de trabalho do teste, a medicao cai
 * para um vocabulario sintetico deterministico, para que o teste ainda diga algo no CI.
 */
class TesteDeDesempenhoDoLexico {

    @Test
    fun `mede carga, memoria, latencia das sugestoes e vazao da consulta`() {
        val assets = localizarAssets()
        System.gc()
        Thread.sleep(150)
        val heapAntes = heapUsadoEmBytes()

        val inicioDaCarga = System.nanoTime()
        val par = if (assets != null) {
            println("[medicao-lex] fonte: assets reais em ${assets.absolutePath}")
            carregarReais(assets)
        } else {
            println("[medicao-lex] fonte: vocabulario sintetico (assets nao visiveis a partir de ${File(".").absolutePath})")
            carregarSintetico()
        }
        val millisDeCarga = (System.nanoTime() - inicioDaCarga) / 1_000_000
        val pt = par.first
        val en = par.second

        System.gc()
        Thread.sleep(150)
        val heapDepois = heapUsadoEmBytes()

        println("[medicao-lex] carga a frio pt+en: $millisDeCarga ms")
        println(
            "[medicao-lex] palavras: pt=${pt.contagemDePalavras()} en=${en.contagemDePalavras()}, " +
                "nos: pt=${pt.quantidadeDeNos} en=${en.quantidadeDeNos}"
        )
        println("[medicao-lex] bigramas: pt=${pt.quantidadeDeBigramas} en=${en.quantidadeDeBigramas}")
        println("[medicao-lex] delta de heap depois do GC: ${formatarMegabytes(heapDepois - heapAntes)}")
        println("[medicao-lex] estimativa estrutural: ${formatarMegabytes(estimarBytes(pt, en))}")
        assertTrue(
            "esperava um vocabulario real, veio ${pt.contagemDePalavras() + en.contagemDePalavras()} palavras",
            pt.contagemDePalavras() > 10_000
        )

        // ---- latencia das sugestoes em 2000 consultas realistas ----
        val consultas = montarConsultas(pt, 2000)
        // Aquece o JIT ate um estado estavel: 3000 chamadas bastam para o C2 compilar o laco de busca.
        repeat(3000) { indice -> pt.sugerir(consultas[indice % consultas.size], Idioma.PT_BR, 8) }

        val mediaRealista = medirSugerir(pt, consultas, 3)
        val mediaLarga = medirSugerir(pt, consultas, 8)

        // ---- vazao da consulta ----
        val consultasDePresenca = montarConsultas(pt, 2000)
        val inicioDaPresenca = System.nanoTime()
        var acertos = 0
        repeat(100) {
            for (palavra in consultasDePresenca) if (pt.contem(palavra, Idioma.PT_BR)) acertos++
        }
        val nanosDePresenca = System.nanoTime() - inicioDaPresenca
        val consultasFeitas = consultasDePresenca.size * 100
        println(
            "[medicao-lex] contem: $consultasFeitas consultas em ${nanosDePresenca / 1_000_000} ms = " +
                "${consultasFeitas * 1_000_000_000L / nanosDePresenca} consultas/s ($acertos acertos)"
        )

        // ---- latencia de preverProxima (modelo de bigramas) ----
        val inicioDaPrevisao = System.nanoTime()
        var previstas = 0
        repeat(20) {
            for (palavra in consultasDePresenca) if (pt.preverProxima(palavra, Idioma.PT_BR, 3).isNotEmpty()) previstas++
        }
        val nanosDePrevisao = System.nanoTime() - inicioDaPrevisao
        val previsoes = consultasDePresenca.size * 20
        println(
            "[medicao-lex] preverProxima: $previsoes chamadas em ${nanosDePrevisao / 1_000_000} ms = " +
                "${arredondar2(nanosDePrevisao / 1000.0 / previsoes)} us/chamada, $previstas nao vazias"
        )

        assertTrue(
            "sugerir teve media de ${arredondar2(mediaRealista)} us, esperava bem abaixo de 20 ms",
            mediaRealista < 20_000.0 && mediaLarga < 20_000.0
        )

        // ---- latencia da completude de prefixo (roda a cada tecla, como `sugerir`) ----
        // Prefixos curtos são o pior caso: o subtree de duas letras é o maior de todos.
        val prefixos = consultasDePresenca.map { it.take(minOf(4, it.length)) }.distinct()
        repeat(2000) { indice -> pt.completar(prefixos[indice % prefixos.size], Idioma.PT_BR, 6) }
        var totalCompletar = 0L
        var piorCompletar = 0L
        var completudesVazias = 0
        for (prefixo in prefixos) {
            val inicio = System.nanoTime()
            val completude = pt.completar(prefixo, Idioma.PT_BR, 6)
            val decorrido = System.nanoTime() - inicio
            totalCompletar += decorrido
            if (decorrido > piorCompletar) piorCompletar = decorrido
            if (completude.isEmpty()) completudesVazias++
        }
        val mediaCompletar = totalCompletar / 1000.0 / prefixos.size
        println(
            "[medicao-lex] completar: ${prefixos.size} prefixos, media ${arredondar2(mediaCompletar)} us, " +
                "pior ${arredondar2(piorCompletar / 1000.0)} us, $completudesVazias vazios"
        )
        assertTrue(
            "completar teve media de ${arredondar2(mediaCompletar)} us, esperava bem abaixo de 5 ms",
            mediaCompletar < 5_000.0
        )
    }

    // ---- auxiliares --------------------------------------------------------------------------

    /** Cronometra [lexico].sugerir sobre [consultas] e devolve a media em microssegundos. */
    private fun medirSugerir(lexico: LexicoDeDicionario, consultas: List<String>, limite: Int): Double {
        var total = 0L
        var pior = 0L
        var comResultado = 0
        for (consulta in consultas) {
            val inicio = System.nanoTime()
            val resultado = lexico.sugerir(consulta, Idioma.PT_BR, limite)
            val decorrido = System.nanoTime() - inicio
            total += decorrido
            if (decorrido > pior) pior = decorrido
            if (resultado.isNotEmpty()) comResultado++
        }
        val media = total / 1000.0 / consultas.size
        println(
            "[medicao-lex] sugerir(limite=$limite): ${consultas.size} consultas, media ${arredondar2(media)} us, " +
                "pior ${arredondar2(pior / 1000.0)} us, ${comResultado * 100 / consultas.size}% nao vazias"
        )
        return media
    }

    /** Os assets gerados, se o teste consegue ve-los a partir do seu diretorio de trabalho. */
    private fun localizarAssets(): File? {
        val diretorioDeTrabalho = File(System.getProperty("user.dir"))
        val raizes = listOfNotNull(diretorioDeTrabalho, diretorioDeTrabalho.parentFile)
        for (raiz in raizes) {
            val direto = File(raiz, "src/main/assets/lexicon")
            if (File(direto, "pt_br.txt").isFile && File(direto, "en.txt").isFile) return direto
            val aninhado = File(raiz, "app/src/main/assets/lexicon")
            if (File(aninhado, "pt_br.txt").isFile && File(aninhado, "en.txt").isFile) return aninhado
        }
        return null
    }

    private fun carregarReais(diretorio: File): Pair<LexicoDeDicionario, LexicoDeDicionario> {
        // O asset de contexto entra na conta: é o que o teclado carrega de verdade, e a memória
        // dele é a diferença entre uma medição e a realidade do aparelho.
        val pt = CarregadorDeLexico.construir(
            Idioma.PT_BR,
            File(diretorio, "pt_br.txt").readLines().asSequence(),
            File(diretorio, "pt_br_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence(),
            File(diretorio, "pt_br_context.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )
        val en = CarregadorDeLexico.construir(
            Idioma.EN,
            File(diretorio, "en.txt").readLines().asSequence(),
            File(diretorio, "en_bigrams.txt").takeIf { it.isFile }?.readLines()?.asSequence()
        )
        return pt to en
    }

    private fun carregarSintetico(): Pair<LexicoDeDicionario, LexicoDeDicionario> {
        val aleatorio = Random(20_260_101L)
        fun linhas(): Sequence<String> = sequence {
            val vistos = HashSet<String>()
            var frequencia = 9_000_000
            while (vistos.size < 46_000) {
                val comprimento = 4 + aleatorio.nextInt(9)
                val palavra = buildString { repeat(comprimento) { append('a' + aleatorio.nextInt(26)) } }
                if (!vistos.add(palavra)) continue
                yield("$palavra\t$frequencia")
                frequencia = (frequencia * 98) / 100
                if (frequencia < 100) frequencia = 100
            }
        }
        return CarregadorDeLexico.construir(Idioma.PT_BR, linhas()) to CarregadorDeLexico.construir(Idioma.EN, linhas())
    }

    /**
     * Consultas que parecem digitacao real: uma palavra do dicionario com exatamente um erro
     * (substituicao, insercao, remocao ou transposicao), que e o caso realista mais dificil para a
     * busca porque cai bem na borda do orcamento.
     */
    private fun montarConsultas(lexico: LexicoDeDicionario, quantidade: Int): List<String> {
        val aleatorio = Random(42)
        val resultado = ArrayList<String>(quantidade)
        var tentativas = 0
        while (resultado.size < quantidade && tentativas < quantidade * 50) {
            tentativas++
            val indice = aleatorio.nextInt(lexico.contagemDePalavras())
            val palavra = lexico.palavraEm(indice)
            if (palavra.length < 3) continue
            val tipo = aleatorio.nextInt(4)
            val posicao = aleatorio.nextInt(palavra.length)
            val erro = when (tipo) {
                0 -> palavra.substring(0, posicao) + ('a' + aleatorio.nextInt(26)) + palavra.substring(posicao + 1)
                1 -> palavra.substring(0, posicao) + ('a' + aleatorio.nextInt(26)) + palavra.substring(posicao)
                2 -> palavra.removeRange(posicao, posicao + 1)
                else -> {
                    if (posicao == palavra.length - 1) continue
                    palavra.substring(0, posicao) + palavra[posicao + 1] + palavra[posicao] + palavra.substring(posicao + 2)
                }
            }
            if (erro.isNotEmpty()) resultado.add(erro)
        }
        while (resultado.size < quantidade) resultado.add("zzzz")
        return resultado
    }

    private fun heapUsadoEmBytes(): Long {
        val runtime = Runtime.getRuntime()
        return runtime.totalMemory() - runtime.freeMemory()
    }

    /**
     * O que a estrutura custa por construcao: caracteres (2 bytes cada), os arrays de indice por
     * palavra (deslocamento + comprimento + frequencia = 12 bytes), um no da arvore por prefixo
     * distinto (caractere + primeiro filho + proximo irmao + indice da palavra = 14 bytes) e 8 bytes
     * por bigrama.
     */
    private fun estimarBytes(pt: LexicoDeDicionario, en: LexicoDeDicionario): Long {
        var bytes = 0L
        for (lexico in listOf(pt, en)) {
            var caracteres = 0L
            for (indice in 0 until lexico.contagemDePalavras()) {
                caracteres += lexico.palavraEm(indice).length
            }
            bytes += caracteres * 2 + lexico.contagemDePalavras() * 12L +
                lexico.quantidadeDeNos * 14L + lexico.quantidadeDeBigramas * 8L
        }
        return bytes
    }

    private fun formatarMegabytes(bytes: Long): String = "${arredondar2(bytes / 1_048_576.0)} MB"

    private fun arredondar2(valor: Double): Double = Math.round(valor * 100.0) / 100.0
}
