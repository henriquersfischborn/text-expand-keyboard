package com.expansor.keyboard.core.input

/**
 * Tudo o que o motor de digitação tem permissão para fazer com o campo de texto.
 *
 * O IME fornece uma implementação apoiada em
 * [android.view.inputconnection.InputConnection]; os testes de unidade fornecem uma falsa em
 * memória. Manter esta interface minúscula é o que torna a lógica de digitação (composição,
 * autocorreção, detecção de comando) testável sem emulador.
 *
 * As implementações DEVEM tolerar uma conexão morta: depois que o campo perde o foco, cada
 * chamada é um no-op que retorna null/false em vez de lançar exceção.
 */
interface SessaoDeEntrada {

    val estaViva: Boolean

    /** Posição do cursor no campo, ou -1 quando desconhecida. */
    val inicioDaSelecao: Int

    /**
     * Verdadeiro quando o editor reportou uma seleção **não vazia** (início diferente do fim).
     *
     * Existe porque o apagar precisa saber disso: `deleteSurroundingText` apaga em torno do cursor e,
     * por contrato da plataforma, **exclui a seleção**. Sem esta informação a tecla `⌫` agia como se
     * não houvesse seleção nenhuma — apagava o caractere *antes* do texto selecionado e deixava a
     * seleção na tela (BUG-060).
     */
    val temSelecao: Boolean

    fun textoAntesDoCursor(maximoDeCaracteres: Int): CharSequence?

    fun textoDepoisDoCursor(maximoDeCaracteres: Int): CharSequence?

    fun textoSelecionado(): CharSequence?

    /**
     * Apaga exatamente o texto selecionado, com o cursor indo para o lugar dele.
     *
     * É uma operação própria porque nenhuma outra da interface consegue expressá-la:
     * [apagarTextoAoRedor] e [apagarPontosDeCodigoAoRedor] agem em volta do cursor e deixam a
     * seleção intacta.
     *
     * @return false quando não havia seleção, quando o editor recusou ou quando a conexão se foi.
     */
    fun apagarSelecao(): Boolean

    /**
     * Substitui a região de composição (ou insere no cursor) por [texto].
     * @return false quando a conexão se foi.
     */
    fun definirTextoEmComposicao(texto: CharSequence, novaPosicaoDoCursor: Int = 1): Boolean

    fun confirmarTexto(texto: CharSequence, novaPosicaoDoCursor: Int = 1): Boolean

    fun encerrarComposicao(): Boolean

    /**
     * Verdadeiro quando o editor ainda trata os [comprimentoEsperado] caracteres antes do cursor
     * como a região de composição que o teclado abriu.
     *
     * É a pergunta que distingue "a palavra em composição continua sendo nossa" de "o editor já a
     * confirmou por conta própria". Sem ela, [definirTextoEmComposicao] sobre uma região que o
     * editor não reconhece mais **insere** o buffer inteiro no cursor em vez de substituí-lo, e a
     * palavra vira `casacasa` no campo.
     */
    fun regiaoDeComposicaoAtiva(comprimentoEsperado: Int): Boolean

    /** Apaga [antes] unidades UTF-16 antes do cursor. */
    fun apagarTextoAoRedor(antes: Int, depois: Int): Boolean

    /**
     * Apaga [antes] pontos de código antes do cursor (seguro para emoji).
     * Retorna false quando a plataforma/o editor não suporta, para que quem chamou possa recorrer
     * à alternativa.
     */
    fun apagarPontosDeCodigoAoRedor(antes: Int, depois: Int): Boolean

    fun enviarEventoDeTecla(codigoDaTecla: Int): Boolean

    fun executarAcaoDoEditor(acao: Int): Boolean

    fun iniciarEdicaoEmLote(): Boolean

    fun encerrarEdicaoEmLote(): Boolean

    /** Seleção/cursor atuais vindos do editor, na melhor das hipóteses. */
    fun atualizarSelecao()

    /** Envia um comando privado entendido pelo nosso próprio editor de depuração/teste (nunca por terceiros). */
    fun enviarComandoPrivado(comando: String, dados: android.os.Bundle?): Boolean
}
