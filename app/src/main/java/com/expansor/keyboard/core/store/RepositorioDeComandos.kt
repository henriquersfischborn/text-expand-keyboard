package com.expansor.keyboard.core.store

import android.content.Context
import com.expansor.keyboard.core.expansion.ValidadorDeGatilhos
import com.expansor.keyboard.core.model.ArquivoDeComandos
import com.expansor.keyboard.core.model.Comando
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Fonte da verdade dos comandos do usuário.
 *
 * Armazenamento: um único arquivo JSON no armazenamento privado do aplicativo, carregado uma vez
 * quando o processo inicia (são poucos kilobytes mesmo com centenas de comandos) e mantido em
 * memória como uma lista imutável por trás de um [StateFlow]. Tanto o IME quanto a interface de
 * gerenciamento observam o mesmo fluxo, então editar um comando aparece no teclado
 * imediatamente.
 */
class RepositorioDeComandos(
    contexto: Context,
    private val escopo: CoroutineScope,
    private val json: Json = JSON_PADRAO
) {
    private val arquivo = File(contexto.filesDir, NOME_DO_ARQUIVO)
    private val _comandos = MutableStateFlow<List<Comando>>(emptyList())
    val comandos: StateFlow<List<Comando>> = _comandos.asStateFlow()

    /** Serializa os ciclos ler-modificar-gravar, para que duas edições rápidas não se percam. */
    private val travaDeEscrita = Any()

    /** Contador monotônico de instantâneos: só a gravação mais nova pode chegar ao disco (ver [persistir]). */
    @Volatile
    private var revisaoDeEscrita = 0

    init {
        // Lido fora da thread principal: este objeto é construído enquanto o IME está
        // iniciando, e uma leitura de arquivo bloqueante ali atrasa o primeiro quadro do teclado.
        escopo.launch {
            val carregados = carregar()
            synchronized(travaDeEscrita) {
                // Se uma edição já aconteceu, o arquivo dela é mais novo do que o que acabamos de ler.
                if (revisaoDeEscrita == 0) _comandos.value = carregados
            }
        }
    }

    // ---------------------------------------------------------------- mutações

    fun adicionar(comando: Comando): Comando {
        val gravado = comando.copy(
            identificador = comando.identificador.ifEmpty { UUID.randomUUID().toString() },
            criadoEm = if (comando.criadoEm == 0L) System.currentTimeMillis() else comando.criadoEm,
            atualizadoEm = System.currentTimeMillis()
        )
        alterar { it + gravado }
        return gravado
    }

    fun atualizar(comando: Comando): Comando {
        val atualizado = comando.copy(atualizadoEm = System.currentTimeMillis())
        alterar { lista -> lista.map { if (it.identificador == atualizado.identificador) atualizado else it } }
        return atualizado
    }

    fun excluir(identificador: String) = alterar { lista -> lista.filterNot { it.identificador == identificador } }

    fun duplicar(identificador: String): Comando? {
        val origem = _comandos.value.firstOrNull { it.identificador == identificador } ?: return null
        val gatilho = ValidadorDeGatilhos.unicoAPartirDe(origem.gatilho, _comandos.value)
        return adicionar(
            origem.copy(
                identificador = UUID.randomUUID().toString(),
                gatilho = gatilho,
                nome = "${origem.nomeDeExibicao} (cópia)",
                criadoEm = 0L
            )
        )
    }

    fun definirAtivo(identificador: String, ativo: Boolean) = alterar { lista ->
        lista.map { if (it.identificador == identificador) it.copy(ativo = ativo, atualizadoEm = System.currentTimeMillis()) else it }
    }

    fun definirFavorito(identificador: String, favorito: Boolean) = alterar { lista ->
        lista.map { if (it.identificador == identificador) it.copy(favorito = favorito, atualizadoEm = System.currentTimeMillis()) else it }
    }

    /**
     * Substitui a lista inteira (usado pela importação de backup). Comandos cujo gatilho colide
     * sem diferenciar maiúsculas são descartados, mantendo a primeira ocorrência, para que uma
     * importação nunca deixe o índice em estado ambíguo.
     */
    fun substituirTodos(comandos: List<Comando>): List<Comando> {
        val vistos = HashSet<String>()
        val limpos = comandos.filter { comando ->
            val gatilho = comando.gatilho.lowercase()
            gatilho.isNotEmpty() && vistos.add(gatilho)
        }
        alterar { limpos }
        return limpos
    }

    fun mesclarImportados(importados: List<Comando>): List<Comando> {
        val porGatilho = _comandos.value.associateBy { it.gatilho.lowercase() }.toMutableMap()
        val adicionados = ArrayList<Comando>()
        for (comando in importados) {
            val chave = comando.gatilho.lowercase()
            if (chave.isEmpty() || porGatilho.containsKey(chave)) continue
            val copia = comando.copy(identificador = UUID.randomUUID().toString())
            porGatilho[chave] = copia
            adicionados.add(copia)
        }
        if (adicionados.isNotEmpty()) alterar { it + adicionados }
        return adicionados
    }

    // ---------------------------------------------------------------- e/s

    private fun alterar(transformacao: (List<Comando>) -> List<Comando>) {
        synchronized(travaDeEscrita) {
            val proxima = transformacao(_comandos.value)
            _comandos.value = proxima
            persistir(proxima)
        }
    }

    private fun persistir(lista: List<Comando>) {
        val conteudo = json.encodeToString(ArquivoDeComandos.serializer(), ArquivoDeComandos(comandos = lista))
        // As gravações são assíncronas, então só o instantâneo mais novo pode chegar ao disco. O
        // teste roda dentro da trava do arquivo: verificá-lo antes da trava deixava uma gravação
        // velha ultrapassar uma mais nova.
        val revisao = ++revisaoDeEscrita
        escopo.launch {
            val gravou = ArquivosAtomicos.gravarTexto(arquivo, conteudo) { revisao >= revisaoDeEscrita }
            if (!gravou) {
                // Ou foi superado (tudo bem) ou a gravação falhou: tenta mais uma vez se ainda
                // for o mais novo.
                ArquivosAtomicos.gravarTexto(arquivo, conteudo) { revisao >= revisaoDeEscrita }
            }
        }
    }

    private fun carregar(): List<Comando> {
        val bruto = ArquivosAtomicos.lerTexto(arquivo) ?: return emptyList()
        return try {
            json.decodeFromString(ArquivoDeComandos.serializer(), bruto).comandos
        } catch (_: Throwable) {
            // Um arquivo corrompido não pode inutilizar o teclado: guardamos o arquivo ruim para
            // inspeção e começamos com uma lista vazia.
            runCatching { arquivo.renameTo(File(arquivo.parentFile, "$NOME_DO_ARQUIVO.corrupt")) }
            emptyList()
        }
    }

    companion object {
        private const val NOME_DO_ARQUIVO = "commands.json"
        val JSON_PADRAO = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
