package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.AplicativoExpansor
import com.expansor.keyboard.R
import com.expansor.keyboard.core.expansion.InterpretadorDeVariaveis
import com.expansor.keyboard.core.expansion.ValidadorDeGatilhos
import com.expansor.keyboard.ui.components.CartaoDeGrupo
import com.expansor.keyboard.ui.components.EstruturaDaTela
import com.expansor.keyboard.ui.components.LinhaDeAlternador
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeEdicaoDeComando
import com.expansor.keyboard.ui.viewmodel.ResultadoDeSalvamento

/** Variáveis oferecidas na barra de atalhos, na ordem em que são mais úteis. */
private val TOKENS_DE_VARIAVEIS = listOf("nome", "data", "hora", "ano", "dia_semana")

/**
 * Editor de comando: nome, gatilho, corpo com barra de atalhos de variáveis, uma prévia ao vivo
 * renderizada pelo mesmo [InterpretadorDeVariaveis] que o teclado usa, e um diálogo de "testar".
 */
@Composable
fun TelaDeEdicaoDeComando(
    identificadorDoComando: String?,
    sessao: Long,
    aoVoltar: () -> Unit,
    aoSalvar: () -> Unit
) {
    val aplicativo = LocalContext.current.applicationContext as AplicativoExpansor
    val modeloDeVisao: ModeloDeVisaoDeEdicaoDeComando = viewModel(key = "edit:$sessao") {
        ModeloDeVisaoDeEdicaoDeComando(aplicativo, identificadorDoComando)
    }
    val estado by modeloDeVisao.estado.collectAsStateWithLifecycle()

    // O campo do corpo é dono da própria seleção (o modelo de visão é dono apenas do texto), assim
    // inserir uma variável consegue posicionar o cursor logo depois do trecho inserido.
    var valorDoCorpo by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(estado.corpo))
    }
    LaunchedEffect(estado.corpo) {
        if (estado.corpo != valorDoCorpo.text) valorDoCorpo = valorDoCorpo.copy(text = estado.corpo)
    }

    var mostrarTeste by remember { mutableStateOf(false) }
    var mostrarDicaDeCorpo by remember { mutableStateOf(false) }

    val etiquetaDeIdioma = modeloDeVisao.etiquetaDeIdioma
    val previa = remember(estado.corpo, etiquetaDeIdioma) {
        renderizarPrevia(estado.corpo, etiquetaDeIdioma)
    }

    fun inserirToken(token: String) {
        val texto = valorDoCorpo.text
        val inicio = valorDoCorpo.selection.start.coerceIn(0, texto.length)
        val fim = valorDoCorpo.selection.end.coerceIn(inicio, texto.length)
        val inserido = "{{$token}}"
        val proximo = texto.substring(0, inicio) + inserido + texto.substring(fim)
        modeloDeVisao.aoMudarCorpo(proximo)
        valorDoCorpo = TextFieldValue(proximo, selection = TextRange(inicio + inserido.length))
    }

    EstruturaDaTela(
        titulo = stringResource(
            if (estado.ehNovo) R.string.app_edit_title_new else R.string.app_edit_title_edit
        ),
        aoVoltar = aoVoltar
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = estado.nome,
                    onValueChange = modeloDeVisao::aoMudarNome,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = estado.erroDeNome,
                    label = { Text(stringResource(R.string.app_edit_name)) },
                    placeholder = { Text(stringResource(R.string.app_edit_name_hint)) },
                    supportingText = {
                        if (estado.erroDeNome) {
                            Text(
                                text = stringResource(R.string.app_edit_error_name),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next
                    )
                )
            }
            item {
                OutlinedTextField(
                    value = estado.gatilho,
                    onValueChange = modeloDeVisao::aoMudarGatilho,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = estado.erroDeGatilho != null,
                    label = { Text(stringResource(R.string.app_edit_trigger)) },
                    placeholder = { Text(stringResource(R.string.app_edit_trigger_hint)) },
                    prefix = {
                        Text(
                            text = modeloDeVisao.prefixo,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    },
                    supportingText = {
                        val erro = textoDoErroDeGatilho(estado.erroDeGatilho)
                        Text(
                            text = erro ?: stringResource(
                                R.string.app_edit_trigger_help,
                                modeloDeVisao.prefixo + ValidadorDeGatilhos.normalizar(
                                    estado.gatilho,
                                    modeloDeVisao.prefixo
                                )
                            ),
                            color = if (erro != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                )
            }
            item {
                Column {
                    OutlinedTextField(
                        value = valorDoCorpo,
                        onValueChange = {
                            valorDoCorpo = it
                            modeloDeVisao.aoMudarCorpo(it.text)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 168.dp),
                        isError = estado.erroDeCorpo || (mostrarDicaDeCorpo && estado.corpo.isBlank()),
                        label = { Text(stringResource(R.string.app_edit_body)) },
                        placeholder = { Text(stringResource(R.string.app_edit_body_hint)) },
                        supportingText = {
                            if (estado.erroDeCorpo || (mostrarDicaDeCorpo && estado.corpo.isBlank())) {
                                Text(
                                    text = stringResource(R.string.app_edit_error_body),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        )
                    )
                }
            }
            item {
                Column {
                    Text(
                        text = stringResource(R.string.app_edit_variables),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (token in TOKENS_DE_VARIAVEIS) {
                            FilterChip(
                                selected = false,
                                onClick = { inserirToken(token) },
                                label = { Text("{{$token}}") }
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.app_edit_variables_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_keyboard),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.app_edit_preview),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = previa.ifBlank {
                                stringResource(R.string.app_edit_preview_empty)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.app_edit_preview_caption),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }
            item {
                CartaoDeGrupo {
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_edit_enabled),
                        subtitulo = stringResource(R.string.app_edit_enabled_desc),
                        marcado = estado.ativo,
                        aoMudarMarcado = modeloDeVisao::aoMudarAtivo
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_edit_favorite),
                        subtitulo = stringResource(R.string.app_edit_favorite_desc),
                        marcado = estado.favorito,
                        aoMudarMarcado = modeloDeVisao::aoMudarFavorito
                    )
                    LinhaDeAlternador(
                        titulo = stringResource(R.string.app_edit_confirm),
                        subtitulo = stringResource(R.string.app_edit_confirm_desc),
                        marcado = estado.confirmarAntesDeExpandir,
                        aoMudarMarcado = modeloDeVisao::aoMudarConfirmacao,
                        mostrarDivisor = false
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            mostrarDicaDeCorpo = estado.corpo.isBlank()
                            if (estado.corpo.isNotBlank()) mostrarTeste = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_play),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.app_edit_test))
                    }
                    Button(
                        onClick = {
                            mostrarDicaDeCorpo = true
                            if (modeloDeVisao.salvar() == ResultadoDeSalvamento.SALVO) aoSalvar()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.app_edit_save))
                    }
                }
            }
        }
    }

    if (mostrarTeste) {
        AlertDialog(
            onDismissRequest = { mostrarTeste = false },
            title = { Text(stringResource(R.string.app_edit_test_title)) },
            text = {
                Column {
                    Text(
                        text = previa.ifBlank {
                            stringResource(R.string.app_edit_preview_empty)
                        },
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text = stringResource(R.string.app_edit_test_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { mostrarTeste = false }) {
                    Text(stringResource(R.string.app_action_close))
                }
            }
        )
    }
}

/**
 * Renderiza [corpo] do mesmo jeito que o teclado fará, usando as funções internas do próprio
 * interpretador e, para as variáveis que o usuário precisa preencher, um marcador óbvio, para que
 * a prévia nunca mostre um buraco.
 */
internal fun renderizarPrevia(corpo: String, etiquetaDeIdioma: String): String {
    if (corpo.isBlank()) return ""
    val valores = InterpretadorDeVariaveis.extrairEntradas(corpo)
        .associate { especificacao ->
            especificacao.chave to
                (especificacao.valorPadrao ?: "<${especificacao.nomeDeExibicao}>")
        }
    return InterpretadorDeVariaveis.renderizar(corpo, valores, etiquetaDeIdioma)
}

@Composable
private fun textoDoErroDeGatilho(motivo: ValidadorDeGatilhos.Motivo?): String? = when (motivo) {
    null -> null
    ValidadorDeGatilhos.Motivo.VAZIO -> stringResource(R.string.app_edit_trigger_error_empty)
    ValidadorDeGatilhos.Motivo.COM_ESPACOS -> stringResource(R.string.app_edit_trigger_error_spaces)
    ValidadorDeGatilhos.Motivo.CARACTERES_INVALIDOS ->
        stringResource(R.string.app_edit_trigger_error_chars)
    ValidadorDeGatilhos.Motivo.LONGO_DEMAIS ->
        stringResource(R.string.app_edit_trigger_error_long, ValidadorDeGatilhos.COMPRIMENTO_MAXIMO)
    ValidadorDeGatilhos.Motivo.DUPLICADO ->
        stringResource(R.string.app_edit_trigger_error_duplicate)
    ValidadorDeGatilhos.Motivo.SOMENTE_PREFIXO ->
        stringResource(R.string.app_edit_trigger_error_prefix)
}
