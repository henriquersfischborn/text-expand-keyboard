package com.expansor.keyboard.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.ContainerDoApp
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.ui.screens.TelaDeBackup
import com.expansor.keyboard.ui.screens.TelaDeComandos
import com.expansor.keyboard.ui.screens.TelaDeConfiguracoes
import com.expansor.keyboard.ui.screens.TelaDeDicionario
import com.expansor.keyboard.ui.screens.TelaDeEdicaoDeComando
import com.expansor.keyboard.ui.screens.TelaDeInicio
import com.expansor.keyboard.ui.screens.TelaDeIntegracao
import com.expansor.keyboard.ui.theme.TemaDoAplicativoExpansor
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeConfiguracoes

/**
 * O aplicativo de gestão: estado do teclado, comandos, configurações, dicionário pessoal, backup
 * e integração.
 *
 * O teclado abre esta atividade diretamente em uma tela através de [EXTRA_TELA]. Os dois
 * caminhos de entrega são respeitados:
 *
 *  * início frio — [onCreate] lê o extra (um `savedInstanceState` não nulo significa recriação,
 *    não lançamento, então a intent nunca é reexecutada e a tela volta do `rememberSaveable`);
 *  * atividade já viva — [onNewIntent], que também chama [setIntent] para que `getIntent()` nunca
 *    relate depois um pedido de navegação obsoleto.
 *
 * `singleTask` no manifesto é o que torna o segundo caminho alcançável em qualquer situação: um
 * relançamento comum (`FLAG_ACTIVITY_NEW_TASK` para uma atividade já aberta) traz a tarefa para a
 * frente *sem* entregar a intent no modo de lançamento padrão — com `singleTask` o Android a
 * encaminha para a instância viva. O código em si não depende disso: uma instância criada de
 * qualquer forma ainda recebe o extra por [onCreate]. A navegação em si é um [Navegador] guardado
 * em `rememberSaveable`, e é por isso que uma mudança de configuração restaura exatamente a
 * pilha de telas.
 */
class AtividadePrincipal : ComponentActivity() {

    /** Tela pedida por uma intent, `null` quando não há nenhuma. */
    private var telaSolicitada by mutableStateOf<Tela?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            telaSolicitada = telaAPartirDoExtra(intent?.getStringExtra(EXTRA_TELA))
        }
        val container = (application as AplicativoExpansor).container
        setContent {
            val configuracoes by container.configuracoes.configuracoes.collectAsStateWithLifecycle()
            TemaDoAplicativoExpansor(
                modoDeTema = configuracoes.modoDeTema,
                destaque = configuracoes.paletaDeDestaque
            ) {
                RaizDoExpansor(
                    container = container,
                    configuracoes = configuracoes,
                    telaSolicitada = telaSolicitada,
                    aoTratarSolicitacao = { telaSolicitada = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        telaAPartirDoExtra(intent.getStringExtra(EXTRA_TELA))?.let { telaSolicitada = it }
    }

    companion object {
        /**
         * Contrato com o teclado (`TecladoExpansor.openManagementApp`): ele inicia
         * `Intent(context, AtividadePrincipal::class.java).putExtra(EXTRA_TELA, <valor>)` com
         * `FLAG_ACTIVITY_NEW_TASK`. Valores desconhecidos caem no Início.
         */
        const val EXTRA_TELA = "com.expansor.keyboard.extra.SCREEN"

        const val EXTRA_TELA_CONFIGURACOES = "settings"
        const val EXTRA_TELA_COMANDOS = "commands"
        const val EXTRA_TELA_BACKUP = "backup"
        const val EXTRA_TELA_DICIONARIO = "dictionary"
        const val EXTRA_TELA_INTEGRACAO = "onboarding"

        /** Traduz o extra de intent do teclado; `null` significa "nenhum pedido". */
        fun telaAPartirDoExtra(valor: String?): Tela? = when (valor) {
            null -> null
            EXTRA_TELA_CONFIGURACOES -> Tela.Configuracoes
            EXTRA_TELA_COMANDOS -> Tela.Comandos
            EXTRA_TELA_BACKUP -> Tela.Backup
            EXTRA_TELA_DICIONARIO -> Tela.Dicionario
            EXTRA_TELA_INTEGRACAO -> Tela.Integracao
            else -> Tela.Inicio
        }
    }
}

/**
 * Raiz da árvore Compose: um `when` sobre a [Tela] atual mais um [BackHandler] que desempilha a
 * pilha em memória antes de deixar o sistema fechar a atividade.
 */
@Composable
private fun RaizDoExpansor(
    container: ContainerDoApp,
    configuracoes: Configuracoes,
    telaSolicitada: Tela?,
    aoTratarSolicitacao: () -> Unit
) {
    val navegador = rememberSaveable(saver = Navegador.SalvadorDaPilha) {
        Navegador(
            listOf(if (configuracoes.integracaoConcluida) Tela.Inicio else Tela.Integracao)
        )
    }

    // Uma tela pedida pela intent do teclado é aplicada uma única vez, por cima do Início.
    LaunchedEffect(telaSolicitada) {
        val solicitada = telaSolicitada ?: return@LaunchedEffect
        navegador.reiniciarPara(Tela.Inicio)
        if (solicitada != Tela.Inicio) navegador.empilhar(solicitada)
        aoTratarSolicitacao()
    }

    BackHandler(enabled = navegador.podeVoltar) { navegador.desempilhar() }

    val modeloDeVisaoDeConfiguracoes: ModeloDeVisaoDeConfiguracoes = viewModel()
    val abrirEditor: (String?) -> Unit = { identificador ->
        navegador.empilhar(Tela.EdicaoDeComando(identificador, System.nanoTime()))
    }

    when (val tela = navegador.atual) {
        Tela.Inicio -> TelaDeInicio(
            aoAbrirComandos = { navegador.empilhar(Tela.Comandos) },
            aoAbrirConfiguracoes = { navegador.empilhar(Tela.Configuracoes) },
            aoAbrirBackup = { navegador.empilhar(Tela.Backup) },
            aoAbrirDicionario = { navegador.empilhar(Tela.Dicionario) },
            aoAbrirIntegracao = { navegador.empilhar(Tela.Integracao) }
        )

        Tela.Comandos -> TelaDeComandos(
            aoVoltar = { navegador.desempilhar() },
            aoEditar = abrirEditor
        )

        is Tela.EdicaoDeComando -> TelaDeEdicaoDeComando(
            identificadorDoComando = tela.identificadorDoComando,
            sessao = tela.sessao,
            aoVoltar = { navegador.desempilhar() },
            aoSalvar = { navegador.desempilhar() }
        )

        Tela.Configuracoes -> TelaDeConfiguracoes(aoVoltar = { navegador.desempilhar() })

        Tela.Dicionario -> TelaDeDicionario(aoVoltar = { navegador.desempilhar() })

        Tela.Backup -> TelaDeBackup(aoVoltar = { navegador.desempilhar() })

        Tela.Integracao -> TelaDeIntegracao(
            aoConcluir = {
                modeloDeVisaoDeConfiguracoes.atualizar { it.copy(integracaoConcluida = true) }
                navegador.reiniciarPara(Tela.Inicio)
            },
            aoCriarComando = { abrirEditor(null) },
            aoPular = {
                // Pular também grava a marca: o assistente continua alcançável pelo cartão da
                // tela de Início, mas nunca bloqueia um lançamento que o usuário não pediu.
                modeloDeVisaoDeConfiguracoes.atualizar { it.copy(integracaoConcluida = true) }
                navegador.reiniciarPara(Tela.Inicio)
            }
        )
    }
}
