package com.expansor.keyboard.core.backup

import android.content.Context
import android.net.Uri
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.store.RepositorioDeComandos
import com.expansor.keyboard.core.store.RepositorioDeConfiguracoes
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID

/**
 * Exportação/importação de tudo o que o usuário criou, pelo Storage Access Framework.
 *
 * As telas entregam um [Uri] `content://` obtido de `ActivityResultContracts.CreateDocument` /
 * `OpenDocument`; esta classe nunca toca em um caminho de arquivo e nunca pede permissão de
 * armazenamento. Toda a análise mora em [CodificadorDeBackup] (pura, coberta por testes
 * unitários); este arquivo só faz E/S e aplica o resultado.
 *
 * **Atomicidade.** Cada repositório é gravado de uma vez só —
 * `RepositorioDeComandos.substituirTodos` e `RepositorioDeDicionarioPessoal.substituirTodas`
 * trocam a lista inteira sob trava e persistem por rename de arquivo temporário, e
 * `RepositorioDeConfiguracoes.gravar` é uma única edição de DataStore. Os três são aplicados na
 * ordem dicionário → configurações → comandos (os dados de digitação do usuário por último) e,
 * se uma gravação falhar, o instantâneo anterior é gravado de volta, para que o aparelho nunca
 * fique com meio backup aplicado.
 */
