package com.expansor.keyboard.core.lang

import com.expansor.keyboard.core.model.Idioma
import java.util.Locale

/** O asset não é um léxico de jeito nenhum (arquivo errado, download truncado, lixo binário…). */
class ExcecaoDeFormatoDeLexico(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/**
 * Transforma os assets de texto produzidos por `tools/build-lexicon.ps1` num [LexicoDeDicionario].
 *
 * Formato (UTF-8, LF):
 *
 * ```
 * pt_br.txt         que<TAB>15044152
 *                   não<TAB>12169729
 *                   …                                  (frequência DESC)
 * pt_br_bigrams.txt que você<TAB>10568
 *                   eu não<TAB>10435                    (frequência DESC)
 * ```
 *
 * O interpretador é deliberadamente tolerante, porque ele roda sobre o que estiver dentro do APK e
 * nunca pode derrubar o teclado: linhas em branco e comentários com `#` são ignorados, entradas
 * desconhecidas ou malformadas são descartadas uma a uma, e o carregamento inteiro só falha quando
 * o arquivo não produz *nenhuma* palavra utilizável (que é a cara de um asset corrompido ou
 * ausente).
 */
object CarregadorDeLexico {

    /** Teto de segurança: um asset com mais palavras que isto é tratado como corrompido. */
    const val MAXIMO_DE_PALAVRAS = 200_000

    /** Teto de segurança para o asset de bigramas. */
    const val MAXIMO_DE_BIGRAMAS = 500_000

    /** Teto de segurança para o asset de contexto das palavras ambíguas (~64 KB em disco, 10× de folga). */
    const val MAXIMO_DE_LINHAS_DE_CONTEXTO = 200_000

    /** As frequências são limitadas para que um arquivo corrompido não estoure a aritmética do ranking. */
    const val FREQUENCIA_MAXIMA = 1_000_000_000

    /** Mesma regra do script de build: letras (com diacríticos) unidas por `'`/`-` internos. */
    private val PADRAO_DE_PALAVRA = Regex("^[\\p{L}\\p{M}]+(?:['\\-][\\p{L}\\p{M}]+)*$")

    /**
     * Constrói o léxico de [idioma] a partir das linhas dos seus dois assets.
     *
     * @param linhasDePalavras linhas de `pt_br.txt` / `en.txt`
     * @param linhasDeBigramas linhas de `pt_br_bigrams.txt` / `en_bigrams.txt`, ou null
     * @param linhasDeContexto linhas de `pt_br_context.txt`, ou null quando o idioma não tem
     *   modelo de palavras ambíguas
     * @throws ExcecaoDeFormatoDeLexico quando nenhuma palavra pôde ser lida
     */
    fun construir(
        idioma: Idioma,
        linhasDePalavras: Sequence<String>,
        linhasDeBigramas: Sequence<String>? = null,
        linhasDeContexto: Sequence<String>? = null
    ): LexicoDeDicionario {
        val construtor = ArvoreDePalavras.Construtor(MAXIMO_DE_PALAVRAS / 8)
        var aceitas = 0

        for (linha in linhasDePalavras) {
            if (aceitas >= MAXIMO_DE_PALAVRAS) break
            val entrada = dividirEntrada(linha) ?: continue
            val palavra = normalizarPalavra(entrada.first) ?: continue
            if (construtor.contemPalavra(palavra)) continue
            construtor.adicionar(palavra, interpretarFrequencia(entrada.second))
            aceitas++
        }
        if (aceitas == 0) {
            throw ExcecaoDeFormatoDeLexico("No usable word in the ${idioma.etiqueta} lexicon asset")
        }

        val arvore = construtor.construir()
        val bigramas = if (linhasDeBigramas == null) {
            ModeloDeBigramas.vazio()
        } else {
            construirBigramas(arvore, linhasDeBigramas)
        }
        val ambiguidades = if (linhasDeContexto == null) {
            ModeloDeAmbiguidade.vazio()
        } else {
            construirAmbiguidades(arvore, linhasDeContexto)
        }
        return LexicoDeDicionario(idioma, arvore, bigramas, ambiguidades)
    }

    /** Constrói um léxico a partir de pares palavra/frequência em memória (testes, fixtures). */
    fun construirAPartirDePares(
        idioma: Idioma,
        palavras: Sequence<Pair<String, Int>>,
        bigramas: Sequence<Triple<String, String, Int>> = emptySequence()
    ): LexicoDeDicionario {
        val textoDePalavras = palavras.map { (palavra, frequencia) -> "$palavra\t$frequencia" }
        val textoDeBigramas = bigramas.map { (anterior, seguinte, contagem) -> "$anterior $seguinte\t$contagem" }
        return construir(idioma, textoDePalavras, textoDeBigramas)
    }

    /**
     * A palavra de uma linha `palavra<TAB>frequência`, normalizada e validada, ou null quando a
     * linha precisa ser descartada. Exposta para testes e para diagnóstico.
     */
    fun interpretarPalavra(linha: String): String? = dividirEntrada(linha)?.let { normalizarPalavra(it.first) }

    /** Apara, converte para minúsculas e valida uma palavra bruta. Null quando não é uma palavra utilizável. */
    fun normalizarPalavra(bruta: String): String? {
        var palavra = bruta.trim()
        if (palavra.isEmpty() || palavra.length > ArvoreDePalavras.COMPRIMENTO_MAXIMO_DE_PALAVRA) return null
        if (palavra.any { it.isUpperCase() }) palavra = palavra.lowercase(Locale.ROOT)
        if (palavra.length > ArvoreDePalavras.COMPRIMENTO_MAXIMO_DE_PALAVRA) return null
        if (!PADRAO_DE_PALAVRA.matches(palavra)) return null
        return palavra
    }

    private fun interpretarFrequencia(bruta: String): Int {
        val numero = bruta.trim().toLongOrNull() ?: return 0
        return when {
            numero < 0 -> 0
            numero > FREQUENCIA_MAXIMA -> FREQUENCIA_MAXIMA
            else -> numero.toInt()
        }
    }

    /** Divide `a<TAB>b`, recorrendo ao último espaço quando o arquivo perdeu as tabulações. */
    private fun dividirEntrada(linha: String): Pair<String, String>? {
        val aparada = linha.trim()
        if (aparada.isEmpty() || aparada[0] == '#') return null
        val tabulacao = aparada.lastIndexOf('\t')
        if (tabulacao > 0 && tabulacao < aparada.length - 1) {
            return aparada.substring(0, tabulacao) to aparada.substring(tabulacao + 1)
        }
        val espaco = aparada.lastIndexOf(' ')
        if (espaco > 0 && espaco < aparada.length - 1) {
            return aparada.substring(0, espaco) to aparada.substring(espaco + 1)
        }
        return null
    }

    private fun construirBigramas(arvore: ArvoreDePalavras, linhas: Sequence<String>): ModeloDeBigramas {
        val pares = ArrayList<ModeloDeBigramas.Par>(64)
        for (linha in linhas) {
            if (pares.size >= MAXIMO_DE_BIGRAMAS) break
            val aparada = linha.trim()
            if (aparada.isEmpty() || aparada[0] == '#') continue
            val tabulacao = aparada.lastIndexOf('\t')
            val partes = if (tabulacao > 0) {
                aparada.substring(0, tabulacao) to aparada.substring(tabulacao + 1)
            } else {
                val espaco = aparada.lastIndexOf(' ')
                if (espaco <= 0) continue
                aparada.substring(0, espaco) to aparada.substring(espaco + 1)
            }
            val par = partes.first
            val contagem = partes.second.trim().toIntOrNull() ?: 0
            if (contagem <= 0) continue
            val espaco = par.indexOf(' ')
            if (espaco <= 0 || espaco >= par.length - 1) continue
            val anterior = arvore.indiceDe(par.substring(0, espaco).lowercase(Locale.ROOT))
            val seguinte = arvore.indiceDe(par.substring(espaco + 1).lowercase(Locale.ROOT))
            if (anterior < 0 || seguinte < 0) continue
            pares.add(ModeloDeBigramas.Par(anterior, seguinte, contagem))
        }
        return ModeloDeBigramas.construir(arvore.contagemDePalavras, pares)
    }

    /**
     * As famílias de palavras ambíguas (`pt_br_context.txt`), filtradas pelo dicionário.
     *
     * O filtro não é cosmético: o modelo de contexto é o único caminho do motor que pode substituir
     * uma palavra que o dicionário já aceita, então todo membro de uma família precisa ser uma
     * palavra que **este** léxico tem. Uma família que perde um membro no filtro é descartada
     * inteira por [ModeloDeAmbiguidade.interpretar].
     */
    private fun construirAmbiguidades(arvore: ArvoreDePalavras, linhas: Sequence<String>): ModeloDeAmbiguidade {
        val mantidas = linhas.take(MAXIMO_DE_LINHAS_DE_CONTEXTO)
        return ModeloDeAmbiguidade.interpretar(mantidas) { variante ->
            val indice = arvore.indiceDe(variante)
            if (indice < 0) -1 else arvore.frequenciaEm(indice)
        }
    }
}
