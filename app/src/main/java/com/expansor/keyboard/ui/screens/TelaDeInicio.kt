package com.expansor.keyboard.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expansor.keyboard.R
import com.expansor.keyboard.ui.EstadoDoTeclado
import com.expansor.keyboard.ui.VerificadorDeEstadoDoTeclado
import com.expansor.keyboard.ui.components.CartaoDeGrupo
import com.expansor.keyboard.ui.components.EstruturaDaTela
import com.expansor.keyboard.ui.components.FaixaDeAviso
import com.expansor.keyboard.ui.components.LinhaDeNavegacao
import com.expansor.keyboard.ui.viewmodel.ModeloDeVisaoDeInicio

/**
 * Tela de status e início: o estado verdadeiro do teclado (instalado / habilitado / ativo) e o
 * ponto de entrada de todas as outras telas.
 */
@Composable
fun TelaDeInicio(
    aoAbrirComandos: () -> Unit,
    aoAbrirConfiguracoes: () -> Unit,
    aoAbrirBackup: () -> Unit,
    aoAbrirDicionario: () -> Unit,
    aoAbrirIntegracao: () -> Unit,
    modeloDeVisao: ModeloDeVisaoDeInicio = viewModel()
) {
    val estado by modeloDeVisao.estado.collectAsStateWithLifecycle()
    val comandos by modeloDeVisao.comandos.collectAsStateWithLifecycle()
    val palavras by modeloDeVisao.palavras.collectAsStateWithLifecycle()
    val contexto = LocalContext.current

    // O usuário sai para as configurações do Android para habilitar o teclado e volta: relê o
    // estado da plataforma toda vez que esta tela é retomada.
    val donoDoCicloDeVida = LocalLifecycleOwner.current
    DisposableEffect(donoDoCicloDeVida, modeloDeVisao) {
        val observador = LifecycleEventObserver { _, evento ->
            if (evento == Lifecycle.Event.ON_RESUME) modeloDeVisao.atualizar()
        }
        donoDoCicloDeVida.lifecycle.addObserver(observador)
        onDispose { donoDoCicloDeVida.lifecycle.removeObserver(observador) }
    }

    EstruturaDaTela(
        titulo = stringResource(R.string.app_home_title),
        acoes = {
            IconButton(onClick = aoAbrirIntegracao) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_help),
                    contentDescription = stringResource(R.string.app_home_entry_onboarding)
                )
            }
        }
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
            item { CabecalhoDeDestaque() }
            item { CartaoDeEstado(estado = estado) }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { contexto.abrirConfiguracoesDoTeclado() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.app_home_open_settings))
                    }
                    Button(
                        onClick = { contexto.escolherTeclado() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.app_home_choose_keyboard))
                    }
                }
            }
            item {
                Text(
                    text = stringResource(
                        R.string.app_home_counts,
                        comandos.size,
                        comandos.count { it.ativo },
                        palavras.size
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp, start = 4.dp)
                )
            }
            item {
                CartaoDeGrupo(Modifier.padding(top = 20.dp)) {
                    LinhaDeNavegacao(
                        icone = painterResource(R.drawable.ic_app_commands),
                        titulo = stringResource(R.string.app_home_entry_commands),
                        subtitulo = stringResource(R.string.app_home_entry_commands_desc),
                        aoClicar = aoAbrirComandos
                    )
                    LinhaDeNavegacao(
                        icone = painterResource(R.drawable.ic_app_settings),
                        titulo = stringResource(R.string.app_home_entry_settings),
                        subtitulo = stringResource(R.string.app_home_entry_settings_desc),
                        aoClicar = aoAbrirConfiguracoes
                    )
                    LinhaDeNavegacao(
                        icone = painterResource(R.drawable.ic_app_dictionary),
                        titulo = stringResource(R.string.app_home_entry_dictionary),
                        subtitulo = stringResource(R.string.app_home_entry_dictionary_desc),
                        aoClicar = aoAbrirDicionario
                    )
                    LinhaDeNavegacao(
                        icone = painterResource(R.drawable.ic_app_backup),
                        titulo = stringResource(R.string.app_home_entry_backup),
                        subtitulo = stringResource(R.string.app_home_entry_backup_desc),
                        aoClicar = aoAbrirBackup,
                        mostrarDivisor = false
                    )
                }
            }
            item {
                CartaoDeGrupo(Modifier.padding(top = 12.dp)) {
                    LinhaDeNavegacao(
                        icone = painterResource(R.drawable.ic_app_help),
                        titulo = stringResource(R.string.app_home_entry_onboarding),
                        subtitulo = stringResource(R.string.app_home_entry_onboarding_desc),
                        aoClicar = aoAbrirIntegracao,
                        mostrarDivisor = false
                    )
                }
            }
            item {
                FaixaDeAviso(
                    texto = stringResource(R.string.app_home_privacy),
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            }
        }
    }
}

@Composable
private fun CabecalhoDeDestaque() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp, bottom = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.app_home_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CartaoDeEstado(estado: EstadoDoTeclado) {
    val tituloPrincipal = when {
        estado.tudoCerto -> stringResource(R.string.app_home_all_good)
        estado.precisaDeSelecao -> stringResource(R.string.app_home_needs_select)
        estado.ativado == false || estado.instalado == false ->
            stringResource(R.string.app_home_needs_enable)
        else -> stringResource(R.string.app_home_needs_unknown)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_keyboard),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.app_home_status_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.size(16.dp))
            LinhaDeEstado(
                rotulo = stringResource(R.string.app_home_status_installed),
                valor = estado.instalado
            )
            LinhaDeEstado(
                rotulo = stringResource(R.string.app_home_status_enabled),
                valor = estado.ativado
            )
            LinhaDeEstado(
                rotulo = stringResource(R.string.app_home_status_active),
                valor = estado.ativo
            )
            Spacer(Modifier.size(16.dp))
            Text(text = tituloPrincipal, style = MaterialTheme.typography.bodyMedium)
            val rotulo = estado.rotuloDoTecladoAtual
            if (rotulo != null && estado.ativo != true) {
                Text(
                    text = stringResource(R.string.app_home_status_active_other, rotulo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun LinhaDeEstado(rotulo: String, valor: Boolean?) {
    val texto = when (valor) {
        true -> stringResource(R.string.app_home_status_yes)
        false -> stringResource(R.string.app_home_status_no)
        null -> stringResource(R.string.app_home_status_unknown)
    }
    val cor = when (valor) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = rotulo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(text = texto, style = MaterialTheme.typography.titleSmall, color = cor)
    }
}

/** Abre a tela do Android onde um método de entrada é habilitado. */
internal fun Context.abrirConfiguracoesDoTeclado() {
    runCatching {
        startActivity(
            VerificadorDeEstadoDoTeclado.intencaoDeConfiguracoes()
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** Abre o seletor de teclado do sistema; cai para a tela de configurações quando indisponível. */
internal fun Context.escolherTeclado() {
    if (!VerificadorDeEstadoDoTeclado.mostrarSeletor(this)) abrirConfiguracoesDoTeclado()
}
