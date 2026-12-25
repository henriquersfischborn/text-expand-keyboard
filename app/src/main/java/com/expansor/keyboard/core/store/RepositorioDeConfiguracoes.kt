package com.expansor.keyboard.core.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expansor.keyboard.core.model.AlturaDoTeclado
import com.expansor.keyboard.core.model.AtivacaoDeComando
import com.expansor.keyboard.core.model.Configuracoes
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.ModoDeTema
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.model.PaletaDeDestaque
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.armazemDeConfiguracoes: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Preferências do usuário persistidas (DataStore Preferences).
 *
 * [atual] lê um [StateFlow] que é preenchido por uma leitura do DataStore iniciada aqui, em
 * segundo plano. O teclado, portanto, nunca bloqueia o primeiro quadro em E/S de disco: ele roda
 * com os padrões nos poucos milissegundos até a leitura chegar, e o mesmo fluxo atualiza todas as
 * vistas que o observam.
 */
class RepositorioDeConfiguracoes(
    private val contexto: Context,
    escopo: CoroutineScope
) {
    /** Padrões até a primeira leitura do DataStore terminar; depois, os valores gravados. */
    private val _configuracoes = MutableStateFlow(Configuracoes())
    val configuracoes: StateFlow<Configuracoes> = _configuracoes.asStateFlow()

    /** Última configuração conhecida. Barato: lê o StateFlow em cache. */
    val atual: Configuracoes
        get() = _configuracoes.value

    init {
        escopo.launch {
            contexto.armazemDeConfiguracoes.data.collectLatest { preferencias ->
                _configuracoes.value = preferencias.paraConfiguracoes()
            }
        }
    }

    /** Lê as configurações do disco ignorando o cache (restauração de backup / primeira execução). */
    suspend fun recarregar(): Configuracoes {
        val carregadas = runCatching { contexto.armazemDeConfiguracoes.data.first().paraConfiguracoes() }
            .getOrDefault(Configuracoes())
        _configuracoes.value = carregadas
        return carregadas
    }

    suspend fun atualizar(transformacao: (Configuracoes) -> Configuracoes) {
        contexto.armazemDeConfiguracoes.edit { preferencias ->
            preferencias.aplicarConfiguracoes(transformacao(preferencias.paraConfiguracoes()))
        }
    }

    /** Aplica um objeto de configuração inteiro (usado pela tela de configurações e pela importação). */
    suspend fun gravar(configuracoes: Configuracoes) {
        contexto.armazemDeConfiguracoes.edit { preferencias ->
            preferencias.clear()
            preferencias.aplicarConfiguracoes(configuracoes)
        }
        _configuracoes.value = configuracoes
    }

    suspend fun marcarIntegracaoConcluida() = atualizar { it.copy(integracaoConcluida = true) }

    // ---------------------------------------------------------------- mapeamento

    private fun Preferences.paraConfiguracoes(): Configuracoes {
        val padrao = Configuracoes()
        return Configuracoes(
            // Cada enum é lido por `deTextoArmazenado`, que aceita tanto o nome novo em português
            // quanto o nome antigo em inglês: uma preferência já gravada no aparelho continua
            // valendo depois da renomeação, em vez de voltar ao padrão.
            modoDeTema = ModoDeTema.deTextoArmazenado(this[KEY_THEME]),
            paletaDeDestaque = PaletaDeDestaque.deTextoArmazenado(this[KEY_ACCENT]),
            alturaDoTeclado = AlturaDoTeclado.deTextoArmazenado(this[KEY_HEIGHT]),
            linhaDeNumeros = this[KEY_NUMBER_ROW] ?: padrao.linhaDeNumeros,
            bordasDasTeclas = this[KEY_KEY_BORDERS] ?: padrao.bordasDasTeclas,
            previaDeTecla = this[KEY_KEY_PREVIEW] ?: padrao.previaDeTecla,
            mostrarFaixaDeSugestoes = this[KEY_SUGGESTION_STRIP] ?: padrao.mostrarFaixaDeSugestoes,
            mostrarBarraDeFerramentas = this[KEY_TOOLBAR] ?: padrao.mostrarBarraDeFerramentas,
            vibracaoAtiva = this[KEY_HAPTICS] ?: padrao.vibracaoAtiva,
            intensidadeDaVibracao = this[KEY_HAPTIC_STRENGTH] ?: padrao.intensidadeDaVibracao,
            somAtivo = this[KEY_SOUND] ?: padrao.somAtivo,
            pontoComEspacoDuplo = this[KEY_DOUBLE_SPACE] ?: padrao.pontoComEspacoDuplo,
            moverCursorComEspaco = this[KEY_SPACE_CURSOR] ?: padrao.moverCursorComEspaco,
            capitalizacaoAutomatica = this[KEY_AUTO_CAPITALIZE] ?: padrao.capitalizacaoAutomatica,
            pontuacaoInteligente = this[KEY_SMART_PUNCTUATION] ?: padrao.pontuacaoInteligente,
            idiomaPrincipal = this[KEY_LANGUAGE]?.let { runCatching { Idioma.valueOf(it) }.getOrNull() } ?: padrao.idiomaPrincipal,
            sugestoesBilingues = this[KEY_BILINGUAL] ?: padrao.sugestoesBilingues,
            sugestoesAtivas = this[KEY_SUGGESTIONS] ?: padrao.sugestoesAtivas,
            previsaoDeProximaPalavra = this[KEY_NEXT_WORD] ?: padrao.previsaoDeProximaPalavra,
            autocorrecaoAtiva = this[KEY_AUTOCORRECT] ?: padrao.autocorrecaoAtiva,
            nivelDeAutocorrecao = NivelDeAutocorrecao.deTextoArmazenado(this[KEY_AUTOCORRECT_LEVEL]),
            aprendizadoDePalavras = this[KEY_USER_LEARNING] ?: padrao.aprendizadoDePalavras,
            aprenderFrasesPessoais = this[KEY_PERSONAL_PHRASES] ?: padrao.aprenderFrasesPessoais,
            corretorDoSistema = this[KEY_SYSTEM_SPELLCHECK] ?: padrao.corretorDoSistema,
            prefixoDeComando = this[KEY_COMMAND_PREFIX] ?: padrao.prefixoDeComando,
            ativacaoDeComando = AtivacaoDeComando.deTextoArmazenado(this[KEY_COMMAND_ACTIVATION]),
            sugestoesDeComandoAtivas = this[KEY_COMMAND_SUGGESTIONS] ?: padrao.sugestoesDeComandoAtivas,
            mostrarBotaoDeComando = this[KEY_COMMAND_BUTTON] ?: padrao.mostrarBotaoDeComando,
            emojiAtivo = this[KEY_EMOJI] ?: padrao.emojiAtivo,
            limiteDeEmojisRecentes = this[KEY_EMOJI_RECENTS] ?: padrao.limiteDeEmojisRecentes,
            areaDeTransferenciaAtiva = this[KEY_CLIPBOARD] ?: padrao.areaDeTransferenciaAtiva,
            integracaoConcluida = this[KEY_ONBOARDING] ?: padrao.integracaoConcluida
        )
    }

    private fun MutablePreferences.aplicarConfiguracoes(configuracoes: Configuracoes) {
        this[KEY_THEME] = configuracoes.modoDeTema.name
        this[KEY_ACCENT] = configuracoes.paletaDeDestaque.name
        this[KEY_HEIGHT] = configuracoes.alturaDoTeclado.name
        this[KEY_NUMBER_ROW] = configuracoes.linhaDeNumeros
        this[KEY_KEY_BORDERS] = configuracoes.bordasDasTeclas
        this[KEY_KEY_PREVIEW] = configuracoes.previaDeTecla
        this[KEY_SUGGESTION_STRIP] = configuracoes.mostrarFaixaDeSugestoes
        this[KEY_TOOLBAR] = configuracoes.mostrarBarraDeFerramentas
        this[KEY_HAPTICS] = configuracoes.vibracaoAtiva
        this[KEY_HAPTIC_STRENGTH] = configuracoes.intensidadeDaVibracao
        this[KEY_SOUND] = configuracoes.somAtivo
        this[KEY_DOUBLE_SPACE] = configuracoes.pontoComEspacoDuplo
        this[KEY_SPACE_CURSOR] = configuracoes.moverCursorComEspaco
        this[KEY_AUTO_CAPITALIZE] = configuracoes.capitalizacaoAutomatica
        this[KEY_SMART_PUNCTUATION] = configuracoes.pontuacaoInteligente
        this[KEY_LANGUAGE] = configuracoes.idiomaPrincipal.name
        this[KEY_BILINGUAL] = configuracoes.sugestoesBilingues
        this[KEY_SUGGESTIONS] = configuracoes.sugestoesAtivas
        this[KEY_NEXT_WORD] = configuracoes.previsaoDeProximaPalavra
        this[KEY_AUTOCORRECT] = configuracoes.autocorrecaoAtiva
        this[KEY_AUTOCORRECT_LEVEL] = configuracoes.nivelDeAutocorrecao.name
        this[KEY_USER_LEARNING] = configuracoes.aprendizadoDePalavras
        this[KEY_PERSONAL_PHRASES] = configuracoes.aprenderFrasesPessoais
        this[KEY_SYSTEM_SPELLCHECK] = configuracoes.corretorDoSistema
        this[KEY_COMMAND_PREFIX] = configuracoes.prefixoDeComando
        this[KEY_COMMAND_ACTIVATION] = configuracoes.ativacaoDeComando.name
        this[KEY_COMMAND_SUGGESTIONS] = configuracoes.sugestoesDeComandoAtivas
        this[KEY_COMMAND_BUTTON] = configuracoes.mostrarBotaoDeComando
        this[KEY_EMOJI] = configuracoes.emojiAtivo
        this[KEY_EMOJI_RECENTS] = configuracoes.limiteDeEmojisRecentes
        this[KEY_CLIPBOARD] = configuracoes.areaDeTransferenciaAtiva
        this[KEY_ONBOARDING] = configuracoes.integracaoConcluida
    }

    private companion object {
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_ACCENT = stringPreferencesKey("accent")
        val KEY_HEIGHT = stringPreferencesKey("keyboard_height")
        val KEY_NUMBER_ROW = booleanPreferencesKey("number_row")
        val KEY_KEY_BORDERS = booleanPreferencesKey("key_borders")
        val KEY_KEY_PREVIEW = booleanPreferencesKey("key_preview")
        val KEY_SUGGESTION_STRIP = booleanPreferencesKey("suggestion_strip")
        val KEY_TOOLBAR = booleanPreferencesKey("toolbar_visible")
        val KEY_HAPTICS = booleanPreferencesKey("haptics")
        val KEY_HAPTIC_STRENGTH = intPreferencesKey("haptic_strength")
        val KEY_SOUND = booleanPreferencesKey("sound")
        val KEY_DOUBLE_SPACE = booleanPreferencesKey("double_space_period")
        val KEY_SPACE_CURSOR = booleanPreferencesKey("space_cursor")
        val KEY_AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val KEY_SMART_PUNCTUATION = booleanPreferencesKey("smart_punctuation")
        val KEY_LANGUAGE = stringPreferencesKey("primary_language")
        val KEY_BILINGUAL = booleanPreferencesKey("bilingual")
        val KEY_SUGGESTIONS = booleanPreferencesKey("suggestions")
        val KEY_NEXT_WORD = booleanPreferencesKey("next_word")
        val KEY_AUTOCORRECT = booleanPreferencesKey("autocorrect")
        val KEY_AUTOCORRECT_LEVEL = stringPreferencesKey("autocorrect_level")
        val KEY_USER_LEARNING = booleanPreferencesKey("user_learning")
        val KEY_PERSONAL_PHRASES = booleanPreferencesKey("personal_phrases")
        val KEY_SYSTEM_SPELLCHECK = booleanPreferencesKey("system_spellcheck")
        val KEY_COMMAND_PREFIX = stringPreferencesKey("command_prefix")
        val KEY_COMMAND_ACTIVATION = stringPreferencesKey("command_activation")
        val KEY_COMMAND_SUGGESTIONS = booleanPreferencesKey("command_suggestions")
        val KEY_COMMAND_BUTTON = booleanPreferencesKey("command_button")
        val KEY_EMOJI = booleanPreferencesKey("emoji")
        val KEY_EMOJI_RECENTS = intPreferencesKey("emoji_recents")
        val KEY_CLIPBOARD = booleanPreferencesKey("clipboard")

        // A digitação por voz saiu do teclado e com ela a chave "voice". Uma instalação anterior
        // ainda tem esse par gravado no DataStore, e ele simplesmente deixa de ser lido: nenhum
        // dado do usuário depende dele, então não há migração — reescrever a chave só faria o
        // arquivo voltar a guardar uma preferência que não existe mais.

        val KEY_ONBOARDING = booleanPreferencesKey("onboarding")
    }
}
