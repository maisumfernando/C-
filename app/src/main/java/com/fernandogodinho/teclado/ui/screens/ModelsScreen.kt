package com.fernandogodinho.teclado.ui.screens

import com.fernandogodinho.teclado.ui.theme.Ic
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fernandogodinho.teclado.core.DeviceProfile
import com.fernandogodinho.teclado.core.OemTips
import com.fernandogodinho.teclado.tecladoApp
import com.fernandogodinho.teclado.models.DownloadState
import com.fernandogodinho.teclado.models.ModelCatalog
import com.fernandogodinho.teclado.models.ModelKind
import com.fernandogodinho.teclado.models.ModelSpec
import com.fernandogodinho.teclado.models.formatBytes
import androidx.compose.foundation.layout.PaddingValues
import com.fernandogodinho.teclado.ui.components.ActionCard
import com.fernandogodinho.teclado.ui.components.AppTopBar
import com.fernandogodinho.teclado.ui.components.Gap
import com.fernandogodinho.teclado.ui.components.MeterBars
import com.fernandogodinho.teclado.ui.components.Pill
import com.fernandogodinho.teclado.ui.components.NavRow
import com.fernandogodinho.teclado.ui.components.SectionNote
import com.fernandogodinho.teclado.ui.components.SectionTitle
import com.fernandogodinho.teclado.ui.components.SettingsGroup

