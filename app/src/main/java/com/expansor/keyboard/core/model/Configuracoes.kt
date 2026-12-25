package com.expansor.keyboard.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Idioma da interface do teclado. */
enum class Idioma(val etiqueta: String, val nomeDeExibicao: String) {
    PT_BR("pt_BR", "Português"),
    EN("en_US", "English");

    companion object {
        fun aPartirDaEtiqueta(etiqueta: String?): Idioma =
            if (etiqueta != null && etiqueta.replace('-', '_').lowercase().startsWith("en")) EN else PT_BR
    }
}

/** Aparência clara/escura/sistema da superfície do teclado. */
@Serializable
enum class ModoDeTema {
    @SerialName("SYSTEM")
    SISTEMA,

    @SerialName("LIGHT")
    CLARO,

    @SerialName("DARK")
    ESCURO;

    companion object {
        /**
         * Converte o texto gravado em disco (DataStore) no modo de tema correspondente.
         *
         * Aceita o nome novo (`SISTEMA`, `CLARO`, `ESCURO`) e o nome antigo (`SYSTEM`, `LIGHT`,
         * `DARK`), porque instalações anteriores gravaram os nomes em inglês. Qualquer valor
         * desconhecido ou nulo cai no padrão [SISTEMA].
         */
        fun deTextoArmazenado(texto: String?): ModoDeTema = when (texto?.trim()?.uppercase()) {
            "SISTEMA", "SYSTEM" -> SISTEMA
            "CLARO", "LIGHT" -> CLARO
            "ESCURO", "DARK" -> ESCURO
            else -> SISTEMA
        }
    }
}

/**
 * Presets de altura do teclado. Os valores são a altura total em dp, incluindo a barra de ferramentas e a faixa de sugestões.
 *
 * Cada preset subiu 10 dp quando a faixa de sugestões passou de 30 dp para 40 dp
 * (`TecladoExpansor.ALTURA_DA_FAIXA_DP`): assim a **área das teclas** — a que foi calibrada pelas
 * capturas de tela da referência, 224 dp no preset compacto — não encolheu um pixel.
 */
@Serializable
enum class AlturaDoTeclado(val alturaDp: Int, val rotulo: String) {
    @SerialName("COMPACT")
    COMPACTO(298, "Compacto"),

    @SerialName("SMALL")
    PEQUENO(320, "Pequeno"),

    @SerialName("MEDIUM")
    MEDIO(342, "Médio"),

    @SerialName("TALL")
    ALTO(366, "Alto"),

    @SerialName("EXTRA")
    EXTRA_ALTO(394, "Extra alto");

    companion object {
        /**
         * Converte o texto gravado em disco na altura de teclado correspondente.
         *
         * Aceita o nome novo (`COMPACTO`, `PEQUENO`, `MEDIO`, `ALTO`, `EXTRA_ALTO`) e o nome
         * antigo (`COMPACT`, `SMALL`, `MEDIUM`, `TALL`, `EXTRA`), porque instalações anteriores
         * gravaram os nomes em inglês. Valor desconhecido ou nulo cai no padrão [COMPACTO].
         */
        fun deTextoArmazenado(texto: String?): AlturaDoTeclado = when (texto?.trim()?.uppercase()) {
            "COMPACTO", "COMPACT" -> COMPACTO
            "PEQUENO", "SMALL" -> PEQUENO
            "MEDIO", "MEDIUM" -> MEDIO
            "ALTO", "TALL" -> ALTO
            "EXTRA_ALTO", "EXTRA" -> EXTRA_ALTO
            else -> COMPACTO
        }
    }
}

/** Paleta de destaque original; cada entrada define os pares de destaque usados pelo teclado e pelo app. */
@Serializable
enum class PaletaDeDestaque(val rotulo: String) {
    @SerialName("MINT")
    MENTA("Menta"),

    @SerialName("VIOLET")
    VIOLETA("Violeta"),

    @SerialName("OCEAN")
    OCEANO("Oceano"),

    @SerialName("AMBER")
    AMBAR("Âmbar"),

    @SerialName("ROSE")
    ROSA("Rosa"),

    @SerialName("GRAPHITE")
    GRAFITE("Grafite");

