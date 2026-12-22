package com.fernandogodinho.teclado.ui.screens

import com.fernandogodinho.teclado.ui.theme.Ic
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import com.fernandogodinho.teclado.ime.ui.KeyboardPalette
import com.fernandogodinho.teclado.models.SpeechFamily
import com.fernandogodinho.teclado.ui.theme.FgTheme
import com.fernandogodinho.teclado.ui.theme.isDark
import com.fernandogodinho.teclado.ui.components.SectionNote
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.fernandogodinho.teclado.BuildConfig
import com.fernandogodinho.teclado.R
import com.fernandogodinho.teclado.core.DictationLanguage
import com.fernandogodinho.teclado.core.MIN_KEYBOARD_HEIGHT
import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.core.ProjectInfo
import com.fernandogodinho.teclado.core.OneHandedMode
import com.fernandogodinho.teclado.core.ThemeMode
import com.fernandogodinho.teclado.engine.NativeBridge
import com.fernandogodinho.teclado.tecladoApp
import com.fernandogodinho.teclado.ui.components.AppTopBar
import com.fernandogodinho.teclado.ui.components.Gap
import com.fernandogodinho.teclado.ui.components.GroupDivider
import com.fernandogodinho.teclado.ui.components.IconBadge
import com.fernandogodinho.teclado.ui.components.RadioRow
import com.fernandogodinho.teclado.ui.components.SectionTitle
import com.fernandogodinho.teclado.ui.components.SettingsGroup
import com.fernandogodinho.teclado.ui.components.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun SettingsPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = { AppTopBar(title, onBack) }, containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
        ) {
            content()
            Gap(32)
        }
    }
}

@Composable
fun DictationSettingsScreen(onBack: () -> Unit) {
    val app = LocalContext.current.tecladoApp
    val s by app.settings.settings.collectAsState()
    val repo = app.settings
    SettingsPage("Ditado", onBack) {
        SectionTitle("Estilo da revisão", first = true)
        SettingsGroup {
            PolishStyle.entries.forEach { style ->
                RadioRow(style.label, style.description, selected = s.polishStyle == style) {
                    repo.setPolishStyle(style)
                    app.appScope.launch { app.engines.prepareRevision(style) }
                }
            }
        }
        StyleExample(s.polishStyle)

        SectionTitle("Idioma")
        SettingsGroup {
            DictationLanguage.entries.forEach { lang ->
                RadioRow(
                    lang.label,
                    if (lang == DictationLanguage.PT) "Termos em inglês no meio da frase também são entendidos" else null,
                    selected = s.language == lang,
                ) { repo.setLanguage(lang) }
            }
        }

        SectionTitle("Enquanto você fala")
        SettingsGroup {
            SwitchRow("Revisar enquanto falo", "Em textos longos, as primeiras frases já ficam prontas antes de você terminar.", s.reviseWhileSpeaking) { repo.setReviseWhileSpeaking(it) }
            GroupDivider()
            SwitchRow("Escrever durante as pausas", "Fecha cada frase quando você respira. Desligue se as suas pausas estiverem cortando ideias.", s.pauseToTranscribe) { repo.setPauseToTranscribe(it) }
        }

        SectionTitle("Quando você termina")
        SettingsGroup {
            SwitchRow("Inserir direto no campo", "Desligue para ler antes de inserir.", s.autoInsert) { repo.setAutoInsert(it) }
            GroupDivider()
            SwitchRow("Adaptar o tom ao aplicativo", "Leve no WhatsApp e no Telegram, formal no e-mail e nos documentos.", s.adaptToneToApp) { repo.setAdaptToneToApp(it) }
        }

        SectionTitle("Memória e rapidez")
        SettingsGroup {
            SwitchRow("Deixar a voz pronta", "Carrega o modelo de voz assim que o teclado abre, para o ditado começar na hora.", s.keepReady) { repo.setKeepReady(it) }
            GroupDivider()
            SliderRow(
                "Guardar os modelos por ${s.keepModelsLoadedMinutes} min",
                "Depois do último uso. Menos tempo libera memória; mais tempo evita recarregar.",
                s.keepModelsLoadedMinutes.toFloat(), 1f..60f, onChange = { repo.setKeepLoadedMinutes(it.roundToInt()) },
            ) { "Guardar os modelos por ${it.roundToInt()} min" }
            val speech = app.engines.selectedSpeechModel(s)
            if (speech?.family == SpeechFamily.WHISPER) {
                GroupDivider()
                SwitchRow("Whisper acelerado", "Processa só o trecho falado em vez de janelas de 30 segundos.", s.fastTranscription) { repo.setFastTranscription(it) }
            }
        }
    }
}

