package com.expansor.keyboard.core.store

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Leitura e gravação de arquivos de texto à prova de queda.
 *
 * A gravação vai para um arquivo temporário `.tmp` irmão do destino, exclusivo desta operação;
 * esse temporário recebe `fsync` e só então é movido atomicamente sobre o alvo. Assim, uma
 * gravação interrompida no meio nunca perde nem trunca os dados do usuário. Todas as operações
 * são pequenas (kilobytes) e só rodam em ações visíveis para o usuário — nunca durante a
 * digitação.
 *
 * Duas garantias são responsabilidade deste arquivo:
 *  * **substituição atômica** — o alvo nunca é apagado antes; no Linux a movimentação o
 *    substitui em um único passo, então uma queda deixa ou o arquivo antigo ou o novo, nunca
 *    nenhum dos dois;
 *  * **gravações serializadas por arquivo** — duas mutações disparadas ao mesmo tempo não
 *    conseguem se entrelaçar dentro do mesmo arquivo JSON, e chegam ao disco na ordem em que
 *    foram pedidas.
 */
object ArquivosAtomicos {

    /** Um monitor por caminho de destino, para que gravadores concorrentes se revezem. */
    private val travas = ConcurrentHashMap<String, Any>()

    fun lerTexto(arquivo: File): String? = try {
        if (arquivo.isFile) arquivo.readText(StandardCharsets.UTF_8) else null
    } catch (_: Throwable) {
        null
    }

    /**
     * Grava [conteudo] em [arquivo] de forma atômica.
     *
     * @param aindaEhDesejado consultado **dentro** da trava do arquivo, imediatamente antes da
     *   gravação: o chamador pode usá-lo para recusar a gravação de um instantâneo que uma
     *   mutação mais nova já superou. Consultar fora da trava criava corrida com o gravador que
     *   estava esperando por ela.
     */
    fun gravarTexto(
        arquivo: File,
        conteudo: String,
        aindaEhDesejado: () -> Boolean = { true }
    ): Boolean {
        val pai = arquivo.parentFile ?: return false
        if (!pai.exists() && !pai.mkdirs()) return false
        val trava = travas.getOrPut(arquivo.absolutePath) { Any() }
        synchronized(trava) {
            if (!aindaEhDesejado()) return false
            val temporario = try {
                File.createTempFile("${arquivo.name}.", ".tmp", pai)
            } catch (_: Throwable) {
                return false
            }
            return try {
                FileOutputStream(temporario).use { saida ->
                    saida.write(conteudo.toByteArray(StandardCharsets.UTF_8))
                    saida.flush()
                    saida.fd.sync()
                }
                substituir(temporario, arquivo)
            } catch (_: Throwable) {
                temporario.delete()
                false
            }
        }
    }

    /** Move [temporario] sobre [destino] em um único passo, com recuo para um rename simples. */
    private fun substituir(temporario: File, destino: File): Boolean {
        try {
            Files.move(
                temporario.toPath(),
                destino.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
            return true
        } catch (_: Throwable) {
            // Sistemas de arquivos sem suporte a movimentação atômica: um rename simples ainda
            // substitui o destino.
        }
        return temporario.renameTo(destino)
    }
}
