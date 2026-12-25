package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import kotlinx.coroutines.flow.StateFlow

/**
 * Dicionário pessoal.
 *
 * As palavras são mostradas exatamente como o repositório as guarda (em minúsculas, sem
 * duplicatas) e nunca saem do aparelho: o aplicativo não tem permissão de internet nenhuma.
 */
class ModeloDeVisaoDeDicionario(aplicativo: Application) : AndroidViewModel(aplicativo) {

    private val repositorio: RepositorioDeDicionarioPessoal =
        (aplicativo as AplicativoExpansor).container.dicionarioPessoal

    val palavras: StateFlow<Set<String>> = repositorio.palavras

    /** Devolve falso quando o texto não serve como palavra de dicionário. */
    fun adicionar(palavra: String): Boolean = repositorio.adicionar(palavra)

    fun remover(palavra: String) {
        repositorio.remover(palavra)
    }
}
