package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.VersaoDoApp
import com.expansor.keyboard.core.model.AlturaDoTeclado
import com.expansor.keyboard.core.model.AtivacaoDeComando
import com.expansor.keyboard.core.model.Idioma
import com.expansor.keyboard.core.model.ModoDeTema
import com.expansor.keyboard.core.model.NivelDeAutocorrecao
import com.expansor.keyboard.core.model.PaletaDeDestaque
import com.expansor.keyboard.ui.components.CartaoDeGrupo
import com.expansor.keyboard.ui.components.DivisorDeLinha
import com.expansor.keyboard.ui.components.EstruturaDaTela
import com.expansor.keyboard.ui.components.LinhaDeAlternador
import com.expansor.keyboard.ui.components.LinhaDeOpcoes
import com.expansor.keyboard.ui.components.Opcao
import com.expansor.keyboard.ui.components.TituloDeSecao
import com.expansor.keyboard.ui.theme.corDeDestaqueDe
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeConfiguracoes
import kotlin.math.roundToInt

/** Todas as preferências do teclado, agrupadas e gravadas direto no repositório. */
@Composable
fun TelaDeConfiguracoes(
    aoVoltar: () -> Unit,
    modeloDeVisao: ModeloDeVisaoDeConfiguracoes = viewModel()
) {
    val configuracoes by modeloDeVisao.configuracoes.collectAsStateWithLifecycle()
    val modoEscuro = MaterialTheme.colorScheme.background.luminance() < 0.5f

    EstruturaDaTela(
        titulo = stringResource(R.string.app_settings_title),
        aoVoltar = aoVoltar
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp
            )
        ) {
            // ------------------------------------------------------ aparência
            item { TituloDeSecao(stringResource(R.string.app_settings_section_appearance)) }
            item {
                CartaoDeGrupo {
                    LinhaDeOpcoes(
                        titulo = stringResource(R.string.app_settings_theme),
                        subtitulo = stringResource(R.string.app_settings_theme_desc),
                        opcoes = listOf(
                            Opcao(ModoDeTema.SISTEMA, stringResource(R.string.app_settings_theme_system)),
                            Opcao(ModoDeTema.CLARO, stringResource(R.string.app_settings_theme_light)),
                            Opcao(ModoDeTema.ESCURO, stringResource(R.string.app_settings_theme_dark))
                        ),
                        selecionada = configuracoes.modoDeTema,
                        aoSelecionar = { valor ->
                            modeloDeVisao.atualizar { it.copy(modoDeTema = valor) }
                        }
                    )
                    LinhaDePaleta(
                        selecionada = configuracoes.paletaDeDestaque,
                        modoEscuro = modoEscuro,
                        aoSelecionar = { valor ->
                            modeloDeVisao.atualizar { it.copy(paletaDeDestaque = valor) }
                        }
                    )
                    LinhaDeAltura(
                        selecionada = configuracoes.alturaDoTeclado,
                        aoSelecionar = { valor ->
                            modeloDeVisao.atualizar { it.copy(alturaDoTeclado = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_number_row),
                        subtitulo = stringResource(R.string.app_settings_number_row_desc),
                        marcado = configuracoes.linhaDeNumeros,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(linhaDeNumeros = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_key_borders),
                        subtitulo = stringResource(R.string.app_settings_key_borders_desc),
                        marcado = configuracoes.bordasDasTeclas,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(bordasDasTeclas = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_key_preview),
                        subtitulo = stringResource(R.string.app_settings_key_preview_desc),
                        marcado = configuracoes.previaDeTecla,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(previaDeTecla = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_suggestion_strip),
                        subtitulo = stringResource(R.string.app_settings_suggestion_strip_desc),
                        marcado = configuracoes.mostrarFaixaDeSugestoes,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(mostrarFaixaDeSugestoes = valor) }
                        },
                        mostrarDivisor = false
                    )
                }
            }

            // ------------------------------------------------------ vibração e som
            item { TituloDeSecao(stringResource(R.string.app_settings_section_feedback)) }
            item {
                CartaoDeGrupo {
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_haptics),
                        subtitulo = stringResource(R.string.app_settings_haptics_desc),
                        marcado = configuracoes.vibracaoAtiva,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(vibracaoAtiva = valor) }
                        }
                    )
                    LinhaDeIntensidadeDaVibracao(
                        intensidade = configuracoes.intensidadeDaVibracao,
                        ativo = configuracoes.vibracaoAtiva,
                        aoAlterar = { valor ->
                            modeloDeVisao.atualizar { it.copy(intensidadeDaVibracao = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_sound),
                        subtitulo = stringResource(R.string.app_settings_sound_desc),
                        marcado = configuracoes.somAtivo,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(somAtivo = valor) }
                        },
                        mostrarDivisor = false
                    )
                }
            }

            // ------------------------------------------------------ digitação
            item { TituloDeSecao(stringResource(R.string.app_settings_section_typing)) }
            item {
                CartaoDeGrupo {
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_double_space),
                        subtitulo = stringResource(R.string.app_settings_double_space_desc),
                        marcado = configuracoes.pontoComEspacoDuplo,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(pontoComEspacoDuplo = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_space_cursor),
                        subtitulo = stringResource(R.string.app_settings_space_cursor_desc),
                        marcado = configuracoes.moverCursorComEspaco,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(moverCursorComEspaco = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_auto_capitalize),
                        subtitulo = stringResource(R.string.app_settings_auto_capitalize_desc),
                        marcado = configuracoes.capitalizacaoAutomatica,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(capitalizacaoAutomatica = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_smart_punctuation),
                        subtitulo = stringResource(R.string.app_settings_smart_punctuation_desc),
                        marcado = configuracoes.pontuacaoInteligente,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(pontuacaoInteligente = valor) }
                        },
                        mostrarDivisor = false
                    )
                }
            }

            // ------------------------------------------------------ idioma
            item { TituloDeSecao(stringResource(R.string.app_settings_section_language)) }
            item {
                CartaoDeGrupo {
                    LinhaDeOpcoes(
                        titulo = stringResource(R.string.app_settings_language),
                        subtitulo = stringResource(R.string.app_settings_language_desc),
                        opcoes = listOf(
                            Opcao(Idioma.PT_BR, stringResource(R.string.app_language_pt)),
                            Opcao(Idioma.EN, stringResource(R.string.app_language_en))
                        ),
                        selecionada = configuracoes.idiomaPrincipal,
                        aoSelecionar = { valor ->
                            modeloDeVisao.atualizar { it.copy(idiomaPrincipal = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_bilingual),
                        subtitulo = stringResource(R.string.app_settings_bilingual_desc),
                        marcado = configuracoes.sugestoesBilingues,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(sugestoesBilingues = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_suggestions),
                        subtitulo = stringResource(R.string.app_settings_suggestions_desc),
                        marcado = configuracoes.sugestoesAtivas,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(sugestoesAtivas = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_next_word),
                        subtitulo = stringResource(R.string.app_settings_next_word_desc),
                        marcado = configuracoes.previsaoDeProximaPalavra,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(previsaoDeProximaPalavra = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_autocorrect),
                        subtitulo = stringResource(R.string.app_settings_autocorrect_desc),
                        marcado = configuracoes.autocorrecaoAtiva,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(autocorrecaoAtiva = valor) }
                        }
                    )
                    LinhaDeOpcoes(
                        titulo = stringResource(R.string.app_settings_autocorrect_level),
                        subtitulo = stringResource(R.string.app_settings_autocorrect_level_desc),
                        opcoes = listOf(
                            Opcao(
                                NivelDeAutocorrecao.DESLIGADA,
                                stringResource(R.string.app_autocorrect_off)
                            ),
                            Opcao(
                                NivelDeAutocorrecao.MODERADA,
                                stringResource(R.string.app_autocorrect_moderate)
                            ),
                            Opcao(
                                NivelDeAutocorrecao.AGRESSIVA,
                                stringResource(R.string.app_autocorrect_aggressive)
                            )
                        ),
                        selecionada = configuracoes.nivelDeAutocorrecao,
                        aoSelecionar = { valor ->
                            modeloDeVisao.atualizar { it.copy(nivelDeAutocorrecao = valor) }
                        },
                        ativado = configuracoes.autocorrecaoAtiva
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_contextual_autocorrect),
                        subtitulo = stringResource(R.string.app_settings_contextual_autocorrect_desc),
                        marcado = configuracoes.correcaoPeloContexto,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(correcaoPeloContexto = valor) }
                        },
                        ativado = configuracoes.autocorrecaoAtiva
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_user_learning),
                        subtitulo = stringResource(R.string.app_settings_user_learning_desc),
                        marcado = configuracoes.aprendizadoDePalavras,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(aprendizadoDePalavras = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_personal_phrases),
                        subtitulo = stringResource(R.string.app_settings_personal_phrases_desc),
                        marcado = configuracoes.aprenderFrasesPessoais,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(aprenderFrasesPessoais = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_system_spellcheck),
                        subtitulo = stringResource(R.string.app_settings_system_spellcheck_desc),
                        marcado = configuracoes.corretorDoSistema,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(corretorDoSistema = valor) }
                        },
                        mostrarDivisor = false
                    )
                }
            }

            // ------------------------------------------------------ comandos
            item { TituloDeSecao(stringResource(R.string.app_settings_section_commands)) }
            item {
                CartaoDeGrupo {
                    LinhaDePrefixo(
                        prefixo = configuracoes.prefixoDeComando,
                        aoAlterar = { valor ->
                            modeloDeVisao.atualizar { it.copy(prefixoDeComando = valor) }
                        }
                    )
                    LinhaDeOpcoes(
                        titulo = stringResource(R.string.app_settings_command_activation),
                        subtitulo = stringResource(R.string.app_settings_command_activation_desc),
                        opcoes = listOf(
                            Opcao(
                                AtivacaoDeComando.CONFIRMAR,
                                stringResource(R.string.app_activation_confirm)
                            ),
                            Opcao(
                                AtivacaoDeComando.AUTOMATICA,
                                stringResource(R.string.app_activation_automatic)
                            )
                        ),
                        selecionada = configuracoes.ativacaoDeComando,
                        aoSelecionar = { valor ->
                            modeloDeVisao.atualizar { it.copy(ativacaoDeComando = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_command_suggestions),
                        subtitulo = stringResource(R.string.app_settings_command_suggestions_desc),
                        marcado = configuracoes.sugestoesDeComandoAtivas,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(sugestoesDeComandoAtivas = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_command_button),
                        subtitulo = stringResource(R.string.app_settings_command_button_desc),
                        marcado = configuracoes.mostrarBotaoDeComando,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(mostrarBotaoDeComando = valor) }
                        },
                        mostrarDivisor = false
                    )
                }
            }

            // ------------------------------------------------------ painéis
            item { TituloDeSecao(stringResource(R.string.app_settings_section_panels)) }
            item {
                CartaoDeGrupo {
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_emoji),
                        subtitulo = stringResource(R.string.app_settings_emoji_desc),
                        marcado = configuracoes.emojiAtivo,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(emojiAtivo = valor) }
                        }
                    )
                    LinhaDeEmojisRecentes(
                        limite = configuracoes.limiteDeEmojisRecentes,
                        ativo = configuracoes.emojiAtivo,
                        aoAlterar = { valor ->
                            modeloDeVisao.atualizar { it.copy(limiteDeEmojisRecentes = valor) }
                        }
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_settings_clipboard),
                        subtitulo = stringResource(R.string.app_settings_clipboard_desc),
                        marcado = configuracoes.areaDeTransferenciaAtiva,
                        aoMudarMarcado = { valor ->
                            modeloDeVisao.atualizar { it.copy(areaDeTransferenciaAtiva = valor) }
                        },
                        mostrarDivisor = false
                    )
                }
            }

            item {
                Text(
                    text = stringResource(R.string.app_settings_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 16.dp)
                )
                // O mesmo número que o teclado mostra na barra de ferramentas, aqui por extenso:
                // é como o dono confere, depois de instalar um APK novo, que o aparelho está
                // mesmo rodando a versão que ele acabou de compilar.
                Text(
                    text = stringResource(R.string.app_version, VersaoDoApp.nomeCompleto, VersaoDoApp.codigo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun LinhaDePaleta(
    selecionada: PaletaDeDestaque,
    modoEscuro: Boolean,
    aoSelecionar: (PaletaDeDestaque) -> Unit
) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.app_settings_accent),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = stringResource(R.string.app_settings_accent_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (paleta in PaletaDeDestaque.entries) {
                    FilterChip(
                        selected = paleta == selecionada,
                        onClick = { aoSelecionar(paleta) },
                        leadingIcon = {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(corDeDestaqueDe(paleta, modoEscuro))
                            )
                        },
                        label = { Text(rotuloDaPaleta(paleta)) }
                    )
                }
            }
        }
        DivisorDeLinha()
    }
}