    companion object {
        /**
         * Converte o texto gravado em disco na paleta de destaque correspondente.
         *
         * Aceita o nome novo (`MENTA`, `VIOLETA`, `OCEANO`, `AMBAR`, `ROSA`, `GRAFITE`) e o nome
         * antigo (`MINT`, `VIOLET`, `OCEAN`, `AMBER`, `ROSE`, `GRAPHITE`), porque instalações
         * anteriores gravaram os nomes em inglês. Valor desconhecido ou nulo cai no padrão
         * [VIOLETA].
         */
        fun deTextoArmazenado(texto: String?): PaletaDeDestaque = when (texto?.trim()?.uppercase()) {
            "MENTA", "MINT" -> MENTA
            "VIOLETA", "VIOLET" -> VIOLETA
            "OCEANO", "OCEAN" -> OCEANO
            "AMBAR", "AMBER" -> AMBAR
            "ROSA", "ROSE" -> ROSA
            "GRAFITE", "GRAPHITE" -> GRAFITE
            else -> VIOLETA
        }
    }
}

/** Quão ousado o motor de autocorreção pode ser. */
@Serializable
enum class NivelDeAutocorrecao(val rotulo: String) {
    /** Nunca substitui automaticamente; apenas oferece sugestões. */
    @SerialName("OFF")
    DESLIGADA("Desligada"),

    /** Substitui apenas quando a palavra digitada é desconhecida e a candidata é claramente melhor. */
    @SerialName("MODERATE")
    MODERADA("Moderada"),

    /** Também corrige prováveis erros de toque e erros frequentes de acentuação. */
    @SerialName("AGGRESSIVE")
    AGRESSIVA("Agressiva");

    companion object {
        /**
         * Converte o texto gravado em disco no nível de autocorreção correspondente.
         *
         * Aceita o nome novo (`DESLIGADA`, `MODERADA`, `AGRESSIVA`) e o nome antigo (`OFF`,
         * `MODERATE`, `AGGRESSIVE`), porque instalações anteriores gravaram os nomes em inglês.
         * Valor desconhecido ou nulo cai no padrão [MODERADA].
         */
        fun deTextoArmazenado(texto: String?): NivelDeAutocorrecao = when (texto?.trim()?.uppercase()) {
            "DESLIGADA", "OFF" -> DESLIGADA
            "MODERADA", "MODERATE" -> MODERADA
            "AGRESSIVA", "AGGRESSIVE" -> AGRESSIVA
            else -> MODERADA
        }
    }
}

/** O que acontece quando um comando completo é digitado. */
@Serializable
enum class AtivacaoDeComando(val rotulo: String) {
    /** Mostra um chip de confirmação; expande apenas depois que o usuário toca nele. Padrão. */
    @SerialName("CONFIRM")
    CONFIRMAR("Confirmar"),

    /** Expande assim que o gatilho fica completo (seguido de espaço/pontuação/enter). */
    @SerialName("AUTOMATIC")
    AUTOMATICA("Automática");

    companion object {
        /**
         * Converte o texto gravado em disco na ativação de comando correspondente.
         *
         * Aceita o nome novo (`CONFIRMAR`, `AUTOMATICA`) e o nome antigo (`CONFIRM`,
         * `AUTOMATIC`), porque instalações anteriores gravaram os nomes em inglês. Valor
         * desconhecido ou nulo cai no padrão [CONFIRMAR].
         */
        fun deTextoArmazenado(texto: String?): AtivacaoDeComando = when (texto?.trim()?.uppercase()) {
            "CONFIRMAR", "CONFIRM" -> CONFIRMAR
            "AUTOMATICA", "AUTOMATIC" -> AUTOMATICA
            else -> CONFIRMAR
        }
    }
}

/**
 * Todas as preferências visíveis ao usuário do teclado.
 *
 * Um único objeto imutável, persistido chave a chave no DataStore e exposto como StateFlow. O
 * IME lê [com.expansor.keyboard.core.store.RepositorioDeConfiguracoes.atual] a cada início de
 * entrada, então uma mudança de configuração é percebida na próxima vez que o teclado aparece.
 *
 * Cada campo renomeado carrega `@SerialName` com o nome antigo: o JSON de backup gravado por
 * versões anteriores continua legível depois desta renomeação.
 */
