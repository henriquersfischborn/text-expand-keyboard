package com.expansor.keyboard.core.text

/**
 * Classificação de caracteres e heurísticas de contexto compartilhadas pelo motor de digitação,
 * pelo motor de sugestões e pelo motor de comandos.
 *
 * Tudo aqui são funções puras sobre o texto ao redor do cursor: nenhum tipo Android, para que as
 * regras possam ser testadas exaustivamente na JVM.
 */
object RegrasDeTexto {

    /** Verdadeiro para letras/dígitos (de qualquer alfabeto) — os caracteres que pertencem a uma "palavra". */
    fun ehCaractereDePalavra(c: Char): Boolean = c.isLetterOrDigit()

    /** Caracteres que podem aparecer dentro de uma palavra que estamos compondo (mantém `d'água` junto). */
    fun ehCaractereInternoDePalavra(c: Char): Boolean =
        c.isLetterOrDigit() || c == '\'' || c == '\u2019' || c == '-'

    /** A sequência de caracteres de palavra que termina no cursor. Vazia quando o cursor vem depois de um espaço. */
    fun palavraAntes(antes: CharSequence): String {
        var i = antes.length
        // Pula os caracteres que não podem pertencer à palavra sendo digitada.
        while (i > 0 && !ehCaractereDePalavra(antes[i - 1])) break
        val fim = i
        while (i > 0 && (ehCaractereDePalavra(antes[i - 1]) || (antes[i - 1] == '\'' && i - 2 >= 0 && ehCaractereDePalavra(antes[i - 2])))) i--
        return antes.subSequence(i, fim).toString()
    }

    /** A palavra que precede imediatamente a palavra sendo digitada (usada na previsão de bigramas). */
    fun palavraAntesDaUltima(antes: CharSequence): String? {
        var i = antes.length
        while (i > 0 && ehCaractereDePalavra(antes[i - 1])) i--
        // agora i aponta para o primeiro caractere depois da palavra anterior; pula os separadores
        val primeiroPulo = i
        while (i > 0 && !ehCaractereDePalavra(antes[i - 1])) i--
        if (i == 0 && primeiroPulo == antes.length) return null
        val fim = i
        while (i > 0 && ehCaractereDePalavra(antes[i - 1])) i--
        if (fim == i) return null
        return antes.subSequence(i, fim).toString()
    }

    /**
     * Verdadeiro quando o texto antes do cursor está dentro de uma URL, de um endereço de
     * e-mail ou de um caminho. Usado para desligar a autocorreção e a expansão de comandos ali.
     */
    fun dentroDeUrlOuEmail(antes: CharSequence, janelaDeBusca: Int = 40): Boolean {
        val de = (antes.length - janelaDeBusca).coerceAtLeast(0)
        val trecho = antes.subSequence(de, antes.length)
        if (trecho.contains("://")) return true
        if (trecho.contains('@') && !trecho.contains(' ')) return true
        // "www." ou um termo com pontos, como "site.com.br", sem espaço depois dele
        if (Regex("""\b[\p{L}0-9-]+(\.[\p{L}0-9-]{2,})+$""").containsMatchIn(trecho)) return true
        return false
    }

    /**
     * Verdadeiro quando [p], digitado logo depois de [antes], continua a sintaxe de um endereço
     * ou número em vez de encerrar uma frase — portanto a pontuação inteligente não deve
     * acrescentar um espaço depois dele.
     *
     * É isto que impede `ana.silva`, `3.14`, `www.site`, `12:30` e `http://` de virarem
     * `ana. silva`, `3. 14`, `www. site`… em um campo de texto simples, onde o editor não nos
     * informa que o campo é de e-mail/URL.
     */
    fun pontuacaoContinuaSintaxe(antes: CharSequence, p: Char): Boolean {
        var i = antes.length
        while (i > 0 && !antes[i - 1].isWhitespace()) i--
        val token = antes.subSequence(i, antes.length)
        // Um token que já contém caracteres de sintaxe é um endereço, caminho, horário ou decimal.
        if (token.any { it == '@' || it == '/' || it == ':' || it == '.' }) return true
        if (token.any { it.isDigit() }) return true
        if (p == ':' || p == '-' || p == '@' || p == '/') return true
        return false
    }

    /** Verdadeiro quando [antes] encerra uma frase (pontuação terminal, aspas de fechamento opcionais). */    fun terminaFrase(antes: CharSequence): Boolean {
        var i = antes.length - 1
        while (i >= 0 && (antes[i] == '"' || antes[i] == '\'' || antes[i] == ')' || antes[i] == ']')) i--
        if (i < 0) return false
        val c = antes[i]
        if (c != '.' && c != '!' && c != '?' && c != '\u2026') return false
        // "3." dentro de um número não encerra frase; "1." no início de uma lista, sim.
        if (c == '.' && i > 0 && antes[i - 1].isDigit()) {
            val anteriorAnterior = if (i - 2 >= 0) antes[i - 2] else ' '
            return anteriorAnterior.isWhitespace()
        }
        return true
    }

    /**
     * Se a próxima palavra deve começar com letra maiúscula.
     * Verdadeiro no início do campo, depois do fim de uma frase e depois de uma quebra de linha.
     */
    fun deveCapitalizarProxima(antes: CharSequence): Boolean {
        if (antes.isEmpty()) return true
        var i = antes.length - 1
        // Ignora espaços/tabs: "Oi. " -> capitaliza, mas "Oi." seguido de nada ainda não.
        var viuEspaco = false
        while (i >= 0 && (antes[i] == ' ' || antes[i] == '\t')) {
            i--
            viuEspaco = true
        }
        if (i < 0) return viuEspaco // campo começa com espaços: mantém a regra de frase desligada
        if (antes[i] == '\n') return true
        if (!viuEspaco) return false
        return terminaFrase(antes.subSequence(0, i + 1))
    }

    /** Caracteres que normalizamos ao comparar a entrada do usuário com o dicionário. */
    fun normalizarPalavra(palavra: String): String = palavra.lowercase()

    /**
     * Verdadeiro quando a palavra nunca deve ser autocorrigida: tudo em maiúsculas, nomes de
     * marca com maiúsculas misturadas, com dígitos, um token de comando, um fragmento de URL ou
     * um e-mail.
     */
    fun ehPalavraProtegida(palavra: String): Boolean {
        if (palavra.isEmpty()) return true
        if (palavra.any { it.isDigit() }) return true
        if (palavra.any { it == '@' || it == '/' || it == '.' || it == ':' }) return true
        val letras = palavra.filter { it.isLetter() }
        if (letras.length > 1) {
            val maiusculas = letras.count { it.isUpperCase() }
            // TUDO EM MAIÚSCULAS ("ONU") ou CamelCase ("iPhone", "McDonald") são intencionais.
            if (maiusculas == letras.length) return true
            if (palavra.first().isLowerCase() && palavra.drop(1).any { it.isUpperCase() }) return true
        }
        return false
    }

    /** Pontuação que não pode ser precedida de espaço (sinais de fechamento, vírgula, ponto…). */
    fun ehPontuacaoDeFechamento(c: Char): Boolean =
        c == ',' || c == '.' || c == ';' || c == ':' || c == '!' || c == '?' || c == ')' ||
            c == ']' || c == '}' || c == '%' || c == '\u2026'

    /** Pontuação que deve ser seguida de espaço (a pontuação inteligente o insere). */
    fun precisaDeEspacoDepois(c: Char): Boolean = ehPontuacaoDeFechamento(c)
}
