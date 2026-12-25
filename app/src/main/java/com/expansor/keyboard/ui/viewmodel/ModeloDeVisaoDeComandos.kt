package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.store.RepositorioDeComandos
import com.expansor.keyboard.ui.BuscaDeTexto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lista de comandos.
 *
 * O repositório é a fonte única de verdade e é exposto intacto; o texto de busca é guardado aqui
 * para que uma rotação não o apague (o modelo de visão sobrevive à mudança de configuração). A
 * filtragem é uma função pura de (comandos, consulta), então dá para raciocinar sobre ela — e
 * testá-la — sem uma corrotina no meio.
 */
class ModeloDeVisaoDeComandos(aplicativo: Application) : AndroidViewModel(aplicativo) {

    private val repositorio: RepositorioDeComandos = (aplicativo as AplicativoExpansor).container.comandos

    private val _consulta = MutableStateFlow("")
    val consulta: StateFlow<String> = _consulta.asStateFlow()

    val comandos: StateFlow<List<Comando>> = repositorio.comandos
    val configuracoes: StateFlow<Configuracoes> = (aplicativo as AplicativoExpansor).container.configuracoes.configuracoes

    fun definirConsulta(valor: String) {
        _consulta.value = valor
    }

    fun alternarAtivo(comando: Comando) {
        repositorio.definirAtivo(comando.identificador, !comando.ativo)
    }

    fun alternarFavorito(comando: Comando) {
        repositorio.definirFavorito(comando.identificador, !comando.favorito)
    }

    fun excluir(comando: Comando) {
        repositorio.excluir(comando.identificador)
    }

    /** Devolve verdadeiro quando uma cópia foi criada. */
    fun duplicar(comando: Comando): Boolean = repositorio.duplicar(comando.identificador) != null

    companion object {
        /**
         * Favoritos primeiro, depois em ordem alfabética pelo nome de exibição, mantendo apenas os
         * comandos que correspondem a [consulta] no nome, no gatilho ou no corpo.
         */
        fun filtrar(comandos: List<Comando>, consulta: String): List<Comando> {
            val correspondentes = if (consulta.isBlank()) {
                comandos
            } else {
                comandos.filter { comando ->
                    BuscaDeTexto.corresponde(comando.nome, consulta) ||
                        BuscaDeTexto.corresponde(comando.gatilho, consulta) ||
                        BuscaDeTexto.corresponde(comando.corpo, consulta)
                }
            }
            return correspondentes.sortedWith(
                compareByDescending<Comando> { it.favorito }
                    .thenBy { it.nomeDeExibicao.lowercase() }
            )
        }
    }
}
