package com.expansor.keyboard.core.suggest

/**
 * The accent mistakes Brazilians make most often, mapped from the folded form to the accented one.
 *
 * Reality check: a good lexicon already returns `não` as a candidate for `nao`. This table is the
 * *floor* — it keeps the most common restorations working even when the lexicon was built without
 * accent folding. A table entry is only ever used after [`Lexicon.contains`] confirms the accented
 * word, so an entry can never invent a word the dictionary does not have.
 *
 * Deliberately absent (ambiguous with a real unaccented word): `esta`, `pais`, `pelo`, `pera`,
 * `ate` is included because it is not a Portuguese word, but `esta` is not: both spellings exist.
 * `so`, `ja`, `ha` are safe for the same reason.
 */
object AccentTable {

    /** Folded word -> accented word. Both are lowercase. */
    private val ENTRIES: Map<String, String> = buildMap {
        put("nao", "não"); put("voce", "você"); put("voces", "vocês")
        put("acao", "ação"); put("acoes", "ações")
        put("coracao", "coração"); put("coracoes", "corações")
        put("ingles", "inglês"); put("portugues", "português"); put("frances", "francês")
        put("tambem", "também"); put("entao", "então"); put("porem", "porém")
        put("atencao", "atenção"); put("intencao", "intenção")
        put("informacao", "informação"); put("informacoes", "informações")
        put("opcao", "opção"); put("opcoes", "opções")
        put("funcao", "função"); put("funcoes", "funções")
        put("educacao", "educação"); put("comunicacao", "comunicação")
        put("aplicacao", "aplicação"); put("configuracao", "configuração")
        put("condicao", "condição"); put("condicoes", "condições")
        put("seguranca", "segurança"); put("mudanca", "mudança"); put("crianca", "criança")
        put("praca", "praça"); put("espaco", "espaço"); put("servico", "serviço")
        put("negocio", "negócio"); put("relatorio", "relatório")
        put("usuario", "usuário"); put("horario", "horário"); put("salario", "salário")
        put("calendario", "calendário"); put("comentario", "comentário")
        put("necessario", "necessário"); put("obrigatorio", "obrigatório")
        put("proximo", "próximo"); put("ultimo", "último"); put("numero", "número")
        put("possivel", "possível"); put("disponivel", "disponível"); put("responsavel", "responsável")
        put("facil", "fácil"); put("dificil", "difícil"); put("saudavel", "saudável")
        put("ja", "já"); put("ate", "até"); put("apos", "após"); put("ha", "há")
        put("tres", "três"); put("mes", "mês"); put("orgao", "órgão"); put("orgaos", "órgãos")
    }

    /** The accented spelling of the folded [foldedWord], or null. */
    fun restored(foldedWord: String): String? = ENTRIES[foldedWord]

    val size: Int get() = ENTRIES.size
}
