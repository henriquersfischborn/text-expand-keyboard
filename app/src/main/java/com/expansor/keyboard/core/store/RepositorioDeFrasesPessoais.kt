package com.expansor.keyboard.core.store

import android.content.Context
import com.expansor.keyboard.core.lang.ModeloDeFrasesPessoais
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Guarda no aparelho as sequências de duas palavras que o usuário escreve com frequência, para que
 * o teclado possa prever a próxima palavra da frase (`oi` -> `bom`).
 *
 * **O que é gravado:** pares de palavras vizinhas e quantas vezes cada par apareceu. Nada mais —
 * nenhuma frase inteira, nenhuma ordem além do par, nenhuma data, nenhum campo de origem. É o
 * mínimo necessário para prever, e é o que permite apagar tudo de uma vez em Configurações →
 * Dicionário pessoal, sem deixar rastro do texto que passou por ali.
 *
 * **Quando não é gravado:** campo de senha ou marcado como "sem sugestões", campo com
 * `IME_FLAG_NO_PERSONALIZED_LEARNING` (modo incógnito do app), campo numérico, e sempre que
 * `Configuracoes.aprenderFrasesPessoais` estiver desligado. Quem decide é [MotorDeDigitacao] pelo
 * perfil do campo e pelas configurações; este repositório só obedece.
 *
 * Formato em disco (`filesDir/frases_pessoais.tsv`), uma linha por par:
 *
 * ```
 * oi<TAB>bom<TAB>7
 * ```
 *
 * Gravação atrasada: o arquivo é reescrito no máximo uma vez a cada [INTERVALO_DE_GRAVACAO_MS] e
 * também quando o campo é abandonado ([descarregar]). Escrever a cada palavra seria E/S de disco no
 * caminho da digitação — o mesmo motivo que fez o dicionário pessoal usar um instantâneo só.
 */
class RepositorioDeFrasesPessoais(
    contexto: Context,
    private val escopo: CoroutineScope
) {
    private val arquivo = File(contexto.filesDir, NOME_DO_ARQUIVO)

    /** O modelo em memória; é ele que a faixa consulta a cada tecla. */
    val modelo = ModeloDeFrasesPessoais()

    private val trava = Any()
    private var revisao = 0
    private var gravacaoAgendada: Job? = null

    init {
        // Fora da thread principal: o IME constrói este objeto enquanto está iniciando.
        escopo.launch {
            val carregados = carregar()
            synchronized(trava) {
                // Só o que veio do disco entra se ninguém tiver aprendido nada ainda: uma palavra
                // digitada durante a leitura não pode ser apagada por ela.
                if (revisao == 0) modelo.substituir(carregados)
            }
        }
    }

    /** As palavras que costumam vir depois de [anterior], as mais frequentes primeiro. */
    fun preverDepois(anterior: String?, limite: Int): List<String> = modelo.preverDepois(anterior, limite)

    /** Quantas vezes [seguinte] veio depois de [anterior]; 0 quando nunca veio. */
    fun contagem(anterior: String?, seguinte: String?): Int = modelo.contagem(anterior, seguinte)

    /** Quantidade de pares aprendidos (diagnóstico e tela de configurações). */
    val quantidadeDePares: Int get() = modelo.tamanho

    /**
     * Registra que [seguinte] foi escrito logo depois de [anterior]. Devolve falso quando o par não
     * é aprendizável (palavra de uma letra, número, pontuação).
     */
    fun registrar(anterior: String?, seguinte: String?): Boolean {
        val aceito = synchronized(trava) {
            if (!modelo.registrar(anterior, seguinte)) return false
            revisao++
            true
        }
        if (aceito) agendarGravacao()
        return aceito
    }

    /** Esquece tudo (Configurações → Dicionário pessoal → apagar frases aprendidas). */
    fun limpar() {
        synchronized(trava) {
            modelo.limpar()
            revisao++
        }
        gravarAgora()
    }

    /** Grava o que estiver pendente. Chamado quando o campo é abandonado. */
    fun descarregar() {
        if (synchronized(trava) { revisao } > 0) gravarAgora()
    }

    private fun agendarGravacao() {
        synchronized(trava) {
            if (gravacaoAgendada != null) return
            gravacaoAgendada = escopo.launch {
                delay(INTERVALO_DE_GRAVACAO_MS)
                synchronized(trava) { gravacaoAgendada = null }
                gravarAgora()
            }
        }
    }

    private fun gravarAgora() {
        synchronized(trava) {
            gravacaoAgendada?.cancel()
            gravacaoAgendada = null
        }
        val texto = modelo.paraTexto()
        val revisaoGravada = synchronized(trava) { revisao }
        escopo.launch {
            // Só o instantâneo mais novo pode chegar ao disco; um já superado é descartado.
            val desejado = { synchronized(trava) { revisaoGravada >= revisao } }
            if (!ArquivosAtomicos.gravarTexto(arquivo, texto, desejado)) {
                ArquivosAtomicos.gravarTexto(arquivo, texto, desejado)
            }
        }
    }

    private fun carregar(): List<ModeloDeFrasesPessoais.ParDePalavras> {
        val bruto = try {
            ArquivosAtomicos.lerTexto(arquivo)
        } catch (_: Throwable) {
            null
        } ?: return emptyList()
        return ModeloDeFrasesPessoais.deTexto(bruto)
    }

    private companion object {
        const val NOME_DO_ARQUIVO = "frases_pessoais.tsv"

        /** Grava no máximo uma vez a cada 4 s enquanto o usuário digita. */
        const val INTERVALO_DE_GRAVACAO_MS = 4_000L
    }
}
