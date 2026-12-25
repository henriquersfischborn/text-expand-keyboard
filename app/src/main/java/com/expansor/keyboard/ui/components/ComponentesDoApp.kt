package com.expansor.keyboard.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expansor.keyboard.R

/** Moldura padrão de página: barra superior com botão de voltar opcional, FAB e barra de avisos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstruturaDaTela(
    titulo: String,
    aoVoltar: (() -> Unit)? = null,
    acoes: @Composable RowScope.() -> Unit = {},
    botaoFlutuante: @Composable () -> Unit = {},
    estadoDaBarraDeAvisos: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = titulo,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    if (aoVoltar != null) {
                        IconButton(onClick = aoVoltar, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.app_action_back)
                            )
                        }
                    }
                },
                actions = acoes,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        floatingActionButton = botaoFlutuante,
        snackbarHost = { if (estadoDaBarraDeAvisos != null) SnackbarHost(estadoDaBarraDeAvisos) },
        content = content
    )
}

/** Agrupa linhas dentro de uma superfície arredondada, a forma usada por todo bloco de ajustes. */
@Composable
fun CartaoDeGrupo(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

/** Linha fina entre duas linhas do mesmo [CartaoDeGrupo]. */
@Composable
fun DivisorDeLinha() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )
}

/** Título de seção usado entre grupos. */
@Composable
fun TituloDeSecao(texto: String, modifier: Modifier = Modifier) {
    Text(
        text = texto,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp)
    )
}

/** Linha com interruptor e uma explicação de uma linha, o cavalo de batalha da tela de ajustes. */
@Composable
fun LinhaDeAlternador(
    titulo: String,
    subtitulo: String,
    marcado: Boolean,
    aoMudarMarcado: (Boolean) -> Unit,
    ativado: Boolean = true,
    mostrarDivisor: Boolean = true
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(enabled = ativado, role = Role.Switch) { aoMudarMarcado(!marcado) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (ativado) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = subtitulo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(16.dp))
            Switch(
                checked = marcado,
                onCheckedChange = aoMudarMarcado,
                enabled = ativado
            )
        }
        if (mostrarDivisor) DivisorDeLinha()
    }
}

/** Linha somente leitura que navega para algum lugar: ícone, título, subtítulo, chevron. */
@Composable
fun LinhaDeNavegacao(
    icone: Painter?,
    titulo: String,
    subtitulo: String,
    aoClicar: () -> Unit,
    mostrarDivisor: Boolean = true,
    conteudoFinal: @Composable (() -> Unit)? = null
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClick = aoClicar)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icone != null) {
                Icon(
                    painter = icone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(text = titulo, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.size(2.dp))
                Text(
                    text = subtitulo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            if (conteudoFinal != null) {
                conteudoFinal()
            } else {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (mostrarDivisor) DivisorDeLinha()
    }
}

/**
 * Linha com um rótulo e um valor à direita (usada para contadores e informações somente
 * leitura).
 */
@Composable
fun LinhaDeInformacao(
    rotulo: String,
    valor: String,
    destaque: Boolean = false,
    mostrarDivisor: Boolean = true
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valor,
                style = MaterialTheme.typography.titleMedium,
                color = if (destaque) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        if (mostrarDivisor) DivisorDeLinha()
    }
}

/** Uma opção de uma linha de escolha única. */
data class Opcao<T>(val valor: T, val rotulo: String)

/**
 * Opções de escolha única em chips, com rolagem horizontal.
 *
 * Usado no lugar de uma lista suspensa porque toda opção continua visível (5 alturas de teclado,
 * 6 cores de destaque), o valor atual salta aos olhos e o controle inteiro ocupa uma linha de
 * altura.
 */
@Composable
fun <T> LinhaDeOpcoes(
    titulo: String,
    subtitulo: String,
    opcoes: List<Opcao<T>>,
    selecionada: T,
    aoSelecionar: (T) -> Unit,
    ativado: Boolean = true,
    mostrarDivisor: Boolean = true
) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = titulo, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.size(2.dp))
            Text(
                text = subtitulo,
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
                for (opcao in opcoes) {
                    FilterChip(
                        selected = opcao.valor == selecionada,
                        onClick = { aoSelecionar(opcao.valor) },
                        enabled = ativado,
                        label = { Text(opcao.rotulo) }
                    )
                }
            }
        }
        if (mostrarDivisor) DivisorDeLinha()
    }
}

/** Faixa explicativa, usada para a promessa de que "nada sai do aparelho". */
@Composable
fun FaixaDeAviso(texto: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = texto,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Estado vazio de tela inteira, com uma ação principal opcional. */
@Composable
fun EstadoVazio(
    titulo: String,
    mensagem: String,
    rotuloDeAcao: String? = null,
    aoAcionar: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = titulo,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = mensagem,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (rotuloDeAcao != null && aoAcionar != null) {
            Spacer(Modifier.size(20.dp))
            androidx.compose.material3.Button(onClick = aoAcionar) {
                Text(rotuloDeAcao)
            }
        }
    }
}

/** Diálogo de confirmação de dois botões, usado para ações destrutivas. */
@Composable
fun DialogoDeConfirmacao(
    titulo: String,
    mensagem: String,
    rotuloDeConfirmar: String,
    aoConfirmar: () -> Unit,
    aoDispensar: () -> Unit,
    rotuloDeDispensar: String = stringResource(R.string.app_action_cancel)
) {
    AlertDialog(
        onDismissRequest = aoDispensar,
        title = { Text(titulo) },
        text = { Text(mensagem) },
        confirmButton = {
            TextButton(onClick = aoConfirmar) {
                Text(rotuloDeConfirmar, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = aoDispensar) { Text(rotuloDeDispensar) }
        }
    )
}

/** Caixa usada para manter o conteúdo da tela livre do botão de ação flutuante. */
@Composable
fun EspacadorDoBotaoFlutuante() = Box(Modifier.size(88.dp))
