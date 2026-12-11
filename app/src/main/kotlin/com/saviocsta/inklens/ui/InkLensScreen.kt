package com.saviocsta.inklens.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.nl.translate.TranslateLanguage
import com.saviocsta.inklens.model.ModelDownloadState
import com.saviocsta.inklens.model.RenderStyle
import com.saviocsta.inklens.model.SourceLanguage
import com.saviocsta.inklens.service.InkLensAccessibilityService
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InkLensScreen(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Translate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "InkLens",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tradução instantânea para Manhwa & Web",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    state.lastElapsedMs?.let { ms ->
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.padding(end = 12.dp)
                        ) {
                            Text(
                                text = "${ms} ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Card Principal: Status do Serviço e Bolha Flutuante
            item {
                ServiceControlCard(
                    serviceConnected = state.serviceConnected,
                    floatingEnabled = state.prefs.floatingEnabled,
                    onToggleFloating = { viewModel.setFloatingEnabled(!state.prefs.floatingEnabled) },
                    onOpenAccessibility = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenAppDetails = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    }
                )
            }

            // 2. Seletor de Idioma de Origem -> Português
            item {
                SectionCard(
                    title = "Idioma de origem → Português",
                    subtitle = "Escolha o idioma do manhwa ou da página que você está lendo"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SourceLanguage.entries.forEach { lang ->
                            val selected = state.prefs.sourceLanguage == lang
                            val ready = isLanguageReady(lang, state.modelStates)
                            LanguageChip(
                                language = lang,
                                selected = selected,
                                offlineReady = ready,
                                onClick = { viewModel.selectLanguage(lang) }
                            )
                        }
                    }
                }
            }

            // 3. Pacotes Offline (ML Kit)
            item {
                OfflineModelsCard(
                    modelStates = state.modelStates,
                    isDownloadingAll = state.isDownloadingAll,
                    onDownloadAll = { viewModel.downloadAllModels() },
                    onDownloadOne = { viewModel.downloadLanguage(it) },
                    onDeleteOne = { viewModel.deleteLanguage(it) }
                )
            }

            // 4. Estilo de Substituição e Leitura (Manhwa vs Web)
            item {
                SectionCard(
                    title = "Estilo de leitura e substituição",
                    subtitle = "Ajuste como o texto traduzido substitui o original na imagem"
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        RenderStyle.entries.forEachIndexed { index, style ->
                            SegmentedButton(
                                selected = state.prefs.renderStyle == style,
                                onClick = { viewModel.selectRenderStyle(style) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = RenderStyle.entries.size
                                )
                            ) {
                                Text(
                                    text = when (style) {
                                        RenderStyle.AUTO -> "Auto"
                                        RenderStyle.MANHWA -> "Manhwa"
                                        RenderStyle.WEB -> "Web"
                                    },
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = state.prefs.renderStyle.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Spacer(Modifier.height(12.dp))

                    SettingToggleRow(
                        title = "Sumir tradução ao rolar ou tocar na tela",
                        subtitle = "Remove o texto traduzido na hora em que você começa a rolar (funciona em qualquer app e navegador)",
                        checked = state.prefs.hideOnTouchOrScroll,
                        onCheckedChange = { viewModel.setHideOnTouchOrScroll(it) }
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Auto-traduzir ao parar de rolar",
                        subtitle = "Limpa ao rolar e traduz sozinho logo após parar (ótimo para webtoons)",
                        checked = state.prefs.autoTranslateOnScroll,
                        onCheckedChange = { viewModel.setAutoScroll(it) }
                    )

                    AnimatedVisibility(visible = state.prefs.autoTranslateOnScroll) {
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Espera após parar de rolar",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${state.prefs.scrollDebounceMs} ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = state.prefs.scrollDebounceMs.toFloat(),
                                onValueChange = { viewModel.setScrollDebounce((it / 50f).roundToInt() * 50L) },
                                valueRange = 250f..1200f
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Ignorar textos já em Português",
                        subtitle = "Evita retraduzir menus do celular ou trechos já traduzidos",
                        checked = state.prefs.skipPortuguese,
                        onCheckedChange = { viewModel.setSkipPortuguese(it) }
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Manter CAIXA ALTA nos balões",
                        subtitle = "Desativado deixa o português em caixa normal (leitura mais suave)",
                        checked = state.prefs.preserveAllCaps,
                        onCheckedChange = { viewModel.setPreserveAllCaps(it) }
                    )
                }
            }

            // 5. Aparência da Bolha Flutuante
            item {
                SectionCard(
                    title = "Bolha flutuante discreta",
                    subtitle = "1 toque traduz • Segurar abre menu rápido • Arraste para qualquer borda"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Opacidade", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${(state.prefs.bubbleOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = state.prefs.bubbleOpacity,
                        onValueChange = { viewModel.setBubbleOpacity(it) },
                        valueRange = 0.25f..1.0f
                    )

                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Tamanho", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${state.prefs.bubbleSizeDp} dp",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = state.prefs.bubbleSizeDp.toFloat(),
                        onValueChange = { viewModel.setBubbleSizeDp(it.roundToInt()) },
                        valueRange = 38f..60f
                    )
                }
            }

            // 6. Painel de Teste Embutido (Balões de Manhwa de Exemplo)
            item {
                InteractiveSandboxCard(selectedLanguage = state.prefs.sourceLanguage)
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ServiceControlCard(
    serviceConnected: Boolean,
    floatingEnabled: Boolean,
    onToggleFloating: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenAppDetails: () -> Unit
) {
    var showRestrictedTip by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (serviceConnected && floatingEnabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                serviceConnected && floatingEnabled -> MaterialTheme.colorScheme.secondary
                                serviceConnected -> MaterialTheme.colorScheme.primary
                                else -> Color(0xFFF59E0B)
                            }
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        serviceConnected && floatingEnabled -> "Bolha ativa e pronta para traduzir"
                        serviceConnected -> "Serviço pronto — bolha desligada"
                        else -> "Ative o serviço de acessibilidade (1 única vez)"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.height(10.dp))

            if (serviceConnected) {
                Text(
                    text = "Toque 1x na bolha para substituir o texto na tela inteira. Segure a bolha para selecionar área (Circule), mudar idioma ou ativar Auto-Scroll.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = onToggleFloating,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = if (floatingEnabled) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Icon(
                        imageVector = if (floatingEnabled) Icons.Rounded.Close else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (floatingEnabled) "Ocultar Bolha Flutuante" else "Ativar Bolha Flutuante",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (floatingEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { InkLensAccessibilityService.triggerTranslateNow() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Testar Tela", fontSize = 13.sp)
                        }
                        FilledTonalButton(
                            onClick = { InkLensAccessibilityService.triggerAreaSelectionNow() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.CropFree, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Circule / Área", fontSize = 13.sp)
                        }
                    }
                }
            } else {
                Text(
                    text = "O InkLens usa o serviço de acessibilidade apenas para capturar a imagem da tela localmente e desenhar a tradução por cima — 100% offline, sem enviar nada para servidores.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = onOpenAccessibility,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.AccessibilityNew, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Abrir Acessibilidade e Ativar InkLens", fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showRestrictedTip = !showRestrictedTip },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Apareceu 'Configuração restrita' no Android 13+?", fontSize = 12.5.sp)
                }

                AnimatedVisibility(visible = showRestrictedTip) {
                    Column(
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Por ser um APK instalado fora da Play Store, o Android exige liberar uma chave única:\n1. Toque em 'Abrir Informações do App' abaixo.\n2. Toque nos 3 pontinhos (⋮) no canto superior direito.\n3. Escolha 'Permitir configurações restritas'.\n4. Volte em Acessibilidade → Apps instalados → InkLens e ative.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(
                            onClick = onOpenAppDetails,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Settings, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Abrir Informações do App", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageChip(
    language: SourceLanguage,
    selected: Boolean,
    offlineReady: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val fg = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = language.shortLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = fg.copy(alpha = 0.85f)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = language.displayName,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = fg
        )
        if (offlineReady) {
            Spacer(Modifier.width(5.dp))
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Offline pronto",
                tint = if (selected) fg else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun OfflineModelsCard(
    modelStates: Map<String, ModelDownloadState>,
    isDownloadingAll: Boolean,
    onDownloadAll: () -> Unit,
    onDownloadOne: (String) -> Unit,
    onDeleteOne: (String) -> Unit
) {
    val items = listOf(
        Triple(TranslateLanguage.PORTUGUESE, "Português (base)", "Obrigatório para todos os idiomas"),
        Triple(TranslateLanguage.ENGLISH, "Inglês", "Scans em inglês e sites (~30 MB)"),
        Triple(TranslateLanguage.KOREAN, "Coreano", "Manhwas raw (~30 MB)"),
        Triple(TranslateLanguage.JAPANESE, "Japonês", "Mangás raw (~30 MB)"),
        Triple(TranslateLanguage.CHINESE, "Chinês", "Manhuas raw (~30 MB)"),
        Triple(TranslateLanguage.SPANISH, "Espanhol", "Scans e sites em espanhol (~30 MB)")
    )

    val allDownloaded = items.all { modelStates[it.first] == ModelDownloadState.DOWNLOADED }

    SectionCard(
        title = "Pacotes offline no aparelho",
        subtitle = "Baixe uma única vez para traduzir em ~250 ms sem depender de internet"
    ) {
        if (!allDownloaded) {
            FilledTonalButton(
                onClick = onDownloadAll,
                enabled = !isDownloadingAll,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isDownloadingAll) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Baixando pacotes offline...")
                } else {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Baixar Todos os Idiomas Offline")
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { (code, name, desc) ->
                val status = modelStates[code] ?: ModelDownloadState.NOT_DOWNLOADED
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when (status) {
                                ModelDownloadState.DOWNLOADED -> "Pronto offline"
                                ModelDownloadState.DOWNLOADING -> "Baixando pacote..."
                                ModelDownloadState.ERROR -> "Erro ao baixar — toque para tentar de novo"
                                ModelDownloadState.NOT_DOWNLOADED -> desc
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when (status) {
                                ModelDownloadState.DOWNLOADED -> MaterialTheme.colorScheme.secondary
                                ModelDownloadState.ERROR -> Color(0xFFF87171)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    when (status) {
                        ModelDownloadState.DOWNLOADING -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        ModelDownloadState.DOWNLOADED -> {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Baixado",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            if (code != TranslateLanguage.PORTUGUESE) {
                                IconButton(
                                    onClick = { onDeleteOne(code) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remover",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        ModelDownloadState.ERROR -> {
                            IconButton(
                                onClick = { onDownloadOne(code) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = "Tentar novamente",
                                    tint = Color(0xFFF87171)
                                )
                            }
                        }
                        ModelDownloadState.NOT_DOWNLOADED -> {
                            IconButton(
                                onClick = { onDownloadOne(code) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Baixar",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveSandboxCard(selectedLanguage: SourceLanguage) {
    val sampleDialogues = when (selectedLanguage) {
        SourceLanguage.KOREAN -> Pair(
            "잠깐... 너 정말 여기까지 혼자 온 거야?!",
            "걱정 마. 이번에는 내가 끝낼 테니까."
        )
        SourceLanguage.JAPANESE -> Pair(
            "待って！どうしてここにいるの！？",
            "大丈夫、今度こそ僕が守るよ。"
        )
        SourceLanguage.CHINESE -> Pair(
            "等等！你怎么会在这里？！",
            "别担心，这一次由我来解决。"
        )
        SourceLanguage.SPANISH -> Pair(
            "¡ESPERA! ¿DE VERDAD VINISTE SOLO HASTA AQUÍ?",
            "No te preocupes. Esta vez terminaré con esto."
        )
        else -> Pair(
            "WAIT... DID YOU REALLY COME ALL THE WAY HERE ALONE?!",
            "Don't worry. This time, I'll finish it myself."
        )
    }

    SectionCard(
        title = "Teste rápido de balões",
        subtitle = "Ative a bolha acima e toque nela aqui mesmo para ver o efeito sobre os balões"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Balão claro clássico de manhwa
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White)
                    .border(2.dp, Color(0xFF111827), RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = sampleDialogues.first,
                    color = Color(0xFF111827),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp
                )
            }

            // Balão escuro dramático de pensamento
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF111827))
                    .border(1.5.dp, Color(0xFF64748B), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = sampleDialogues.second,
                    color = Color(0xFFF8FAFC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun isLanguageReady(
    lang: SourceLanguage,
    states: Map<String, ModelDownloadState>
): Boolean {
    val ptReady = states[TranslateLanguage.PORTUGUESE] == ModelDownloadState.DOWNLOADED
    if (!ptReady) return false
    return when (lang) {
        SourceLanguage.AUTO_LATIN ->
            states[TranslateLanguage.ENGLISH] == ModelDownloadState.DOWNLOADED
        else -> {
            val code = lang.mlKitCode ?: return false
            states[code] == ModelDownloadState.DOWNLOADED
        }
    }
}