@Serializable
data class Configuracoes(
    // ---- aparência ----
    @SerialName("themeMode") val modoDeTema: ModoDeTema = ModoDeTema.SISTEMA,
    @SerialName("accent") val paletaDeDestaque: PaletaDeDestaque = PaletaDeDestaque.VIOLETA,
    @SerialName("keyboardHeight") val alturaDoTeclado: AlturaDoTeclado = AlturaDoTeclado.COMPACTO,
    @SerialName("numberRow") val linhaDeNumeros: Boolean = true,
    @SerialName("keyBorders") val bordasDasTeclas: Boolean = false,
    @SerialName("keyPreview") val previaDeTecla: Boolean = true,
    @SerialName("showSuggestionStrip") val mostrarFaixaDeSugestoes: Boolean = true,
    @SerialName("showToolbar") val mostrarBarraDeFerramentas: Boolean = true,

    // ---- retorno sensorial ----
    @SerialName("hapticsEnabled") val vibracaoAtiva: Boolean = true,
    // 1..4, mapeado para HapticFeedbackConstants / amplitude de VibrationEffect
    @SerialName("hapticStrength") val intensidadeDaVibracao: Int = 2,
    @SerialName("soundEnabled") val somAtivo: Boolean = false,

    // ---- gestos ----
    @SerialName("doubleSpacePeriod") val pontoComEspacoDuplo: Boolean = true,
    @SerialName("spaceCursorMove") val moverCursorComEspaco: Boolean = true,
    @SerialName("autoCapitalize") val capitalizacaoAutomatica: Boolean = true,
    @SerialName("smartPunctuation") val pontuacaoInteligente: Boolean = true,

    // ---- idioma / sugestões ----
    @SerialName("primaryLanguage") val idiomaPrincipal: Idioma = Idioma.PT_BR,
    @SerialName("bilingualSuggestions") val sugestoesBilingues: Boolean = true,
    @SerialName("suggestionsEnabled") val sugestoesAtivas: Boolean = true,
    @SerialName("nextWordPrediction") val previsaoDeProximaPalavra: Boolean = true,
    @SerialName("autocorrect") val autocorrecaoAtiva: Boolean = true,
    @SerialName("autocorrectLevel") val nivelDeAutocorrecao: NivelDeAutocorrecao = NivelDeAutocorrecao.MODERADA,
    /**
     * Se uma palavra que o dicionário já conhece pode ser corrigida por causa da frase em volta
     * (`ele e` -> `ele é`, `ele esta` -> `ele está`, `o pais` -> `o país`).
     *
     * É a regra mais opinativa do corretor, então ela tem interruptor próprio: desligada, o teclado
     * continua corrigindo erro de digitação, só nunca questiona uma palavra escrita corretamente.
     */
    @SerialName("contextualAutocorrect") val correcaoPeloContexto: Boolean = true,
    @SerialName("userWordLearning") val aprendizadoDePalavras: Boolean = true,
    /**
     * Se o teclado pode aprender as **sequências** de palavras que o usuário escreve (`oi` -> `bom`)
     * para prever a próxima palavra de uma frase que ele já começou.
     *
     * É o que separa um corretor de dicionário de um corretor que acompanha o dono. O que fica no
     * aparelho são pares de palavras e a contagem de cada par — nunca a frase, nunca o campo de
     * onde veio. Desligada, o teclado para de aprender *e* de usar o que já aprendeu; apagar o que
     * existe é a ação "esquecer frases aprendidas" em Configurações → Dicionário pessoal.
     */
    @SerialName("personalPhrases") val aprenderFrasesPessoais: Boolean = true,
    @SerialName("systemSpellChecker") val corretorDoSistema: Boolean = true,

    // ---- comandos ----
    @SerialName("commandPrefix") val prefixoDeComando: String = "/",
    @SerialName("commandActivation") val ativacaoDeComando: AtivacaoDeComando = AtivacaoDeComando.CONFIRMAR,
    @SerialName("commandSuggestionsEnabled") val sugestoesDeComandoAtivas: Boolean = true,
    @SerialName("showCommandButton") val mostrarBotaoDeComando: Boolean = true,

    // ---- painéis ----
    @SerialName("emojiEnabled") val emojiAtivo: Boolean = true,
    @SerialName("emojiRecentsLimit") val limiteDeEmojisRecentes: Int = 40,
    @SerialName("clipboardEnabled") val areaDeTransferenciaAtiva: Boolean = true,

    // ---- ciclo de vida ----
    @SerialName("onboardingCompleted") val integracaoConcluida: Boolean = false
) {
    /** Verdadeiro quando o usuário pediu que o teclado nunca toque a rede (sempre verdadeiro: não há permissão INTERNET). */
    val somenteOffline: Boolean get() = true
}
