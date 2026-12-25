package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.ui.EstadoDoTeclado
import com.expansor.keyboard.ui.VerificadorDeEstadoDoTeclado
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tela de início/estado.
 *
 * O estado do teclado é lido do sistema na criação e de novo toda vez que a tela volta ao
 * primeiro plano (o usuário sai para os ajustes do Android e retorna), e é isso que faz o cartão
 * refletir a realidade em vez de um palpite guardado em cache.
 */
class ModeloDeVisaoDeInicio(aplicativo: Application) : AndroidViewModel(aplicativo) {

    private val container = (aplicativo as AplicativoExpansor).container

    private val _estado = MutableStateFlow(EstadoDoTeclado())
    val estado: StateFlow<EstadoDoTeclado> = _estado.asStateFlow()

    val comandos: StateFlow<List<Comando>> = container.comandos.comandos
    val palavras: StateFlow<Set<String>> = container.dicionarioPessoal.palavras
    val configuracoes: StateFlow<Configuracoes> = container.configuracoes.configuracoes

    init {
        atualizar()
    }

    fun atualizar() {
        _estado.value = VerificadorDeEstadoDoTeclado.ler(getApplication())
    }
}
