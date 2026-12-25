package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import com.expansor.keyboard.core.store.RepositorioDeFrasesPessoais
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dicionário pessoal.
 *
 * As palavras são mostradas exatamente como o repositório as guarda (em minúsculas, sem
 * duplicatas) e nunca saem do aparelho: o aplicativo não tem permissão de internet nenhuma.
 */
class ModeloDeVisaoDeDicionario(aplicativo: Application) : AndroidViewModel(aplicativo) {

    private val repositorio: RepositorioDeDicionarioPessoal =
        (aplicativo as AplicativoExpansor).container.dicionarioPessoal

    private val repositorioDeFrases: RepositorioDeFrasesPessoais =
        (aplicativo as AplicativoExpansor).container.frasesPessoais

    val palavras: StateFlow<Set<String>> = repositorio.palavras

    private val _paresAprendidos = MutableStateFlow(repositorioDeFrases.quantidadeDePares)

    /** Quantos pares de palavras o teclado já aprendeu (frases pessoais). */
    val paresAprendidos: StateFlow<Int> = _paresAprendidos.asStateFlow()

    /** Devolve falso quando o texto não serve como palavra de dicionário. */
    fun adicionar(palavra: String): Boolean = repositorio.adicionar(palavra)

    fun remover(palavra: String) {
        repositorio.remover(palavra)
    }

    /**
     * Esquece todas as sequências aprendidas. É a única forma de apagar o que o teclado aprendeu
     * sozinho, e ela existe para que o dado seja do usuário — não do teclado.
     */
    fun esquecerFrasesAprendidas() {
        repositorioDeFrases.limpar()
        _paresAprendidos.value = repositorioDeFrases.quantidadeDePares
    }
}
