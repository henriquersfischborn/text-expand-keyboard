package com.expansor.keyboard.core.suggest

/**
 * Os erros de acentuação que brasileiros cometem com mais frequência, mapeados da forma sem
 * acento para a forma acentuada.
 *
 * Aviso de realidade: um bom léxico já devolve `não` como candidata para `nao`. Esta tabela é o
 * *piso* — ela mantém as restaurações mais comuns funcionando mesmo quando o léxico foi construído
 * sem dobra de acentos. Uma entrada da tabela só é usada depois que [`Lexico.contains`] confirma a
 * palavra acentuada, portanto uma entrada nunca consegue inventar uma palavra que o dicionário não
 * tem.
 *
 * Deliberadamente ausentes (ambíguas com uma palavra real sem acento): `esta`, `pais`, `pelo`,
 * `pera`. `ate` está incluída porque não é palavra do português, mas `esta` não está: as duas
 * grafias existem. `so`, `ja`, `ha` são seguras pelo mesmo motivo.
 */
object TabelaDeAcentos {

    /** Palavra sem acento -> palavra acentuada. Ambas em minúsculas. */
    private val ENTRADAS: Map<String, String> = buildMap {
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

    /** A grafia acentuada da palavra sem acento [palavraSemAcento], ou null. */
    fun restaurada(palavraSemAcento: String): String? = ENTRADAS[palavraSemAcento]

    val size: Int get() = ENTRADAS.size
}