@Composable
fun ModelsScreen(onBack: () -> Unit, onBenchmark: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.tecladoApp
    val settings by app.settings.settings.collectAsState()
    val installed by app.models.installed.collectAsState()
    val downloads by app.models.downloads.collectAsState(initial = emptyMap())
    val ram = remember { DeviceProfile.totalRamGb(context) }
    val (recSpeech, recText) = remember(ram) { ModelCatalog.recommended(ram) }
    val free = remember(installed, downloads.size) { DeviceProfile.freeStorageBytes(app.models.modelsDir) }
    var confirmDelete by remember { mutableStateOf<ModelSpec?>(null) }
    val catalogRevision by app.models.catalogRevision.collectAsState()
    val updates by app.updates.status.collectAsState()
    LaunchedEffect(Unit) {
        // Opening this screen is a good moment to look for newer models (validated catalog).
        if (settings.checkUpdates) runCatching { app.updates.check() }
    }

    val activeSpeech = app.engines.selectedSpeechModel(settings)?.id
    val activeText = app.engines.selectedTextModel(settings)?.id

    Scaffold(topBar = { AppTopBar("Modelos de IA", onBack) }, containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
        ) {
            if (updates.modelUpdates.isNotEmpty()) {
                UpdatesCard(updates.modelUpdates, downloads) { newer -> app.models.download(newer) }
                Gap(14)
            }
            if (downloads.values.any { it.running } && OemTips.aggressiveBackgroundLimits) {
                OemDownloadTip()
                Gap(14)
            }
            // Re-read the lists whenever the online catalog adds models.
            val speechModels = remember(catalogRevision, installed) { ModelCatalog.offered(ModelKind.SPEECH, installed) }
            val textModels = remember(catalogRevision, installed) { ModelCatalog.offered(ModelKind.TEXT, installed) }
            if (speechModels.none { it.id in installed } || textModels.none { it.id in installed }) {
                RecommendedPack(recSpeech, recText, ram, installed, downloads) {
                    app.models.download(recSpeech)
                    app.models.download(recText)
                }
                Gap(14)
            }
            // The extra file that makes an installed model write faster.
            textModels.filter { it.id in installed }.forEach { model ->
                val companion = model.companion?.takeIf { it.id !in installed } ?: return@forEach
                val running = downloads[companion.id]?.running == true
                ActionCard(
                    "Deixe o ${model.name} mais rápido",
                    "Um arquivo de ${formatBytes(companion.sizeBytes)} que adivinha as próximas palavras. O texto é o mesmo, só chega antes.",
                    if (running) "Baixando…" else "Baixar", icon = Ic.bolt,
                ) { if (!running) app.models.download(companion) }
                Gap(14)
            }
            // Files that a better model has replaced and that nobody uses any more.
            val replaced = (speechModels + textModels).filter { old ->
                old.id in installed && old.id != activeSpeech && old.id != activeText && (speechModels + textModels).any { it.id in installed && old.id in it.supersedes }
            }
            if (replaced.isNotEmpty()) {
                ActionCard(
                    "Libere ${formatBytes(replaced.sumOf { it.sizeBytes })}",
                    replaced.joinToString(" e ") { it.name } + (if (replaced.size == 1) " foi substituído e não está em uso." else " foram substituídos e não estão em uso."),
                    if (replaced.size == 1) "Remover" else "Remover os ${replaced.size}", icon = Ic.broom,
                ) { replaced.forEach { app.models.delete(it) } }
                Gap(14)
            }

            val card: @Composable (ModelSpec, String?, String) -> Unit = { spec, active, recommended ->
                ModelCard(
                    spec = spec,
                    installed = spec.id in installed,
                    active = spec.id == active,
                    recommended = spec.id == recommended,
                    download = downloads[spec.id],
                    tooBig = ram + 0.5 < spec.minRamGb,
                    onSelect = { if (spec.kind == ModelKind.SPEECH) app.settings.setSpeechModel(spec.id) else app.settings.setTextModel(spec.id) },
                    onDownload = { app.models.download(spec) },
                    onCancel = { app.models.cancel(spec) },
                    onDelete = { confirmDelete = spec },
                )
                Gap(8)
            }
            SectionTitle("Para ouvir")
            SectionNote("Transforma a sua voz em texto. Baixe só um: o Parakeet é o melhor para português.")
            speechModels.forEach { card(it, activeSpeech, recSpeech.id) }

            SectionTitle("Para revisar")
            SectionNote("Corrige o que foi ouvido e faz funcionar as ferramentas de IA do teclado.")
            textModels.forEach { card(it, activeText, recText.id) }

            Gap(10)
            SettingsGroup { NavRow(Ic.gauge, "Teste de velocidade", subtitle = "Mede os modelos e ajusta a IA a este celular", onClick = onBenchmark) }
            Gap(16)
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.Top) {
                Icon(Ic.shield, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Os arquivos vêm do Hugging Face, numa versão fixa, e são conferidos por SHA-256 antes do uso. " +
                        "Espaço livre: ${formatBytes(free)} · Memória do aparelho: ${"%.0f".format(ram)} GB.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Gap(28)
        }
    }

    confirmDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remover ${spec.name}?") },
            text = { Text("Libera ${formatBytes(spec.sizeBytes)}. Você pode baixar de novo quando quiser.") },
            confirmButton = {
                TextButton(onClick = {
                    app.engines.releaseAll()
                    app.models.delete(spec)
                    confirmDelete = null
                }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun RecommendedPack(speech: ModelSpec, text: ModelSpec, ram: Double, installed: Set<String>, downloads: Map<String, DownloadState>, onDownload: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val pending = listOfNotNull(speech, text, text.companion).filter { it.id !in installed }
    val states = pending.mapNotNull { downloads[it.id] }.filter { it.running }
    val total = pending.sumOf { it.sizeBytes }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(scheme.primaryContainer).padding(22.dp)) {
        Text("O melhor para este celular", style = MaterialTheme.typography.headlineSmall)
        Gap(8)
        Text(
            "${speech.name} para ouvir e ${text.name} para revisar, escolhidos para ${"%.0f".format(ram)} GB de memória.",
            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
        )
        Gap(18)
        if (states.isEmpty()) {
            Button(onClick = onDownload, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 13.dp)) {
                Icon(Ic.download, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
                Text("Baixar ${formatBytes(total)}")
            }
            Gap(10)
            Text("De preferência no Wi-Fi. Continua mesmo se você sair daqui.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        } else {
            val done = pending.sumOf { spec -> downloads[spec.id]?.bytes ?: 0L }
            LinearProgressIndicator(progress = { if (total > 0) done.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
            Gap(8)
            Text("${formatBytes(done)} de ${formatBytes(total)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ModelCard(
    spec: ModelSpec,
    installed: Boolean,
    active: Boolean,
    recommended: Boolean,
    download: DownloadState?,
    tooBig: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (active) scheme.primaryContainer else scheme.surfaceContainerLow)
            .clickable(enabled = installed && !active, onClick = onSelect)
            .padding(18.dp)
            .animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(spec.name, style = MaterialTheme.typography.titleLarge)
                Gap(2)
                Text(
                    formatBytes(spec.sizeBytes + (spec.companion?.sizeBytes ?: 0)) + ", " + spec.license,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (active) Icon(Ic.checkCircle, "Em uso", tint = scheme.primary, modifier = Modifier.size(27.dp))
            else if (recommended) Pill("Recomendado")
            else Pill(spec.badge, container = scheme.surfaceVariant, content = scheme.onSurfaceVariant)
        }
        Gap(8)
        Text(spec.description, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        Gap(10)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MeterBars("Qualidade", spec.quality)
            MeterBars("Velocidade", spec.speed)
        }
        if (tooBig && !installed) {
            Gap(8)
            Text(
                "Pede ${spec.minRamGb} GB de memória. Neste celular pode ficar lento ou fechar.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.error,
            )
        }
        Gap(12)
        when {
            download != null && download.running -> {
                val label = when (download.phase) {
                    DownloadState.Phase.QUEUED -> "Aguardando conexão…"
                    DownloadState.Phase.VERIFYING -> "Conferindo o arquivo…"
                    else -> "${formatBytes(download.bytes)} de ${formatBytes(download.total)}"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (download.phase == DownloadState.Phase.VERIFYING || download.phase == DownloadState.Phase.QUEUED) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                        } else {
                            LinearProgressIndicator(
                                progress = { download.fraction },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            )
                        }
                        Gap(6)
                        Text(label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onCancel) { Text("Cancelar") }
                }
            }
            installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (active) {
                    Text("Em uso", style = MaterialTheme.typography.labelLarge, color = scheme.primary, fontWeight = FontWeight.SemiBold)
                } else {
                    FilledTonalButton(onClick = onSelect) { Text("Usar este") }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Ic.trash, "Remover", tint = scheme.onSurfaceVariant) }
            }
            else -> Column {
                if (download?.phase == DownloadState.Phase.FAILED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.warningCircle, null, tint = scheme.error, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(download.error ?: "O download falhou", style = MaterialTheme.typography.bodySmall, color = scheme.error)
                    }
                    Gap(8)
                }
                Box {
                    FilledTonalButton(onClick = onDownload) {
                        Icon(Ic.download, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if ((download?.bytes ?: 0L) > 0L) "Continuar" else "Baixar",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdatesCard(updates: List<Pair<ModelSpec, ModelSpec>>, downloads: Map<String, DownloadState>, onUpdate: (ModelSpec) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(scheme.primaryContainer).padding(22.dp)) {
        Text("Troque por modelos melhores", style = MaterialTheme.typography.headlineSmall)
        updates.forEach { (old, newer) ->
            Gap(16)
            Text(newer.name, style = MaterialTheme.typography.titleMedium)
            Text("No lugar do ${old.name}. ${newer.description}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Gap(8)
            val state = downloads[newer.id]
            if (state?.running == true) {
                LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
                Gap(6)
                Text(if (state.phase == DownloadState.Phase.VERIFYING) "Conferindo o arquivo…" else "${formatBytes(state.bytes)} de ${formatBytes(state.total)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            } else {
                Button(onClick = { onUpdate(newer) }) { Text("Baixar ${formatBytes(newer.sizeBytes + (newer.companion?.sizeBytes ?: 0))}") }
            }
        }
    }
}

@Composable
private fun OemDownloadTip() {
    val context = LocalContext.current
    ActionCard(
        "Mantenha esta tela aberta",
        "Os celulares ${OemTips.brandName} costumam pausar downloads em segundo plano. Se preferir sair, libere o app nas configurações de bateria.",
        "Configurações de bateria",
    ) { OemTips.openBatterySettings(context) }
}