class ServicoDeBackup(
    contexto: Context,
    private val comandos: RepositorioDeComandos,
    private val configuracoes: RepositorioDeConfiguracoes,
    private val dicionarioPessoal: RepositorioDeDicionarioPessoal,
    private val versaoDoApp: String = ""
) {

    private val contextoDoApp: Context = contexto.applicationContext

    // ------------------------------------------------------------------ exportação

    suspend fun exportarPara(uri: Uri): ResultadoDeBackup = withContext(Dispatchers.IO) {
        val listaDeComandos = comandos.comandos.value
        val palavras = dicionarioPessoal.palavras.value
        val conteudo = CodificadorDeBackup.codificar(
            comandos = listaDeComandos,
            configuracoes = configuracoes.atual,
            palavras = palavras,
            versaoDoApp = versaoDoApp
        )
        val bytes = conteudo.toByteArray(Charsets.UTF_8)
        try {
            val fluxo = contextoDoApp.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_ESCRITA, "no-stream")
            fluxo.use {
                it.write(bytes)
                it.flush()
            }
        } catch (e: SecurityException) {
            return@withContext ResultadoDeBackup.ErroDeIo(ErroDeBackup.PERMISSAO_NEGADA, e.message)
        } catch (e: IOException) {
            return@withContext ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_ESCRITA, e.message)
        } catch (e: RuntimeException) {
            return@withContext ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_ESCRITA, e.message)
        }
        ResultadoDeBackup.Exportado(
            comandos = listaDeComandos.size,
            palavras = palavras.size,
            bytes = bytes.size
        )
    }

    // ------------------------------------------------------------------ importação

    suspend fun importarDe(uri: Uri, modo: ModoDeImportacao): ResultadoDeBackup = withContext(Dispatchers.IO) {
        val bytes = when (val leitura = lerComLimite(uri)) {
            is Leitura.Certa -> leitura.bytes
            is Leitura.Falha -> return@withContext leitura.resultado
        }
        val decodificado = when (val resultado = CodificadorDeBackup.decodificarBytes(bytes)) {
            is CodificadorDeBackup.Resultado.Erro ->
                return@withContext ResultadoDeBackup.ArquivoInvalido(resultado.erro, resultado.detalhe)
            is CodificadorDeBackup.Resultado.Certo -> resultado.decodificado
        }
        aplicar(decodificado, modo)
    }

    private suspend fun aplicar(decodificado: CodificadorDeBackup.Decodificado, modo: ModoDeImportacao): ResultadoDeBackup {
        // Instantâneo de tudo antes de tocar em qualquer coisa: este é o ponto de reversão.
        val comandosAnteriores = comandos.comandos.value
        val palavrasAnteriores = dicionarioPessoal.palavras.value
        val configuracoesAnteriores = configuracoes.atual

        val proximosComandos: List<Comando>
        val proximasPalavras: List<String>
        val configuracoesAGravar: Configuracoes?
        val adicionados: Int
        val substituidos: Int

        when (modo) {
            ModoDeImportacao.MESCLAR -> {
                val tomados = comandosAnteriores.mapTo(HashSet()) { it.gatilho.lowercase(Locale.ROOT) }
                val adicoes = ArrayList<Comando>(decodificado.comandos.size)
                for (comando in decodificado.comandos) {
                    // Sempre criamos um identificador novo: os identificadores vêm de outro
                    // aparelho e poderiam colidir.
                    if (tomados.add(comando.gatilho.lowercase(Locale.ROOT))) {
                        adicoes.add(comando.copy(identificador = UUID.randomUUID().toString()))
                    }
                }
                val palavrasConhecidas = palavrasAnteriores.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
                val palavrasNovas = decodificado.palavras.filter { palavrasConhecidas.add(it.lowercase(Locale.ROOT)) }
                proximosComandos = comandosAnteriores + adicoes
                proximasPalavras = palavrasAnteriores.toList() + palavrasNovas
                // MESCLAR significa explicitamente "não mexa na minha aparência/comportamento";
                // a interface diz isso.
                configuracoesAGravar = null
                adicionados = adicoes.size
                substituidos = 0
            }

            ModoDeImportacao.SUBSTITUIR -> {
                proximosComandos = decodificado.comandos.map { comando ->
                    if (comando.identificador.isBlank()) comando.copy(identificador = UUID.randomUUID().toString()) else comando
                }
                proximasPalavras = decodificado.palavras
                configuracoesAGravar = decodificado.configuracoes
                adicionados = 0
                substituidos = proximosComandos.size
            }
        }

        return try {
            if (proximasPalavras.size != palavrasAnteriores.size || proximasPalavras.any { !palavrasAnteriores.contains(it) }) {
                dicionarioPessoal.substituirTodas(proximasPalavras)
            }
            configuracoesAGravar?.let { configuracoes.gravar(it) }
            comandos.substituirTodos(proximosComandos)
            ResultadoDeBackup.Sucesso(adicionados = adicionados, substituidos = substituidos, ignorados = decodificado.comandosIgnorados)
        } catch (e: Throwable) {
            reverter(comandosAnteriores, palavrasAnteriores, configuracoesAnteriores)
            ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_ESCRITA, e.message)
        }
    }

    /** Melhor esforço: repõe o instantâneo tirado antes de [aplicar] começar. */
    private suspend fun reverter(
        comandosAnteriores: List<Comando>,
        palavrasAnteriores: Set<String>,
        configuracoesAnteriores: Configuracoes
    ) {
        runCatching { dicionarioPessoal.substituirTodas(palavrasAnteriores) }
        runCatching { comandos.substituirTodos(comandosAnteriores) }
        runCatching { configuracoes.gravar(configuracoesAnteriores) }
    }

    // ------------------------------------------------------------------ auxiliares de e/s

    private sealed interface Leitura {
        class Certa(val bytes: ByteArray) : Leitura
        class Falha(val resultado: ResultadoDeBackup) : Leitura
    }

    /**
     * Lê no máximo [CodificadorDeBackup.TAMANHO_MAXIMO_EM_BYTES] + 1 bytes, para que um vídeo de
     * 2 GB escolhido por engano seja recusado sem ser alocado.
     */
    private fun lerComLimite(uri: Uri): Leitura {
        val fluxo = try {
            contextoDoApp.contentResolver.openInputStream(uri)
        } catch (e: SecurityException) {
            return Leitura.Falha(ResultadoDeBackup.ErroDeIo(ErroDeBackup.PERMISSAO_NEGADA, e.message))
        } catch (e: IOException) {
            return Leitura.Falha(ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_LEITURA, e.message))
        } catch (e: RuntimeException) {
            return Leitura.Falha(ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_LEITURA, e.message))
        } ?: return Leitura.Falha(ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_LEITURA, "no-stream"))

        return try {
            fluxo.use { entrada ->
                val buffer = ByteArrayOutputStream(16 * 1024)
                val bloco = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val lidos = entrada.read(bloco)
                    if (lidos < 0) break
                    total += lidos
                    if (total > CodificadorDeBackup.TAMANHO_MAXIMO_EM_BYTES) {
                        return Leitura.Falha(
                            ResultadoDeBackup.ArquivoInvalido(
                                ErroDeBackup.GRANDE_DEMAIS,
                                total.toString()
                            )
                        )
                    }
                    buffer.write(bloco, 0, lidos)
                }
                Leitura.Certa(buffer.toByteArray())
            }
        } catch (e: IOException) {
            Leitura.Falha(ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_LEITURA, e.message))
        } catch (e: RuntimeException) {
            Leitura.Falha(ResultadoDeBackup.ErroDeIo(ErroDeBackup.FALHA_DE_LEITURA, e.message))
        }
    }
}
