package dev.voicevox.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/**
 * エディタ画面。
 *
 * 構成は VOICEVOX エディタに寄せている:
 *  - 上: 話者選択
 *  - 中: テキスト入力
 *  - 下: アクセント句（句ごとに「どこまで高いか」を編集）
 *  - 最下: 話速 / 音高 / 抑揚 / 音量 スライダー
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onExport: (File) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showTuning by remember { mutableStateOf(true) }

    if (state.phase == EditorPhase.NeedsModel) {
        ModelDownloadScreen(viewModel = viewModel, onBack = viewModel::backToEditor)
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("VOICEVOX", fontWeight = FontWeight.Bold)
                        Text(
                            "オンデバイス音声合成",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showTuning = !showTuning }) {
                        Icon(Icons.Default.Tune, contentDescription = "調整")
                    }
                    IconButton(onClick = { viewModel.showCredits(true) }) {
                        Icon(Icons.Default.Info, contentDescription = "クレジット")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state.phase) {
                EditorPhase.Initializing -> InitializingCard()
                EditorPhase.Failed ->
                    ErrorCard(state.errorMessage ?: "初期化に失敗しました", viewModel::clearError)
                EditorPhase.NeedsModel,
                EditorPhase.Ready -> Unit
            }

            if (state.voices.isNotEmpty()) {
                SectionHeader("話者") {
                    OutlinedButton(onClick = viewModel::openModelPicker) { Text("モデル管理") }
                }
                VoiceSelector(
                    voices = state.voices,
                    selected = state.selectedVoice,
                    onSelect = viewModel::onVoiceSelected,
                )
            }

            OutlinedTextField(
                value = state.text,
                onValueChange = viewModel::onTextChange,
                label = { Text("読み上げるテキスト") },
                modifier = Modifier.fillMaxWidth().height(140.dp),
                supportingText = {
                    Text(
                        if (state.analyzing) "解析中…" else "${state.text.length} 文字",
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )

            if (state.phrases.isNotEmpty()) {
                AccentEditor(
                    phrases = state.phrases,
                    onShiftAccent = viewModel::shiftAccent,
                    onToggleInterrogative = viewModel::toggleInterrogative,
                )
            }

            if (showTuning) {
                TuningCard(
                    speed = state.speedScale,
                    pitch = state.pitchScale,
                    intonation = state.intonationScale,
                    volume = state.volumeScale,
                    onSpeed = viewModel::onSpeedChange,
                    onPitch = viewModel::onPitchChange,
                    onIntonation = viewModel::onIntonationChange,
                    onVolume = viewModel::onVolumeChange,
                )
            }

            PlaybackBar(
                hasWav = state.hasWav,
                synthesizing = state.synthesizing,
                playing = state.playing,
                progress = state.playbackProgress,
                onPlay = viewModel::play,
                onStop = viewModel::stop,
                onExport = { viewModel.exportWav(onExport) },
            )

            if (state.errorMessage != null && state.phase != EditorPhase.Failed) {
                Text(
                    state.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Text(
                text = "音声を公開する際は「${viewModel.creditForCurrentVoice()}」のクレジット表記が必要です。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }

    if (state.showCredits) {
        CreditsScreen(
            currentCredit = viewModel.creditForCurrentVoice(),
            onDismiss = { viewModel.showCredits(false) },
        )
    }
}

/** 見出し + 右側のアクション（タイトル行）。 */
@Composable
private fun SectionHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
private fun InitializingCard() {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            Column {
                Text("エンジンを準備しています", fontWeight = FontWeight.SemiBold)
                Text(
                    "初回は ONNX Runtime の読み込みに数秒かかります",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onDismiss: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("エラー", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
            Text(message, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onDismiss) { Text("閉じる") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceSelector(
    voices: List<VoiceOption>,
    selected: VoiceOption?,
    onSelect: (VoiceOption) -> Unit,
    ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            voices.forEach { voice ->
                FilterChip(
                    selected = voice == selected,
                    onClick = { onSelect(voice) },
                    label = {
                        Text(
                            voice.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 13.sp,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun TuningCard(
    speed: Float,
    pitch: Float,
    intonation: Float,
    volume: Float,
    onSpeed: (Float) -> Unit,
    onPitch: (Float) -> Unit,
    onIntonation: (Float) -> Unit,
    onVolume: (Float) -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("調整", style = MaterialTheme.typography.titleSmall)
            SliderRow("話速", speed, 0.5f..2.0f, onSpeed) { "%.2fx".format(it) }
            SliderRow("音高", pitch, -0.15f..0.15f, onPitch) { "%+.2f".format(it) }
            SliderRow("抑揚", intonation, 0f..2.0f, onIntonation) { "%.2fx".format(it) }
            SliderRow("音量", volume, 0f..2.0f, onVolume) { "%.2fx".format(it) }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    format: (Float) -> String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(48.dp))
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
        )
        Text(
            format(value),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(56.dp),
        )
    }
}

@Composable
private fun PlaybackBar(
    hasWav: Boolean,
    synthesizing: Boolean,
    playing: Boolean,
    progress: Float,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onExport: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = if (playing) onStop else onPlay,
                enabled = !synthesizing,
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                if (synthesizing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("合成中…")
                } else {
                    Icon(
                        if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (playing) "停止" else "再生")
                }
            }
            OutlinedButton(
                onClick = onExport,
                enabled = !synthesizing && hasWav,
                modifier = Modifier.height(52.dp),
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("WAV")
            }
        }
        if (playing) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}