@Composable
private fun LinhaDeAltura(
    selecionada: AlturaDoTeclado,
    aoSelecionar: (AlturaDoTeclado) -> Unit
) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.app_settings_height),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = stringResource(
                    R.string.app_settings_height_desc,
                    rotuloDaAltura(selecionada),
                    selecionada.alturaDp
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            // Prévia: a altura da barra é proporcional à altura real do teclado.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((selecionada.alturaDp / 5).dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = rotuloDaAltura(selecionada),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (predefinicao in AlturaDoTeclado.entries) {
                    FilterChip(
                        selected = predefinicao == selecionada,
                        onClick = { aoSelecionar(predefinicao) },
                        label = { Text(rotuloDaAltura(predefinicao)) }
                    )
                }
            }
        }
        DivisorDeLinha()
    }
}

@Composable
private fun LinhaDeIntensidadeDaVibracao(
    intensidade: Int,
    ativo: Boolean,
    aoAlterar: (Int) -> Unit
) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.app_settings_haptic_strength),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.app_settings_haptic_strength_desc, intensidade),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Slider(
                value = intensidade.toFloat(),
                onValueChange = { aoAlterar(it.roundToInt().coerceIn(1, 4)) },
                valueRange = 1f..4f,
                steps = 2,
                enabled = ativo
            )
        }
        DivisorDeLinha()
    }
}

