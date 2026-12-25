package com.expansor.keyboard.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.expansor.keyboard.R
import com.expansor.keyboard.ui.VerificadorDeEstadoDoTeclado
import com.expansor.keyboard.ui.components.EstruturaDaTela

private const val QUANTIDADE_DE_ETAPAS = 5

/**
 * Cinco etapas curtas: o que o Expansor é, como habilitar o método de entrada, como selecioná-lo,
 * como criar o primeiro comando e como testá-lo / voltar para o teclado anterior.
 *
 * As etapas 2 e 3 leem o estado real da plataforma, então o usuário só vê "Concluído" quando o
 * teclado realmente está habilitado e selecionado.
 */
@Composable
fun TelaDeIntegracao(
    aoConcluir: () -> Unit,
    aoCriarComando: () -> Unit,
    aoPular: () -> Unit
) {
    var etapa by rememberSaveable { mutableIntStateOf(0) }
    val contexto = LocalContext.current
    var estado by remember { mutableStateOf(VerificadorDeEstadoDoTeclado.ler(contexto)) }

    val donoDoCicloDeVida = LocalLifecycleOwner.current
    DisposableEffect(donoDoCicloDeVida) {
        val observador = LifecycleEventObserver { _, evento ->
            if (evento == Lifecycle.Event.ON_RESUME) {
                estado = VerificadorDeEstadoDoTeclado.ler(contexto)
            }
        }
        donoDoCicloDeVida.lifecycle.addObserver(observador)
        onDispose { donoDoCicloDeVida.lifecycle.removeObserver(observador) }
    }

    EstruturaDaTela(
        titulo = stringResource(R.string.app_home_entry_onboarding),
        acoes = {
            TextButton(onClick = aoPular) {
                Text(stringResource(R.string.app_action_skip))
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column {
                    Text(
                        text = stringResource(
                            R.string.app_onboarding_step,
                            etapa + 1,
                            QUANTIDADE_DE_ETAPAS
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.size(8.dp))
                    LinearProgressIndicator(
                        progress = { (etapa + 1).toFloat() / QUANTIDADE_DE_ETAPAS },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item {
                Text(
                    text = stringResource(tituloDaEtapa(etapa)),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            item {
                Text(
                    text = stringResource(corpoDaEtapa(etapa)),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            when (etapa) {
                1 -> {
                    item {
                        LinhaDeEstadoComIcone(
                            stringResource(R.string.app_home_status_enabled),
                            estado.ativado
                        )
                    }
                    item {
                        Button(
                            onClick = { contexto.abrirConfiguracoesDoTeclado() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_onboarding_2_button))
                        }
                    }
                }
                2 -> {
                    item {
                        LinhaDeEstadoComIcone(
                            stringResource(R.string.app_home_status_active),
                            estado.ativo
                        )
                    }
                    item {
                        Button(
                            onClick = { contexto.escolherTeclado() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_onboarding_3_button))
                        }
                    }
                }
                3 -> {
                    item {
                        Button(
                            onClick = aoCriarComando,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_onboarding_4_button))
                        }
                    }
                }
                else -> Unit
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (etapa > 0) {
                        OutlinedButton(
                            onClick = { etapa-- },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.app_action_previous))
                        }
                    }
                    Button(
                        onClick = {
                            if (etapa < QUANTIDADE_DE_ETAPAS - 1) etapa++ else aoConcluir()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            stringResource(
                                if (etapa < QUANTIDADE_DE_ETAPAS - 1) {
                                    R.string.app_action_next
                                } else {
                                    R.string.app_onboarding_finish
                                }
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LinhaDeEstadoComIcone(rotulo: String, valor: Boolean?) {
    val texto = when (valor) {
        true -> stringResource(R.string.app_onboarding_status_done)
        false -> stringResource(R.string.app_onboarding_status_pending)
        null -> stringResource(R.string.app_onboarding_status_unknown)
    }
    val cor = when (valor) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(
                if (valor == true) R.drawable.ic_app_check else R.drawable.ic_app_warning
            ),
            contentDescription = null,
            tint = cor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.size(12.dp))
        Text(
            text = rotulo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(text = texto, style = MaterialTheme.typography.titleSmall, color = cor)
    }
}

private fun tituloDaEtapa(etapa: Int): Int = when (etapa) {
    0 -> R.string.app_onboarding_1_title
    1 -> R.string.app_onboarding_2_title
    2 -> R.string.app_onboarding_3_title
    3 -> R.string.app_onboarding_4_title
    else -> R.string.app_onboarding_5_title
}

private fun corpoDaEtapa(etapa: Int): Int = when (etapa) {
    0 -> R.string.app_onboarding_1_body
    1 -> R.string.app_onboarding_2_body
    2 -> R.string.app_onboarding_3_body
    3 -> R.string.app_onboarding_4_body
    else -> R.string.app_onboarding_5_body
}
