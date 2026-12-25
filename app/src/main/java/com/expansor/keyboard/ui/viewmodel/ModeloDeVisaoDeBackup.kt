package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.BuildConfig
import com.expansor.keyboard.core.backup.ModoDeImportacao
import com.expansor.keyboard.core.backup.ResultadoDeBackup
import com.expansor.keyboard.core.backup.ServicoDeBackup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Tela de backup.
 *
 * A tela apenas fornece o uri `content://` produzido pelos lançadores do Storage Access
 * Framework; toda a E/S e a interpretação acontecem em [ServicoDeBackup], no dispatcher de IO.
 * Enquanto uma operação roda, [ocupado] mantém os botões desabilitados para que o mesmo arquivo
 * não possa ser importado duas vezes.
 */
class ModeloDeVisaoDeBackup(aplicativo: Application) : AndroidViewModel(aplicativo) {

    private val container = (aplicativo as AplicativoExpansor).container

    private val servico = ServicoDeBackup(
        contexto = aplicativo,
        comandos = container.comandos,
        configuracoes = container.configuracoes,
        dicionarioPessoal = container.dicionarioPessoal,
        versaoDoApp = BuildConfig.VERSION_NAME
    )

    private val _ocupado = MutableStateFlow(false)
    val ocupado: StateFlow<Boolean> = _ocupado.asStateFlow()

    private val _resultado = MutableStateFlow<ResultadoDeBackup?>(null)
    val resultado: StateFlow<ResultadoDeBackup?> = _resultado.asStateFlow()

    fun exportarPara(uri: Uri) {
        if (_ocupado.value) return
        _ocupado.value = true
        viewModelScope.launch {
            _resultado.value = servico.exportarPara(uri)
            _ocupado.value = false
        }
    }

    fun importarDe(uri: Uri, modo: ModoDeImportacao) {
        if (_ocupado.value) return
        _ocupado.value = true
        viewModelScope.launch {
            _resultado.value = servico.importarDe(uri, modo)
            _ocupado.value = false
        }
    }

    fun limparResultado() {
        _resultado.value = null
    }
}
