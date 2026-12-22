package com.fernandogodinho.teclado.ui.screens

import com.fernandogodinho.teclado.ui.theme.Ic
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fernandogodinho.teclado.R
import android.content.Intent
import android.net.Uri
import com.fernandogodinho.teclado.core.DeviceProfile
import com.fernandogodinho.teclado.core.OemTips
import com.fernandogodinho.teclado.core.ProjectInfo
import com.fernandogodinho.teclado.tecladoApp
import com.fernandogodinho.teclado.models.ModelCatalog
import com.fernandogodinho.teclado.models.formatBytes
import com.fernandogodinho.teclado.ui.MainActivity
import com.fernandogodinho.teclado.ui.SetupState
import com.fernandogodinho.teclado.ui.components.Gap
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.fernandogodinho.teclado.ui.components.ActionCard
import com.fernandogodinho.teclado.ui.components.GroupDivider
import com.fernandogodinho.teclado.ui.components.NavRow
import com.fernandogodinho.teclado.ui.components.SectionTitle
import com.fernandogodinho.teclado.ui.components.SettingsGroup

@Composable
fun AppLogo(size: Int = 64) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.27f).dp)).background(Brush.radialGradient(listOf(Color(0xFF5A3721), Color(0xFF2A170C)))),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.marca), null, modifier = Modifier.size((size * 0.52f).dp))
    }
}

@Composable
fun OnboardingScreen(
    setup: SetupState,
    onEnable: () -> Unit,
    onSelect: () -> Unit,
    onMic: () -> Unit,
    onModels: () -> Unit,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    val ram = DeviceProfile.totalRamGb(context)
    val (speech, text) = ModelCatalog.recommended(ram)
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 22.dp),
    ) {
        Gap(36)
        AppLogo(68)
        Gap(22)
        Text("Fale. O texto sai pronto.", style = MaterialTheme.typography.displaySmall)
        Gap(12)
        Text(
            "Este teclado escreve o que você diz e revisa o português no próprio celular. Nenhum áudio sai do aparelho.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Gap(26)

        StepCard(1, "Ative o teclado", "Nas configurações de teclado do Android.", setup.enabled, "Ativar", onEnable)
        Gap(8)
        StepCard(2, "Escolha este teclado", "Ele passa a abrir em todos os aplicativos.", setup.selected, "Selecionar", onSelect, enabled = setup.enabled)
        Gap(8)
        StepCard(3, "Permita o microfone", "Só é usado enquanto você dita.", setup.micGranted, "Permitir", onMic)
        Gap(8)
        StepCard(
            4,
            "Baixe os modelos de IA",
            "Um para ouvir (${speech.name}) e um para revisar (${text.name}). São ${formatBytes(speech.sizeBytes + text.sizeBytes + (text.companion?.sizeBytes ?: 0))}, uma vez só.",
            setup.speechModelReady,
            "Escolher",
            onModels,
        )

        Gap(28)
        Button(
            onClick = onFinish,
            enabled = setup.complete,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp),
        ) {
            Text("Começar a usar")
        }
        TextButton(onClick = onFinish, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Configurar depois")
        }
        Gap(20)
    }
}

