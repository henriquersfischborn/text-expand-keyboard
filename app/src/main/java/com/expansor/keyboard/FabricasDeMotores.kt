package com.expansor.keyboard

import android.content.Context
import com.expansor.keyboard.core.lang.ModeloDeFrasesPessoais
import com.expansor.keyboard.core.lang.ProvedorDeLexico
import com.expansor.keyboard.core.store.RepositorioDeDicionarioPessoal
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecao
import com.expansor.keyboard.core.suggest.MotorDeAutocorrecaoPorPolitica
import com.expansor.keyboard.core.suggest.ProvedorDeCorretorDoSistema
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoes
import com.expansor.keyboard.core.suggest.ProvedorDeSugestoesDoMotor

/**
 * Ponto de montagem (wiring) dos motores de sugestão e de autocorreção.
 *
 * As implementações dos motores vivem em `core/suggest` e são Kotlin puro operando sobre um
 * `Lexico`; este arquivo é o único lugar que sabe construí-las, o que mantém o [ContainerDoApp]
 * livre de detalhes de framework e torna os motores trivialmente substituíveis nos testes.
 */
object FabricaDeProvedorDeSugestoes {
    /**
     * @param frasesPessoais o modelo de frases do usuário, ou null quando o aprendizado está
     *   desligado — que é como a opção "desligar" chega ao motor: um provedor, e não um valor, para
     *   que mudar a configuração valha sem reconstruir o teclado.
     */
    fun criar(
        lexico: ProvedorDeLexico,
        dicionarioPessoal: RepositorioDeDicionarioPessoal,
        frasesPessoais: () -> ModeloDeFrasesPessoais? = { null }
    ): ProvedorDeSugestoes = ProvedorDeSugestoesDoMotor(
        lexico = { lexico.lexico() },
        palavrasPessoais = { dicionarioPessoal.palavras.value },
        frasesPessoais = frasesPessoais
    )
}

object FabricaDeMotorDeAutocorrecao {
    /**
     * @param prefixoDeComando um provedor, não um valor: o usuário pode mudar o prefixo nas
     *   Configurações e este motor é criado uma única vez por processo.
     * @param contexto um provedor pelo mesmo motivo: a regra de contexto tem interruptor próprio.
     */
    fun criar(
        lexico: ProvedorDeLexico,
        dicionarioPessoal: RepositorioDeDicionarioPessoal,
        prefixoDeComando: () -> String = { "/" },
        contexto: () -> Boolean = { true }
    ): MotorDeAutocorrecao = MotorDeAutocorrecaoPorPolitica(
        lexico = { lexico.lexico() },
        palavrasPessoais = { dicionarioPessoal.palavras.value },
        prefixoDeComando = prefixoDeComando,
        contextoAtivo = contexto
    )
}

/**
 * O suplemento opcional de corretor ortográfico do sistema.
 *
 * Envolvido deste jeito para que um aparelho sem serviço de corretor (ou com um que falhe) degrade
 * para "não disponível" em vez de quebrar a digitação: este é um suplemento ao motor local, nunca
 * uma dependência.
 */
class SuporteAoCorretorDoSistema(context: Context) {
    private val provedor: ProvedorDeCorretorDoSistema by lazy { ProvedorDeCorretorDoSistema(context) }

    val estaDisponivel: Boolean
        get() = runCatching { provedor.estaDisponivel() }.getOrDefault(false)

    fun solicitarSugestoes(
        palavra: String,
        localidade: java.util.Locale,
        aoReceberResultado: (List<String>) -> Unit
    ) {
        runCatching {
            provedor.solicitarSugestoes(palavra, localidade, aoReceberResultado = aoReceberResultado)
        }
    }

    fun fechar() {
        runCatching { provedor.fechar() }
    }
}
