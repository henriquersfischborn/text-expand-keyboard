package com.expansor.keyboard.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.core.backup.ErroDeBackup
import com.expansor.keyboard.core.backup.ModoDeImportacao
import com.expansor.keyboard.core.backup.ResultadoDeBackup
import com.expansor.keyboard.ui.components.CartaoDeGrupo
import com.expansor.keyboard.ui.components.DialogoDeConfirmacao
import com.expansor.keyboard.ui.components.DivisorDeLinha
import com.expansor.keyboard.ui.components.EstruturaDaTela
import com.expansor.keyboard.ui.components.FaixaDeAviso
import com.expansor.keyboard.ui.components.TituloDeSecao
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeBackup
import kotlinx.coroutines.launch

/** Exportação e importação através do Storage Access Framework, com escolha de modo nas importações. */
@Composable
fun TelaDeBackup(
    aoVoltar: () -> Unit,
    modeloDeVisao: ModeloDeVisaoDeBackup = viewModel()
) {
    val ocupado by modeloDeVisao.ocupado.collectAsStateWithLifecycle()
    val resultado by modeloDeVisao.resultado.collectAsStateWithLifecycle()
    var modo by rememberSaveable { mutableStateOf(ModoDeImportacao.MESCLAR) }
    var uriPendenteDeSubstituicao by remember { mutableStateOf<Uri?>(null) }
    var textoDeErro by remember { mutableStateOf<String?>(null) }
    val barraDeAvisos = remember { SnackbarHostState() }
    val escopo = rememberCoroutineScope()
    val contexto = androidx.compose.ui.platform.LocalContext.current

    val seletorDeExportacao = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) modeloDeVisao.exportarPara(uri)
    }
    val seletorDeImportacao = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (modo == ModoDeImportacao.SUBSTITUIR) {
                uriPendenteDeSubstituicao = uri
            } else {
                modeloDeVisao.importarDe(uri, modo)
            }
        }
    }

    // Toda operação concluída é reportada uma única vez: sucesso vai para a barra de avisos, e um
    // arquivo ruim abre um diálogo que explica exatamente por que foi recusado.
    LaunchedEffect(resultado) {
        when (val resultadoDaOperacao = resultado) {
            null -> Unit
            is ResultadoDeBackup.Exportado -> {
                escopo.launch {
                    barraDeAvisos.showSnackbar(
                        contexto.getString(
                            R.string.app_backup_exported,
                            resultadoDaOperacao.comandos,
                            resultadoDaOperacao.palavras
                        )
                    )
                }
                modeloDeVisao.limparResultado()
            }
            is ResultadoDeBackup.Sucesso -> {
                escopo.launch {
                    val mensagemBase = contexto.getString(
                        R.string.app_backup_imported,
                        resultadoDaOperacao.adicionados,
                        resultadoDaOperacao.substituidos
                    )
                    val mensagemExtra = if (resultadoDaOperacao.ignorados > 0) {
                        " " + contexto.getString(
                            R.string.app_backup_skipped,
                            resultadoDaOperacao.ignorados
                        )
                    } else {
                        ""
                    }
                    barraDeAvisos.showSnackbar(mensagemBase + mensagemExtra)
                }
                modeloDeVisao.limparResultado()
            }
            is ResultadoDeBackup.ArquivoInvalido -> {
                textoDeErro = contexto.getString(recursoDeErro(resultadoDaOperacao.motivo))
                modeloDeVisao.limparResultado()
            }
            is ResultadoDeBackup.ErroDeIo -> {
                textoDeErro = contexto.getString(recursoDeErro(resultadoDaOperacao.motivo))
                modeloDeVisao.limparResultado()
            }
        }
    }

    EstruturaDaTela(
        titulo = stringResource(R.string.app_backup_title),
        aoVoltar = aoVoltar,
        estadoDaBarraDeAvisos = barraDeAvisos
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp
            )
        ) {
            item {
                Text(
                    text = stringResource(R.string.app_backup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
                )
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_backup),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(
                                text = stringResource(R.string.app_backup_export),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.app_backup_export_desc),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.size(16.dp))
                        Button(
                            onClick = { seletorDeExportacao.launch("expansor-backup.json") },
                            enabled = !ocupado
                        ) {
                            Text(stringResource(R.string.app_backup_export))
                        }
                    }
                }
            }
            item { TituloDeSecao(stringResource(R.string.app_backup_import)) }
            item {
                CartaoDeGrupo {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            text = stringResource(R.string.app_backup_import_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.app_backup_mode),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.size(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = modo == ModoDeImportacao.MESCLAR,
                                onClick = { modo = ModoDeImportacao.MESCLAR },
                                label = { Text(stringResource(R.string.app_backup_mode_merge)) }
                            )
                            FilterChip(
                                selected = modo == ModoDeImportacao.SUBSTITUIR,
                                onClick = { modo = ModoDeImportacao.SUBSTITUIR },
                                label = { Text(stringResource(R.string.app_backup_mode_replace)) }
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(
                                if (modo == ModoDeImportacao.MESCLAR) {
                                    R.string.app_backup_mode_merge_desc
                                } else {
                                    R.string.app_backup_mode_replace_desc
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (modo == ModoDeImportacao.SUBSTITUIR) {
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.app_backup_replace_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.size(16.dp))
                        OutlinedButton(
                            onClick = {
                                seletorDeImportacao.launch(
                                    arrayOf(
                                        "application/json",
                                        "text/plain",
                                        "application/octet-stream"
                                    )
                                )
                            },
                            enabled = !ocupado
                        ) {
                            Text(stringResource(R.string.app_backup_import))
                        }
                    }
                    DivisorDeLinha()
                }
            }
            if (ocupado) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            }
            item {
                FaixaDeAviso(
                    texto = stringResource(R.string.app_backup_privacy),
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
        }
    }

    val uriDeSubstituicao = uriPendenteDeSubstituicao
    if (uriDeSubstituicao != null) {
        DialogoDeConfirmacao(
            titulo = stringResource(R.string.app_backup_confirm_replace_title),
            mensagem = stringResource(R.string.app_backup_confirm_replace_message),
            rotuloDeConfirmar = stringResource(R.string.app_backup_confirm_replace_action),
            aoConfirmar = {
                uriPendenteDeSubstituicao = null
                modeloDeVisao.importarDe(uriDeSubstituicao, ModoDeImportacao.SUBSTITUIR)
            },
            aoDispensar = { uriPendenteDeSubstituicao = null }
        )
    }

    val erro = textoDeErro
    if (erro != null) {
        AlertDialog(
            onDismissRequest = { textoDeErro = null },
            title = { Text(stringResource(R.string.app_backup_error_title)) },
            text = { Text(erro) },
            confirmButton = {
                TextButton(onClick = { textoDeErro = null }) {
                    Text(stringResource(R.string.app_action_close))
                }
            }
        )
    }
}

/** Converte um erro do codificador na frase que o usuário lê (sem strings na camada de núcleo). */
private fun recursoDeErro(erro: ErroDeBackup): Int = when (erro) {
    ErroDeBackup.ARQUIVO_VAZIO -> R.string.app_backup_error_empty
    ErroDeBackup.GRANDE_DEMAIS -> R.string.app_backup_error_too_large
    ErroDeBackup.NAO_EH_JSON -> R.string.app_backup_error_not_json
    ErroDeBackup.FORMATO_INCORRETO -> R.string.app_backup_error_wrong_shape
    ErroDeBackup.VERSAO_NAO_SUPORTADA -> R.string.app_backup_error_unsupported
    ErroDeBackup.SEM_CONTEUDO -> R.string.app_backup_error_no_content
    ErroDeBackup.PERMISSAO_NEGADA -> R.string.app_backup_error_permission
    ErroDeBackup.FALHA_DE_LEITURA -> R.string.app_backup_error_read
    ErroDeBackup.FALHA_DE_ESCRITA -> R.string.app_backup_error_write
}
