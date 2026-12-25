package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.store.RepositorioDeConfiguracoes
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Tela de configurações.
 *
 * Todo controle grava através de [RepositorioDeConfiguracoes.atualizar] — uma única transação do
 * DataStore — e a tela desenha o StateFlow que volta, então um interruptor nunca pode mostrar um
 * estado que o teclado de fato não tem.
 */
class ModeloDeVisaoDeConfiguracoes(aplicativo: Application) : AndroidViewModel(aplicativo) {

    private val repositorio: RepositorioDeConfiguracoes =
        (aplicativo as AplicativoExpansor).container.configuracoes

    val configuracoes: StateFlow<Configuracoes> = repositorio.configuracoes

    fun atualizar(transformacao: (Configuracoes) -> Configuracoes) {
        viewModelScope.launch { repositorio.atualizar(transformacao) }
    }
}
