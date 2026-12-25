package com.expansor.keyboard.core.clipboard

import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Uma entrada da área de transferência mantida em memória enquanto o teclado está na tela. */
data class ItemCopiado(
    val texto: String,
    val instante: Long
)

/**
 * Histórico da área de transferência para o painel de cópias do teclado.
 *
 * Política de privacidade (deliberada, documentada em PRIVACY.md):
 *  * a área de transferência é lida **apenas enquanto o teclado está visível** e só quando o
 *    usuário pede o painel — nunca em segundo plano, nunca por temporizador;
 *  * as entradas vivem **somente em memória** e desaparecem quando o processo do teclado morre;
 *  * a entrada mais nova nunca é duplicada, e a lista é limitada a [MAXIMO_DE_ITENS];
 *  * nada é gravado em disco, registrado em log ou enviado a lugar nenhum.
 */
class AreaDeTransferencia(private val contexto: Context) {

    private val _itens = MutableStateFlow<List<ItemCopiado>>(emptyList())
    val itens: StateFlow<List<ItemCopiado>> = _itens.asStateFlow()

    private var observador: ClipboardManager.OnPrimaryClipChangedListener? = null
    private val areaDeTransferenciaDoSistema: ClipboardManager? =
        contexto.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    /** Começa a escutar as cópias feitas enquanto o teclado está visível. */
    fun iniciarObservacao() {
        val gerenciador = areaDeTransferenciaDoSistema ?: return
        if (observador != null) return
        val ouvinte = ClipboardManager.OnPrimaryClipChangedListener { capturarAtual() }
        observador = ouvinte
        runCatching { gerenciador.addPrimaryClipChangedListener(ouvinte) }
        capturarAtual()
    }

    fun pararObservacao() {
        val ouvinte = observador ?: return
        observador = null
        runCatching { areaDeTransferenciaDoSistema?.removePrimaryClipChangedListener(ouvinte) }
    }

    /** Lê o conteúdo principal atual da área de transferência, se a plataforma permitir. */
    fun capturarAtual() {
        val gerenciador = areaDeTransferenciaDoSistema ?: return
        val conteudo = runCatching { gerenciador.primaryClip }.getOrNull() ?: return
        if (conteudo.itemCount == 0) return
        val texto = runCatching { conteudo.getItemAt(0)?.coerceToText(contexto)?.toString() }.getOrNull()
        if (texto.isNullOrBlank()) return
        if (texto.length > TAMANHO_MAXIMO_DO_TEXTO) return
        adicionar(texto)
    }

    private fun adicionar(texto: String) {
        val atuais = _itens.value
        if (atuais.firstOrNull()?.texto == texto) return
        val proximos = buildList {
            add(ItemCopiado(texto, System.currentTimeMillis()))
            atuais.filterNot { it.texto == texto }.take(MAXIMO_DE_ITENS - 1).forEach { add(it) }
        }
        _itens.value = proximos
    }

    /** Entrada manual: permite ao usuário guardar algo que copiou antes de abrir o teclado. */
    fun adicionarManual(texto: String) {
        if (texto.isBlank()) return
        adicionar(texto)
    }

    fun limpar() {
        _itens.value = emptyList()
    }

    fun remover(item: ItemCopiado) {
        _itens.value = _itens.value.filterNot { it.instante == item.instante && it.texto == item.texto }
    }

    companion object {
        const val MAXIMO_DE_ITENS = 20
        private const val TAMANHO_MAXIMO_DO_TEXTO = 4000
    }
}
