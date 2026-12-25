package com.expansor.keyboard.core.backup

/**
 * Como uma importação deve combinar o arquivo com o que já existe no aparelho.
 *
 *  * [MESCLAR]   — mantém tudo o que o usuário tem e só acrescenta os comandos/palavras cujos
 *                  gatilhos ainda não existem. Configurações de aparência e de comportamento
 *                  ficam intactas.
 *  * [SUBSTITUIR] — apaga os comandos, o dicionário pessoal e as configurações atuais e grava o
 *                  conteúdo do arquivo no lugar deles.
 */
enum class ModoDeImportacao { MESCLAR, SUBSTITUIR }

/**
 * Por que um arquivo não pôde ser importado.
 *
 * O valor é estável e testável em teste unitário; as telas o traduzem em uma frase humana
 * localizada (ver `TelaDeBackup`), para que o codificador nunca precise conhecer recursos do
 * Android.
 */
enum class ErroDeBackup {
    /** O arquivo escolhido tem zero bytes ou só espaços em branco. */
    ARQUIVO_VAZIO,

    /** Maior que [CodificadorDeBackup.TAMANHO_MAXIMO_EM_BYTES]. Recusado antes da análise, para
     *  nunca alocarmos uma quantidade ilimitada de memória por um arquivo que o usuário não
     *  queria importar. */
    GRANDE_DEMAIS,

    /** Não é JSON válido de forma alguma (download truncado, uma foto, um PDF). */
    NAO_EH_JSON,

    /** JSON válido, mas não é um backup do Expansor: não é um objeto, ou não tem o campo `version`. */
    FORMATO_INCORRETO,

    /** Escrito por um Expansor mais novo. Recusamos em vez de descartar em silêncio campos que
     *  não sabemos ler. */
    VERSAO_NAO_SUPORTADA,

    /** Um documento de backup sem nenhum comando, nenhuma configuração e nenhuma palavra. */
    SEM_CONTEUDO,

    /** O provedor de conteúdo se recusou a abrir o fluxo. */
    PERMISSAO_NEGADA,

    /** A leitura do documento escolhido falhou. */
    FALHA_DE_LEITURA,

    /** A gravação do documento escolhido falhou (armazenamento cheio, documento apagado no meio). */
    FALHA_DE_ESCRITA
}

/**
 * Resultado de [ServicoDeBackup.exportarPara] / [ServicoDeBackup.importarDe].
 *
 * `adicionados`, `substituidos` e `ignorados` sempre se referem a **comandos**; o dicionário
 * pessoal e as configurações são informados por [Exportado] na exportação e aplicados em
 * silêncio na importação (as contagens só acrescentariam ruído à mensagem de confirmação).
 */
sealed interface ResultadoDeBackup {

    /** Exportação concluída: [comandos] e [palavras] itens, [bytes] bytes gravados. */
    data class Exportado(val comandos: Int, val palavras: Int, val bytes: Int) : ResultadoDeBackup

    /**
     * Importação concluída.
     *
     * @param adicionados  comandos que não existiam antes (MESCLAR) ou 0 (SUBSTITUIR).
     * @param substituidos comandos agora no lugar, vindos do arquivo (SUBSTITUIR) ou 0 (MESCLAR).
     * @param ignorados    comandos que o arquivo continha mas cujo gatilho era inválido ou estava
     *                     duplicado dentro do próprio arquivo; foram descartados em vez de fazer
     *                     a importação falhar.
     */
    data class Sucesso(
        val adicionados: Int = 0,
        val substituidos: Int = 0,
        val ignorados: Int = 0
    ) : ResultadoDeBackup

    /** O documento era legível, mas não é um backup utilizável. */
    data class ArquivoInvalido(
        val motivo: ErroDeBackup,
        val detalhe: String? = null
    ) : ResultadoDeBackup

    /** O documento não pôde ser lido nem gravado. */
    data class ErroDeIo(
        val motivo: ErroDeBackup,
        val detalhe: String? = null
    ) : ResultadoDeBackup
}
