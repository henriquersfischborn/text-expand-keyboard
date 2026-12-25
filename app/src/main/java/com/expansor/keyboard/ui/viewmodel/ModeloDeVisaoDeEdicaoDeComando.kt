package com.expansor.keyboard.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.core.expansion.ValidadorDeGatilhos
import com.expansor.keyboard.core.model.Comando
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tudo que o formulário do editor mostra. Um único objeto imutável para a UI não divergir. */
data class EstadoDeEdicao(
    val identificador: String? = null,
    val nome: String = "",
    val gatilho: String = "",
    val corpo: String = "",
    val ativo: Boolean = true,
    val favorito: Boolean = false,
    val confirmarAntesDeExpandir: Boolean = true,
    val erroDeNome: Boolean = false,
    val erroDeCorpo: Boolean = false,
    val erroDeGatilho: ValidadorDeGatilhos.Motivo? = null
) {
    val ehNovo: Boolean get() = identificador == null
}

/**
 * O que [ModeloDeVisaoDeEdicaoDeComando.salvar] fez, para a tela poder navegar ou ficar e
 * mostrar os erros.
 */
enum class ResultadoDeSalvamento { SALVO, INVALIDO }

/**
 * Editor de comando.
 *
 * A validação é o mesmo [ValidadorDeGatilhos] que o teclado usa, então um comando que o editor
 * aceita é exatamente um comando que o IME consegue expandir — duplicatas de gatilho incluídas.
 * Todo campo vive em um único [MutableStateFlow] e o caminho de salvamento revalida desde o
 * começo em vez de confiar nas marcas calculadas durante a digitação.
 */
class ModeloDeVisaoDeEdicaoDeComando(
    aplicativo: Application,
    private val identificadorDoComando: String?
) : AndroidViewModel(aplicativo) {

    private val container = (aplicativo as AplicativoExpansor).container
    private val repositorio = container.comandos

    private val _estado: MutableStateFlow<EstadoDeEdicao>
    val estado: StateFlow<EstadoDeEdicao>

    /** O comando guardado, mantido para que `criadoEm` sobreviva a uma edição. */
    private var original: Comando? = null

    val prefixo: String get() = container.configuracoes.atual.prefixoDeComando
    val etiquetaDeIdioma: String get() = container.configuracoes.atual.idiomaPrincipal.etiqueta

    init {
        val existente = identificadorDoComando?.let { identificador ->
            repositorio.comandos.value.firstOrNull { it.identificador == identificador }
        }
        original = existente
        _estado = MutableStateFlow(
            if (existente == null) {
                EstadoDeEdicao()
            } else {
                EstadoDeEdicao(
                    identificador = existente.identificador,
                    nome = existente.nome,
                    gatilho = existente.gatilho,
                    corpo = existente.corpo,
                    ativo = existente.ativo,
                    favorito = existente.favorito,
                    confirmarAntesDeExpandir = existente.confirmarAntesDeExpandir
                )
            }
        )
        estado = _estado.asStateFlow()
    }

    fun aoMudarNome(valor: String) {
        _estado.value = _estado.value.copy(nome = valor, erroDeNome = false)
    }

    fun aoMudarGatilho(valor: String) {
        val atual = _estado.value
        _estado.value = atual.copy(
            gatilho = valor,
            erroDeGatilho = validarGatilho(valor, atual.identificador)
        )
    }

    fun aoMudarCorpo(valor: String) {
        _estado.value = _estado.value.copy(corpo = valor, erroDeCorpo = false)
    }

    fun aoMudarAtivo(valor: Boolean) {
        _estado.value = _estado.value.copy(ativo = valor)
    }

    fun aoMudarFavorito(valor: Boolean) {
        _estado.value = _estado.value.copy(favorito = valor)
    }

    fun aoMudarConfirmacao(valor: Boolean) {
        _estado.value = _estado.value.copy(confirmarAntesDeExpandir = valor)
    }

    private fun validarGatilho(bruto: String, identificadorIgnorado: String?): ValidadorDeGatilhos.Motivo? =
        when (val resultado = ValidadorDeGatilhos.validar(bruto, repositorio.comandos.value, identificadorIgnorado, prefixo)) {
            is ValidadorDeGatilhos.Resultado.Valido -> null
            is ValidadorDeGatilhos.Resultado.Invalido -> resultado.motivo
        }

    /**
     * Valida tudo e grava. Devolve [ResultadoDeSalvamento.INVALIDO] sem gravar quando há erro.
     */
    fun salvar(): ResultadoDeSalvamento {
        val atual = _estado.value
        val resultadoDoGatilho = ValidadorDeGatilhos.validar(
            bruto = atual.gatilho,
            existentes = repositorio.comandos.value,
            identificadorIgnorado = atual.identificador,
            prefixo = prefixo
        )
        val erroDeNome = atual.nome.isBlank()
        val erroDeCorpo = atual.corpo.isBlank()
        val erroDeGatilho = (resultadoDoGatilho as? ValidadorDeGatilhos.Resultado.Invalido)?.motivo

        if (erroDeNome || erroDeCorpo || erroDeGatilho != null) {
            _estado.value = atual.copy(
                erroDeNome = erroDeNome,
                erroDeCorpo = erroDeCorpo,
                erroDeGatilho = erroDeGatilho
            )
            return ResultadoDeSalvamento.INVALIDO
        }

        val gatilho = (resultadoDoGatilho as ValidadorDeGatilhos.Resultado.Valido).gatilho
        val base = Comando(
            identificador = atual.identificador.orEmpty(),
            gatilho = gatilho,
            nome = atual.nome.trim(),
            corpo = atual.corpo,
            ativo = atual.ativo,
            favorito = atual.favorito,
            confirmarAntesDeExpandir = atual.confirmarAntesDeExpandir,
            criadoEm = original?.criadoEm ?: 0L
        )
        if (atual.identificador == null) {
            val guardado = repositorio.adicionar(base)
            _estado.value = atual.copy(
                identificador = guardado.identificador,
                nome = guardado.nome,
                gatilho = guardado.gatilho,
                erroDeNome = false,
                erroDeCorpo = false,
                erroDeGatilho = null
            )
        } else {
            repositorio.atualizar(base)
            _estado.value = atual.copy(
                nome = base.nome,
                gatilho = gatilho,
                erroDeNome = false,
                erroDeCorpo = false,
                erroDeGatilho = null
            )
        }
        return ResultadoDeSalvamento.SALVO
    }
}
