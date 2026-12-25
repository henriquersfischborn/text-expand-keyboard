package com.expansor.keyboard.core.store

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * As palavras que o usuário ensinou ao teclado: nomes, marcas, gírias.
 *
 * Palavras pessoais nunca são corrigidas pela autocorreção e são sempre aceitas como válidas.
 * Guardadas como um array JSON simples no armazenamento privado — nada mais da sessão de
 * digitação é mantido. O repositório não registra onde nem quando uma palavra foi vista.
 */
class RepositorioDeDicionarioPessoal(
    contexto: Context,
    private val escopo: CoroutineScope,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val arquivo = File(contexto.filesDir, NOME_DO_ARQUIVO)
    private val _palavras = MutableStateFlow<Set<String>>(emptySet())
    val palavras: StateFlow<Set<String>> = _palavras.asStateFlow()

    private val trava = Any()

    /** Contador monotônico de instantâneos: só a gravação mais nova pode chegar ao disco (ver [persistir]). */
    @Volatile
    private var revisaoDeEscrita = 0

    init {
        // Fora da thread principal: o IME constrói este objeto enquanto está iniciando.
        escopo.launch {
            val carregadas = carregar()
            synchronized(trava) {
                if (revisaoDeEscrita == 0) _palavras.value = carregadas
            }
        }
    }

    fun contem(palavra: String): Boolean =
        _palavras.value.contains(normalizarPalavra(palavra))

    /**
     * Adiciona [palavra] quando ela parece uma palavra que vale lembrar. Retorna falso para
     * entradas vazias ou grandes demais e para conteúdos que não são palavras de forma alguma.
     */
    fun adicionar(palavra: String): Boolean {
        val limpa = palavra.trim()
        if (limpa.length !in 2..40) return false
        if (limpa.any { it.isWhitespace() }) return false
        if (limpa.none { it.isLetter() }) return false
        val chave = normalizarPalavra(limpa)
        synchronized(trava) {
            if (_palavras.value.contains(chave)) return true
            _palavras.value = _palavras.value + chave
            persistir()
        }
        return true
    }

    fun remover(palavra: String): Boolean {
        val chave = normalizarPalavra(palavra)
        synchronized(trava) {
            if (!_palavras.value.contains(chave)) return false
            _palavras.value = _palavras.value - chave
            persistir()
        }
        return true
    }

    fun substituirTodas(palavras: Collection<String>) {
        synchronized(trava) {
            _palavras.value = palavras.map { normalizarPalavra(it) }.filter { it.isNotEmpty() }.toSet()
            persistir()
        }
    }

    fun limpar() = substituirTodas(emptyList())

    private fun persistir() {
        val instantaneo = _palavras.value.sorted()
        // A codificação JSON da lista inteira acontece fora da thread do chamador (isto é chamado
        // pelo IME enquanto o usuário digita) e só o instantâneo mais novo pode chegar ao disco —
        // a verificação roda dentro da trava do arquivo (ArquivosAtomicos).
        val revisao = ++revisaoDeEscrita
        escopo.launch {
            val conteudo = json.encodeToString(ListSerializer(String.serializer()), instantaneo)
            val desejado = { revisao >= revisaoDeEscrita }
            if (!ArquivosAtomicos.gravarTexto(arquivo, conteudo, desejado)) {
                ArquivosAtomicos.gravarTexto(arquivo, conteudo, desejado)
            }
        }
    }

    private fun carregar(): Set<String> = try {
        val bruto = ArquivosAtomicos.lerTexto(arquivo) ?: return emptySet()
        json.decodeFromString(ListSerializer(String.serializer()), bruto).toSet()
    } catch (_: Throwable) {
        emptySet()
    }

    private fun normalizarPalavra(palavra: String): String = palavra.trim().lowercase(Locale.ROOT)

    private companion object {
        const val NOME_DO_ARQUIVO = "personal_dictionary.json"
    }
}
