package com.expansor.keyboard.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.ui.BuscaDeTexto
import com.expansor.keyboard.ui.components.EstadoVazio
import com.expansor.keyboard.ui.components.EstruturaDaTela
import com.expansor.keyboard.ui.components.FaixaDeAviso
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeDicionario
import kotlinx.coroutines.launch

/** Dicionário pessoal: buscar, adicionar e remover as palavras que o corretor deve respeitar. */
@Composable
fun TelaDeDicionario(
    aoVoltar: () -> Unit,
    modeloDeVisao: ModeloDeVisaoDeDicionario = viewModel()
) {
    val palavras by modeloDeVisao.palavras.collectAsStateWithLifecycle()
    val paresAprendidos by modeloDeVisao.paresAprendidos.collectAsStateWithLifecycle()
    var consulta by rememberSaveable { mutableStateOf("") }
    var entrada by rememberSaveable { mutableStateOf("") }
    val barraDeAvisos = remember { SnackbarHostState() }
    val escopo = rememberCoroutineScope()

    val mensagemDeInclusao = stringResource(R.string.app_dictionary_added)
    val mensagemInvalida = stringResource(R.string.app_dictionary_invalid)
    val mensagemDeRemocao = stringResource(R.string.app_dictionary_removed)
    val mensagemFrasesEsquecidas = stringResource(R.string.app_dictionary_phrases_forgotten)

    val visiveis = remember(palavras, consulta) {
        palavras.filter { BuscaDeTexto.corresponde(it, consulta) }.sorted()
    }

    fun enviar() {
        val texto = entrada.trim()
        if (texto.isEmpty()) return
        if (modeloDeVisao.adicionar(texto)) {
            entrada = ""
            escopo.launch { barraDeAvisos.showSnackbar(mensagemDeInclusao) }
        } else {
            escopo.launch { barraDeAvisos.showSnackbar(mensagemInvalida) }
        }
    }

    EstruturaDaTela(
        titulo = stringResource(R.string.app_dictionary_title),
        aoVoltar = aoVoltar,
        estadoDaBarraDeAvisos = barraDeAvisos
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.app_dictionary_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = entrada,
                        onValueChange = { entrada = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        label = { Text(stringResource(R.string.app_dictionary_add_hint)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { enviar() })
                    )
                    Spacer(Modifier.size(8.dp))
                    IconButton(
                        onClick = { enviar() },
                        enabled = entrada.isNotBlank()
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_add),
                            contentDescription = stringResource(R.string.app_action_add),
                            tint = if (entrada.isNotBlank()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.app_dictionary_count, palavras.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (palavras.size > 3) {
                item {
                    OutlinedTextField(
                        value = consulta,
                        onValueChange = { consulta = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_app_search), null)
                        },
                        placeholder = { Text(stringResource(R.string.app_dictionary_search_hint)) }
                    )
                }
            }
            if (visiveis.isEmpty()) {
                item {
                    EstadoVazio(
                        titulo = stringResource(
                            if (palavras.isEmpty()) {
                                R.string.app_dictionary_empty_title
                            } else {
                                R.string.app_dictionary_empty_search
                            }
                        ),
                        mensagem = stringResource(R.string.app_dictionary_empty_message)
                    )
                }
            } else {
                items(items = visiveis, key = { it }) { palavra ->
                    LinhaDePalavra(
                        palavra = palavra,
                        aoRemover = {
                            modeloDeVisao.remover(palavra)
                            escopo.launch { barraDeAvisos.showSnackbar(mensagemDeRemocao) }
                        }
                    )
                }
            }
            item {
                FaixaDeAviso(
                    texto = stringResource(R.string.app_dictionary_privacy),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            // O que o teclado aprendeu sozinho também é dado do usuário: ele precisa poder ver que
            // existe e apagar de uma vez. Aparece só quando há algo aprendido — um cartão vazio
            // viraria ruído em toda visita.
            if (paresAprendidos > 0) {
                item {
                    CartaoDeFrasesAprendidas(
                        pares = paresAprendidos,
                        aoEsquecer = {
                            modeloDeVisao.esquecerFrasesAprendidas()
                            escopo.launch { barraDeAvisos.showSnackbar(mensagemFrasesEsquecidas) }
                        }
                    )
                }
            }
        }
    }
}

/** O que o teclado aprendeu sobre as frases do usuário, com a ação de esquecer. */
@Composable
private fun CartaoDeFrasesAprendidas(pares: Int, aoEsquecer: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.app_dictionary_phrases_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.app_dictionary_phrases_count, pares),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.app_dictionary_phrases_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            TextButton(onClick = aoEsquecer, enabled = pares > 0) {
                Text(stringResource(R.string.app_dictionary_phrases_forget))
            }
        }
    }
}

@Composable
private fun LinhaDePalavra(palavra: String, aoRemover: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = palavra,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = aoRemover) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_delete),
                    contentDescription = stringResource(R.string.app_dictionary_remove, palavra),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