@Composable
private fun LinhaDeEmojisRecentes(limite: Int, ativo: Boolean, aoAlterar: (Int) -> Unit) {
    val opcoes = remember { listOf(20, 40, 60, 80) }
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.app_settings_emoji_recents),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = stringResource(R.string.app_settings_emoji_recents_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (opcao in opcoes) {
                    FilterChip(
                        selected = limite == opcao,
                        onClick = { aoAlterar(opcao) },
                        enabled = ativo,
                        label = {
                            Text(stringResource(R.string.app_settings_emoji_recents_value, opcao))
                        }
                    )
                }
            }
        }
        DivisorDeLinha()
    }
}

/** Prefixo de comando: 1 ou 2 caracteres, validado antes de ser gravado. */
@Composable
private fun LinhaDePrefixo(prefixo: String, aoAlterar: (String) -> Unit) {
    var texto by remember(prefixo) { mutableStateOf(prefixo) }
    val valido = texto.length in 1..2 && texto.none { it.isWhitespace() }
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            OutlinedTextField(
                value = texto,
                onValueChange = { valor ->
                    texto = valor
                    if (valor.length in 1..2 && valor.none { it.isWhitespace() }) aoAlterar(valor)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = !valido,
                label = { Text(stringResource(R.string.app_settings_command_prefix)) },
                supportingText = {
                    if (valido) {
                        Text(stringResource(R.string.app_settings_command_prefix_desc))
                    } else {
                        Text(
                            text = stringResource(R.string.app_settings_command_prefix_error),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
        }
        DivisorDeLinha()
    }
}

@Composable
private fun rotuloDaAltura(altura: AlturaDoTeclado): String = stringResource(
    when (altura) {
        AlturaDoTeclado.COMPACTO -> R.string.app_height_compact
        AlturaDoTeclado.PEQUENO -> R.string.app_height_small
        AlturaDoTeclado.MEDIO -> R.string.app_height_medium
        AlturaDoTeclado.ALTO -> R.string.app_height_tall
        AlturaDoTeclado.EXTRA_ALTO -> R.string.app_height_extra
    }
)

@Composable
private fun rotuloDaPaleta(paleta: PaletaDeDestaque): String = stringResource(
    when (paleta) {
        PaletaDeDestaque.MENTA -> R.string.app_accent_mint
        PaletaDeDestaque.VIOLETA -> R.string.app_accent_violet
        PaletaDeDestaque.OCEANO -> R.string.app_accent_ocean
        PaletaDeDestaque.AMBAR -> R.string.app_accent_amber
        PaletaDeDestaque.ROSA -> R.string.app_accent_rose
        PaletaDeDestaque.GRAFITE -> R.string.app_accent_graphite
    }
)
