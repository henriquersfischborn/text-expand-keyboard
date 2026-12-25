package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.core.model.Comando
import com.expansor.keyboard.ui.components.DialogoDeConfirmacao
import com.expansor.keyboard.ui.components.EstadoVazio
import com.expansor.keyboard.ui.components.EstruturaDaTela
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeComandos
import kotlinx.coroutines.launch

/**
 * Lista de comandos: busca, interruptores de ativo/favorito em cada linha e o menu de
 * editar/duplicar/excluir.
 */
@Composable
fun TelaDeComandos(
    aoVoltar: () -> Unit,
    aoEditar: (String?) -> Unit,
    modeloDeVisao: ModeloDeVisaoDeComandos = viewModel()
) {
    val comandos by modeloDeVisao.comandos.collectAsStateWithLifecycle()
    val consulta by modeloDeVisao.consulta.collectAsStateWithLifecycle()
    val configuracoes by modeloDeVisao.configuracoes.collectAsStateWithLifecycle()
    val visiveis = remember(comandos, consulta) {
        ModeloDeVisaoDeComandos.filtrar(comandos, consulta)
    }

    var pendenteDeExclusao by remember { mutableStateOf<Comando?>(null) }
    val barraDeAvisos = remember { SnackbarHostState() }
    val escopo = rememberCoroutineScope()
    val mensagemDeExclusao = stringResource(R.string.app_commands_deleted)
    val mensagemDeDuplicacao = stringResource(R.string.app_commands_duplicated)

    EstruturaDaTela(
        titulo = stringResource(R.string.app_commands_title),
        aoVoltar = aoVoltar,
        botaoFlutuante = {
            ExtendedFloatingActionButton(
                onClick = { aoEditar(null) },
                icon = { Icon(painterResource(R.drawable.ic_app_commands), null) },
                text = { Text(stringResource(R.string.app_commands_new)) }
            )
        },
        estadoDaBarraDeAvisos = barraDeAvisos
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = consulta,
                    onValueChange = modeloDeVisao::definirConsulta,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_app_search), contentDescription = null)
                    },
                    trailingIcon = {
                        if (consulta.isNotEmpty()) {
                            IconButton(onClick = { modeloDeVisao.definirConsulta("") }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_app_close),
                                    contentDescription = stringResource(R.string.app_action_clear)
                                )
                            }
                        }
                    },
                    placeholder = { Text(stringResource(R.string.app_commands_search_hint)) }
                )
            }
            item {
                Text(
                    text = stringResource(
                        R.string.app_commands_count,
                        comandos.size,
                        comandos.count { it.ativo }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                )
            }
            if (visiveis.isEmpty()) {
                item {
                    if (comandos.isEmpty()) {
                        EstadoVazio(
                            titulo = stringResource(R.string.app_commands_empty_title),
                            mensagem = stringResource(R.string.app_commands_empty_message),
                            rotuloDeAcao = stringResource(R.string.app_commands_empty_create),
                            aoAcionar = { aoEditar(null) }
                        )
                    } else {
                        EstadoVazio(
                            titulo = stringResource(R.string.app_commands_empty_search),
                            mensagem = stringResource(R.string.app_commands_empty_search_message)
                        )
                    }
                }
            } else {
                items(items = visiveis, key = { it.identificador }) { comando ->
                    LinhaDeComando(
                        comando = comando,
                        prefixo = configuracoes.prefixoDeComando,
                        aoEditar = { aoEditar(comando.identificador) },
                        aoAlternarAtivo = { modeloDeVisao.alternarAtivo(comando) },
                        aoAlternarFavorito = { modeloDeVisao.alternarFavorito(comando) },
                        aoDuplicar = {
                            if (modeloDeVisao.duplicar(comando)) {
                                escopo.launch { barraDeAvisos.showSnackbar(mensagemDeDuplicacao) }
                            }
                        },
                        aoExcluir = { pendenteDeExclusao = comando }
                    )
                }
            }
        }
    }

    val aExcluir = pendenteDeExclusao
    if (aExcluir != null) {
        DialogoDeConfirmacao(
            titulo = stringResource(R.string.app_commands_delete_title),
            mensagem = stringResource(
                R.string.app_commands_delete_message,
                configuracoes.prefixoDeComando + aExcluir.gatilho
            ),
            rotuloDeConfirmar = stringResource(R.string.app_commands_delete_confirm),
            aoConfirmar = {
                modeloDeVisao.excluir(aExcluir)
                pendenteDeExclusao = null
                escopo.launch { barraDeAvisos.showSnackbar(mensagemDeExclusao) }
            },
            aoDispensar = { pendenteDeExclusao = null }
        )
    }
}

@Composable
private fun LinhaDeComando(
    comando: Comando,
    prefixo: String,
    aoEditar: () -> Unit,
    aoAlternarAtivo: () -> Unit,
    aoAlternarFavorito: () -> Unit,
    aoDuplicar: () -> Unit,
    aoExcluir: () -> Unit
) {
    var menuAberto by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = aoEditar)
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SeloDeGatilho(texto = prefixo + comando.gatilho, ativo = comando.ativo)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = comando.nomeDeExibicao,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (comando.ativo) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(Modifier.size(6.dp))
                Text(
                    text = comando.corpo.ifBlank { "—" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Switch(
                    checked = comando.ativo,
                    onCheckedChange = { aoAlternarAtivo() },
                    modifier = Modifier.padding(end = 8.dp)
                )
                Row {
                    IconButton(onClick = aoAlternarFavorito) {
                        Icon(
                            painter = painterResource(
                                if (comando.favorito) {
                                    R.drawable.ic_app_star
                                } else {
                                    R.drawable.ic_app_star_outline
                                }
                            ),
                            contentDescription = stringResource(
                                if (comando.favorito) {
                                    R.string.app_commands_favorite_remove
                                } else {
                                    R.string.app_commands_favorite_add
                                }
                            ),
                            tint = if (comando.favorito) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Box {
                        IconButton(onClick = { menuAberto = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_more),
                                contentDescription = stringResource(
                                    R.string.app_commands_more_options,
                                    comando.nomeDeExibicao
                                )
                            )
                        }
                        DropdownMenu(expanded = menuAberto, onDismissRequest = { menuAberto = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.app_action_edit)) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_app_edit), null)
                                },
                                onClick = {
                                    menuAberto = false
                                    aoEditar()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.app_action_duplicate)) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_app_duplicate), null)
                                },
                                onClick = {
                                    menuAberto = false
                                    aoDuplicar()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.app_action_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_app_delete),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuAberto = false
                                    aoExcluir()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** O selo `/bomdia` exibido na frente do nome de cada comando. */
@Composable
internal fun SeloDeGatilho(texto: String, ativo: Boolean = true) {
    Box(
        modifier = Modifier
            .background(
                color = if (ativo) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = texto,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = if (ativo) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}