/** A value on a scale. [label] describes the value under the finger while it moves. */
@Composable
private fun SliderRow(title: String, subtitle: String?, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit, label: (Float) -> String = { title }) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
        var v by remember(value) { mutableFloatStateOf(value) }
        Text(label(v), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(value = v, onValueChange = { v = it }, onValueChangeFinished = { onChange(v) }, valueRange = range, steps = steps)
    }
}

@Composable
private fun StyleExample(style: PolishStyle) {
    val scheme = MaterialTheme.colorScheme
    val input = "é então tipo amanhã eu vou chegar mais tarde né porque tenho médico às dez não pera às onze"
    val output = when (style) {
        PolishStyle.FORMAL -> "Amanhã chegarei mais tarde, pois tenho uma consulta médica às 11h."
        PolishStyle.NATURAL -> "Amanhã eu vou chegar mais tarde, porque tenho médico às 11h."
        PolishStyle.MESSAGE -> "Amanhã vou chegar mais tarde. Tenho médico às 11h."
        PolishStyle.OFF -> "Tipo amanhã eu vou chegar mais tarde porque tenho médico às 11h."
    }
    Column(Modifier.padding(horizontal = 6.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("“$input”", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        Crossfade(output, label = "exemplo") { Text(it, style = MaterialTheme.typography.titleLarge) }
    }
}

@Composable
fun KeyboardSettingsScreen(onBack: () -> Unit) {
    val app = LocalContext.current.tecladoApp
    val s by app.settings.settings.collectAsState()
    val repo = app.settings
    SettingsPage("Teclado", onBack) {
        Gap(6)
        KeyboardThemePicker(selected = s.keyboardTheme, dark = isDark(s.theme)) { repo.setKeyboardTheme(it) }
        Gap(18)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEachIndexed { i, mode ->
                SegmentedButton(selected = s.theme == mode, onClick = { repo.setTheme(mode) }, shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) { Text(mode.label) }
            }
        }

        SectionTitle("Teclas")
        SettingsGroup {
            SliderRow("Altura", null, s.keyboardHeight, MIN_KEYBOARD_HEIGHT..1f, steps = 5, onChange = { repo.setKeyboardHeight(it) }) { "Altura: ${(it * 100).roundToInt()}%" }
            GroupDivider()
            SwitchRow("Fileira de números", null, s.numberRow) { repo.setNumberRow(it) }
            GroupDivider()
            SwitchRow("Letra ampliada ao tocar", null, s.keyPopup) { repo.setKeyPopup(it) }
            GroupDivider()
            SwitchRow("Vibrar ao tocar", null, s.haptics) { repo.setHaptics(it) }
            GroupDivider()
            SwitchRow("Som ao tocar", null, s.sound) { repo.setSound(it) }
        }

        SectionTitle("Gestos")
        SettingsGroup {
            SwitchRow("Deslizar para escrever", "Passe o dedo pelas letras sem soltar. Apagar logo depois remove a palavra inteira.", s.swipeTyping) { repo.setSwipeTyping(it) }
            GroupDivider()
            SwitchRow("Segurar o espaço move o cursor", "O teclado inteiro vira um trackpad; um segundo dedo seleciona. Para trocar de teclado, segure o emoji.", s.spaceTrackpad) { repo.setSpaceTrackpad(it) }
            GroupDivider()
            SliderRow("Toque longo", "Quanto tempo segurar uma tecla para ver os acentos.", s.longPressDelayMs.toFloat(), 150f..700f, onChange = { repo.setLongPressDelay(it.roundToInt()) }) { "Toque longo: ${it.roundToInt()} ms" }
        }

        SectionTitle("Correção e sugestões")
        SettingsGroup {
            SwitchRow("Sugestões de palavras", "Segure uma sugestão para o teclado esquecê-la.", s.suggestions) { repo.setSuggestions(it) }
            GroupDivider()
            SwitchRow("Correção automática", "Acentos e letras trocadas, ao terminar a palavra. Apagar logo depois desfaz.", s.autoCorrect) { repo.setAutoCorrect(it) }
            GroupDivider()
            SwitchRow("Maiúsculas automáticas", "No início das frases", s.autoCapitalize) { repo.setAutoCapitalize(it) }
            GroupDivider()
            SwitchRow("Ponto com espaço duplo", null, s.doubleSpacePeriod) { repo.setDoubleSpacePeriod(it) }
        }

        SectionTitle("Uma mão")
        SettingsGroup {
            Column(Modifier.padding(18.dp)) {
                Text("Encosta as teclas em um lado da tela. Também liga pela barra do teclado.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Gap(12)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    OneHandedMode.entries.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = s.oneHanded == mode,
                            onClick = { repo.setOneHanded(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, OneHandedMode.entries.size),
                        ) { Text(mode.label) }
                    }
                }
            }
        }

        SectionTitle("Privacidade")
        SettingsGroup {
            SwitchRow(
                "Modo privado automático",
                "Liga em abas anônimas, no Signal, no Tor e em gerenciadores de senha: nada é aprendido nem guardado. Nos outros, use o botão da barra.",
                s.autoPrivateApps,
            ) { repo.setAutoPrivateApps(it) }
            GroupDivider()
            SwitchRow(
                "Aprender palavras novas",
                "As que você mantém mesmo quando o teclado sugere outra. Ficam só neste celular.",
                s.learnWords,
            ) { repo.setLearnWords(it) }
            GroupDivider()
            SwitchRow(
                "Sugerir colar o que acabou de copiar",
                "Um atalho por 3 minutos. Em campos de código, oferece só o código.",
                s.smartPaste,
            ) { repo.setSmartPaste(it) }
            GroupDivider()
            SwitchRow(
                "Guardar o que foi copiado",
                "Só na memória e por até uma hora. Senhas nunca entram.",
                s.clipboardHistory,
            ) { repo.setClipboardHistory(it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VocabularyScreen(onBack: () -> Unit) {
    val app = LocalContext.current.tecladoApp
    val s by app.settings.settings.collectAsState()
    val learned by app.learnedWords.words.collectAsState()
    var input by remember { mutableStateOf("") }
    val add = {
        input.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.forEach { app.settings.addVocabulary(it) }
        input = ""
    }
    SettingsPage("Vocabulário", onBack) {
        Text(
            "Nomes de pessoas, empresas, produtos e siglas. O ditado, a revisão e as sugestões passam a escrevê-los do seu jeito.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
        )
        Gap(14)
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Ana Luíza, Kubernetes, Itaú") },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            trailingIcon = { TextButton(onClick = add, enabled = input.isNotBlank()) { Text("Adicionar") } },
        )
        SectionTitle("Seus termos")
        if (s.vocabulary.isEmpty()) {
            Text("Nenhum termo ainda.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                s.vocabulary.sorted().forEach { term ->
                    InputChip(
                        selected = false,
                        onClick = { app.settings.removeVocabulary(term) },
                        label = { Text(term) },
                        trailingIcon = { Icon(Ic.x, "Remover", modifier = Modifier.size(16.dp)) },
                    )
                }
            }
        }
        SectionTitle("Aprendidas enquanto você digita")
        Text(
            if (learned.isEmpty()) "As palavras que você mantiver quando o teclado sugerir outra aparecem aqui." else "Toque em uma para esquecer.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            learned.sorted().forEach { word ->
                AssistChip(onClick = { app.learnedWords.remove(word) }, label = { Text(word) })
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var info by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        info = withContext(Dispatchers.Default) {
            runCatching {
                NativeBridge.ensureInitialized(context)
                NativeBridge.cpuPlan().let { "${it[0]} núcleos rápidos de ${it[1]} (${it[2]} linhas de execução)" }
            }.getOrDefault("Indisponível")
        }
    }
    SettingsPage("Privacidade e sobre", onBack) {
        Text("O que você fala e escreve fica no celular.", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = 12.dp))
        SectionNote(
            "O áudio existe só na memória, enquanto você dita, e é apagado em seguida. A internet serve para baixar os modelos e, se você deixar, para saber se há versão nova. " +
                "O que você escreve em “Digitar na TV” vai direto para a sua TV, pelo Wi-Fi de casa. Não há conta, anúncio nem coleta de dados.",
        )
        SectionTitle("Atualizações")
        val app = context.tecladoApp
        val st by app.settings.settings.collectAsState()
        SettingsGroup {
            SwitchRow(
                "Procurar atualizações",
                "De tempos em tempos, no GitHub do projeto. Nada é baixado sem você tocar.",
                st.checkUpdates,
            ) { app.settings.setCheckUpdates(it) }
        }

        SectionTitle("Créditos")
        SettingsGroup {
            listOf(
                "whisper.cpp e llama.cpp" to "ggml-org, MIT",
                "Parakeet v3" to "NVIDIA, CC BY 4.0",
                "Whisper" to "OpenAI, MIT",
                "Gemma 4" to "Google, Apache 2.0",
                "Qwen 3.5" to "Alibaba Qwen, Apache 2.0",
                "Silero VAD" to "Silero Team, MIT",
                "Lista de palavras" to "FrequencyWords (Hermit Dave), CC BY-SA 4.0",
                "Red Hat Display e Text" to "Red Hat, SIL OFL 1.1",
                "Phosphor Icons" to "MIT",
                "Emojis" to "Unicode, Unicode License",
            ).forEachIndexed { i, (name, detail) ->
                if (i > 0) GroupDivider()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        SectionTitle("Este celular")
        SettingsGroup {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                IconBadge(Ic.cpu)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                    Gap(4)
                    Text(
                        info.ifEmpty { "Carregando…" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Gap(12)
        TextButton(
            onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ProjectInfo.SOURCE_CODE)))
            },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) { Text("Código-fonte no GitHub") }
    }
}


/** Small keyboards to choose from, one per theme, side by side. */
@Composable
fun KeyboardThemePicker(selected: FgTheme, dark: Boolean, onSelect: (FgTheme) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selected.ordinal - 1).coerceAtLeast(0))
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
        items(FgTheme.entries) { theme ->
            val c = remember(theme, dark) { KeyboardPalette.of(theme, dark) }
            val chosen = theme == selected
            val ring by animateDpAsState(if (chosen) 3.dp else 0.dp, label = "escolhido")
            Column(
                Modifier
                    .width(148.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .selectable(chosen, role = Role.RadioButton) { onSelect(theme) }
                    .background(c.background)
                    .border(ring, if (chosen) c.accent else Color.Transparent, RoundedCornerShape(24.dp))
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(theme.label, color = c.text, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(theme.note, color = c.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 2, minLines = 2)
                Gap(4)
                val key = @Composable { weight: Float, color: Color, letter: String, scope: RowScope ->
                    with(scope) {
                        Box(Modifier.weight(weight).height(22.dp).clip(RoundedCornerShape(6.dp)).background(color), contentAlignment = Alignment.Center) {
                            if (letter.isNotEmpty()) Text(letter, color = c.text, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                listOf("qwert", "asdfg").forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { key(1f, c.key, it.toString(), this) } } }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    key(1.2f, c.functionKey, "", this)
                    key(2.8f, c.key, "", this)
                    key(1.2f, c.accent, "", this)
                }
            }
        }
    }
}
