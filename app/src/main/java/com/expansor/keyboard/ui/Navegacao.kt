package com.expansor.keyboard.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Todos os destinos do aplicativo de gestão.
 *
 * A navegação é feita à mão de propósito (uma interface selada + uma lista de estado salva com
 * `rememberSaveable`) em vez de puxar o `navigation-compose`: o aplicativo tem sete destinos
 * planos, sem deep links e sem argumentos além de um identificador de comando, então uma
 * biblioteca só acrescentaria uma dependência e um grafo sem necessidade.
 */
sealed interface Tela {

    data object Inicio : Tela

    data object Comandos : Tela

    /**
     * [identificadorDoComando] `null` cria um comando novo. [sessao] é um token por visita: o
     * modelo de visão do editor é indexado por ele, então sair e voltar ao editor começa com um
     * formulário limpo, enquanto uma rotação mantém o mesmo modelo de visão (e, portanto, as
     * edições não salvas).
     */
    data class EdicaoDeComando(
        val identificadorDoComando: String? = null,
        val sessao: Long = 0L
    ) : Tela

    data object Configuracoes : Tela

    data object Dicionario : Tela

    data object Backup : Tela

    data object Integracao : Tela
}

private const val CHAVE_INICIO = "home"
private const val CHAVE_COMANDOS = "commands"
private const val CHAVE_EDICAO = "edit:"
private const val CHAVE_CONFIGURACOES = "settings"
private const val CHAVE_DICIONARIO = "dictionary"
private const val CHAVE_BACKUP = "backup"
private const val CHAVE_INTEGRACAO = "onboarding"

internal fun Tela.paraChave(): String = when (this) {
    Tela.Inicio -> CHAVE_INICIO
    Tela.Comandos -> CHAVE_COMANDOS
    is Tela.EdicaoDeComando -> "$CHAVE_EDICAO$sessao:${identificadorDoComando ?: ""}"
    Tela.Configuracoes -> CHAVE_CONFIGURACOES
    Tela.Dicionario -> CHAVE_DICIONARIO
    Tela.Backup -> CHAVE_BACKUP
    Tela.Integracao -> CHAVE_INTEGRACAO
}

internal fun telaAPartirDaChave(chave: String): Tela = when {
    chave == CHAVE_INICIO -> Tela.Inicio
    chave == CHAVE_COMANDOS -> Tela.Comandos
    chave.startsWith(CHAVE_EDICAO) -> {
        val resto = chave.removePrefix(CHAVE_EDICAO)
        val separador = resto.indexOf(':')
        if (separador < 0) {
            Tela.EdicaoDeComando(resto.ifEmpty { null })
        } else {
            val sessao = resto.substring(0, separador).toLongOrNull() ?: 0L
            val identificador = resto.substring(separador + 1)
            Tela.EdicaoDeComando(identificador.ifEmpty { null }, sessao)
        }
    }
    chave == CHAVE_CONFIGURACOES -> Tela.Configuracoes
    chave == CHAVE_DICIONARIO -> Tela.Dicionario
    chave == CHAVE_BACKUP -> Tela.Backup
    chave == CHAVE_INTEGRACAO -> Tela.Integracao
    else -> Tela.Inicio
}

/**
 * Uma pilha de navegação minúscula que sobrevive à morte do processo e a mudanças de
 * configuração.
 *
 * A lista é uma [SnapshotStateList], então ler [atual] ou [podeVoltar] dentro de um composable
 * dispara recomposição exatamente quando a pilha muda.
 */
class Navegador(inicial: List<Tela> = listOf(Tela.Inicio)) {

    private val pilha: SnapshotStateList<Tela> = mutableStateListOf<Tela>().apply {
        addAll(if (inicial.isEmpty()) listOf(Tela.Inicio) else inicial)
    }

    val atual: Tela get() = pilha.last()

    val podeVoltar: Boolean get() = pilha.size > 1

    val profundidade: Int get() = pilha.size

    fun empilhar(tela: Tela) {
        if (pilha.last() != tela) pilha.add(tela)
    }

    fun desempilhar(): Boolean {
        if (pilha.size <= 1) return false
        pilha.removeAt(pilha.lastIndex)
        return true
    }

    /** Substitui o destino atual (usado quando o editor salva e não deve ser revisitado). */
    fun substituir(tela: Tela) {
        pilha[pilha.lastIndex] = tela
    }

    /** Limpa a pilha inteira e recomeça (usado quando a integração termina). */
    fun reiniciarPara(tela: Tela) {
        pilha.clear()
        pilha.add(tela)
    }

    fun chaves(): List<String> = pilha.map { it.paraChave() }

    companion object {
        fun restaurar(chaves: List<String>): Navegador =
            Navegador(if (chaves.isEmpty()) listOf(Tela.Inicio) else chaves.map { telaAPartirDaChave(it) })

        /** Salva a pilha como uma lista de chaves estáveis, para sobreviver à morte do processo. */
        val SalvadorDaPilha: Saver<Navegador, Any> = listSaver(
            save = { it.chaves() },
            restore = { Navegador.restaurar(it) }
        )
    }
}