@Composable
private fun StepCard(
    number: Int,
    title: String,
    description: String,
    done: Boolean,
    action: String,
    onAction: () -> Unit,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (done) scheme.surfaceContainerLow.copy(alpha = 0.55f) else scheme.surfaceContainerLow).padding(18.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(34.dp), contentAlignment = Alignment.CenterStart) {
                if (done) Icon(Ic.checkCircle, "Feito", tint = scheme.tertiary, modifier = Modifier.size(27.dp))
                else Text("$number", style = MaterialTheme.typography.headlineMedium, color = scheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (done) scheme.onSurfaceVariant else scheme.onSurface)
                if (!done) {
                    Text(description, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Gap(6)
                    Button(onClick = onAction, enabled = enabled) { Text(action) }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    setup: SetupState,
    navigate: (String) -> Unit,
    onEnable: () -> Unit,
    onSelect: () -> Unit,
    onMic: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.tecladoApp
    val settings by app.settings.settings.collectAsState()
    val installed by app.models.installed.collectAsState()
    val speech = remember(installed, settings) { app.engines.selectedSpeechModel(settings) }
    val text = remember(installed, settings) { app.engines.selectedTextModel(settings) }
    var tryText by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 18.dp),
    ) {
        Gap(24)
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogo(52)
            Spacer(Modifier.width(15.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                Text(
                    if (setup.complete) "Pronto para ditar" else "Falta terminar a configuração",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (setup.complete) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                )
            }
        }

        AnimatedVisibility(!setup.complete) {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!setup.enabled) ActionCard("O teclado está desativado", "", "Ativar", icon = Ic.warning, alert = true, onAction = onEnable)
                else if (!setup.selected) ActionCard("Outro teclado está em uso", "", "Usar este", icon = Ic.warning, alert = true, onAction = onSelect)
                if (!setup.micGranted) ActionCard("O microfone não foi permitido", "", "Permitir", icon = Ic.mic, alert = true, onAction = onMic)
                if (!setup.speechModelReady) ActionCard("Falta o modelo de voz", "Sem ele não dá para ditar.", "Escolher", icon = Ic.download, alert = true) { navigate(MainActivity.ROUTE_MODELS) }
            }
        }

        val updates by app.updates.status.collectAsState()
        if (updates.appUpdateAvailable) {
            Gap(16)
            ActionCard(
                "Versão ${updates.appRelease?.versionName} disponível",
                updates.appRelease?.notes?.ifBlank { null } ?: "Instala por cima desta, sem perder nada.",
                "Baixar", icon = Ic.download,
            ) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ProjectInfo.DOWNLOAD_PAGE))) }
        } else if (setup.complete && updates.modelUpdates.isNotEmpty()) {
            Gap(16)
            ActionCard(
                "Há modelos melhores para baixar",
                updates.modelUpdates.joinToString("\n") { (_, newer) -> "${newer.name}: ${newer.description}" },
                "Ver modelos", icon = Ic.sparkle,
            ) { navigate(MainActivity.ROUTE_MODELS) }
        }

        Gap(18)
        OutlinedTextField(
            value = tryText,
            onValueChange = { tryText = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp),
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = { Text("Toque aqui e experimente ditar.", style = MaterialTheme.typography.bodyLarge) },
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedBorderColor = Color.Transparent,
            ),
        )

        SectionTitle("Ditado e revisão")
        SettingsGroup {
            NavRow(Ic.mic, "Ditado", subtitle = "${settings.language.label}, ${settings.polishStyle.label.replaceFirstChar { it.lowercase() }}") { navigate(MainActivity.ROUTE_DICTATION) }
            GroupDivider()
            NavRow(Ic.cpu, "Modelos de IA", subtitle = listOfNotNull(speech?.name, text?.name).joinToString(" e ").ifEmpty { "Nenhum baixado" }) { navigate(MainActivity.ROUTE_MODELS) }
            GroupDivider()
            val bench by app.benchmark.state.collectAsState()
            NavRow(Ic.gauge, "Teste de velocidade", subtitle = if (bench.report != null) "Já medido neste celular" else "Ajusta a IA ao processador deste celular") { navigate(MainActivity.ROUTE_BENCHMARK) }
            GroupDivider()
            NavRow(Ic.book, "Vocabulário", subtitle = "Nomes e termos que você usa", trailing = settings.vocabulary.size.takeIf { it > 0 }?.toString()) { navigate(MainActivity.ROUTE_VOCABULARY) }
        }
        SectionTitle("Digitação")
        SettingsGroup {
            NavRow(Ic.keyboard, "Teclado", subtitle = "Tema ${settings.keyboardTheme.label}, correção e gestos") { navigate(MainActivity.ROUTE_KEYBOARD) }
            GroupDivider()
            NavRow(Ic.bookmark, "Respostas salvas", subtitle = "Assinatura, endereço e o que você repete") { navigate(MainActivity.ROUTE_SNIPPETS) }
            GroupDivider()
            NavRow(Ic.tv, "Digitar na TV", subtitle = "Escreva e dite na TV pelo celular") { navigate(MainActivity.ROUTE_TV) }
        }
        if (OemTips.isHuaweiFamily) {
            Gap(20)
            ActionCard(
                "Senhas nos celulares ${OemTips.brandName}",
                "Nos campos de senha, a ${OemTips.brandName} abre o teclado dela. Para usar este, desligue “Teclado seguro” nas configurações de idioma e entrada.",
                "Abrir configurações", icon = Ic.lock,
            ) { OemTips.openKeyboardSettings(context) }
        }
        Gap(20)
        SettingsGroup {
            NavRow(Ic.shield, "Privacidade e sobre") { navigate(MainActivity.ROUTE_ABOUT) }
            GroupDivider()
            NavRow(Ic.heart, "Apoiar o projeto") { navigate(MainActivity.ROUTE_SUPPORT) }
        }
        Gap(32)
    }
}
