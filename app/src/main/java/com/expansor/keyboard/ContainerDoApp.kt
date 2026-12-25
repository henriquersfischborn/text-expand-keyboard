package com.expansor.keyboard

import android.content.Context
import com.expansor.keyboard.core.clipboard.AreaDeTransferencia
import com.expansor.keyboard.core.emoji.OrigemDeEmoji
import com.expansor.keyboard.core.emoji.RepositorioDeEmoji
import com.expansor.keyboard.core.lang.ProvedorDeLexico
import com.expansor.keyboard.core.store.RepositorioDeComandos
import com.expansor.keyboard.core.store.RepositorioDeConfiguracoes
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import com.expansor.keyboard.core.store.RepositorioDeFrasesPessoais
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecao
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Container de dependências montado à mão (sem framework de injeção: o grafo tem poucos objetos).
 *
 * Uma instância por processo, criada por [AplicativoExpansor]. Tanto o serviço de IME quanto as
 * telas em Compose leem dele, e é justamente isso que faz uma edição no aplicativo de gestão
 * aparecer imediatamente no teclado — são literalmente os mesmos StateFlows.
 */
class ContainerDoApp(context: Context) {

    private val contextoDoApp: Context = context.applicationContext

    /** Escopo de vida longa para armazenamento e trabalho dos motores; nunca usado para UI. */
    val escopoDoApp: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val configuracoes: RepositorioDeConfiguracoes by lazy {
        RepositorioDeConfiguracoes(contextoDoApp, escopoDoApp)
    }

    val comandos: RepositorioDeComandos by lazy { RepositorioDeComandos(contextoDoApp, escopoDoApp) }

    val dicionarioPessoal: RepositorioDeDicionarioPessoal by lazy {
        RepositorioDeDicionarioPessoal(contextoDoApp, escopoDoApp)
    }

    /** Conhecimento de palavras (pt-BR + inglês), carregado dos assets do APK no primeiro uso. */
    val lexico: ProvedorDeLexico by lazy {
        ProvedorDeLexico(contextoDoApp, escopoDoApp, dicionarioPessoal)
    }

    /**
     * As frases de duas palavras que o usuário escreve com frequência (`oi` -> `bom`).
     *
     * É o análogo do "histórico pessoal" dos teclados grandes, reduzido ao mínimo que prevê a
     * próxima palavra: pares de palavras e sua contagem, no aparelho, apagáveis em um toque. Ver
     * `core/store/RepositorioDeFrasesPessoais`.
     */
    val frasesPessoais: RepositorioDeFrasesPessoais by lazy {
        RepositorioDeFrasesPessoais(contextoDoApp, escopoDoApp)
    }

    /** Sugestões exibidas na faixa. */
    val motorDeSugestoes: ProvedorDeSugestoes by lazy {
        FabricaDeProvedorDeSugestoes.criar(lexico, dicionarioPessoal) {
            // Desligar o aprendizado também desliga o uso do que já foi aprendido: a opção diz
            // "não use o que eu escrevo", e continuar prevendo com os dados antigos seria o
            // contrário disso.
            if (configuracoes.atual.aprenderFrasesPessoais) frasesPessoais.modelo else null
        }
    }

    /** Política de autocorreção aplicada quando uma palavra é confirmada. */
    val motorDeAutocorrecao: MotorDeAutocorrecao by lazy {
        FabricaDeMotorDeAutocorrecao.criar(
            lexico,
            dicionarioPessoal,
            prefixoDeComando = { configuracoes.atual.prefixoDeComando },
            contexto = { configuracoes.atual.correcaoPeloContexto }
        )
    }

    /** Suplemento opcional: o corretor ortográfico do próprio aparelho (API oficial TextServicesManager). */
    val corretorDoSistema: SuporteAoCorretorDoSistema by lazy {
        SuporteAoCorretorDoSistema(contextoDoApp)
    }

    /** Histórico da área de transferência (apenas em memória). */
    val areaDeTransferencia: AreaDeTransferencia by lazy { AreaDeTransferencia(contextoDoApp) }

    /** Catálogo de emojis e recentes, carregado de `assets/emoji/emojis.json` no primeiro uso. */
    val repositorioDeEmoji: RepositorioDeEmoji by lazy {
        RepositorioDeEmoji(OrigemDeEmoji.aPartirDosAssets(contextoDoApp), escopoDoApp)
    }
}
