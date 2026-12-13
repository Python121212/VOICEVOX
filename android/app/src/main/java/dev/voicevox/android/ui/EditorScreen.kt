package dev.voicevox.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.FolderOpen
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import java.util.Locale

/**
 * エディタ画面。
 *
 * 構成は VOICEVOX エディタに寄せている:
 *  - 上: 話者選択
 *  - 中: テキスト入力
 *  - 下: アクセント句（高さ / ピッチ / 長さの 3 モードで編集）
 *  - 最下: 話速 / 音高 / 抑揚 / 音量 / 無音 スライダー
 *  - WAV: ファイル名と保存先を設定してから保存（共有シートも出せる）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onPickExportFolder: () -> Unit,
    onShare: (dev.voicevox.android.core.SavedAudio) -> Unit,
    onSaved: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showTuning by remember { mutableStateOf(true) }
    var showExportSheet by remember { mutableStateOf(false) }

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
                    IconButton(onClick = { showExportSheet = true }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "保存設定")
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
                    mode = state.fineEditMode,
                    selectedMora = state.selectedMora,
                    moraEdited = state.moraEdited,
                    onModeChange = viewModel::setFineEditMode,
                    onShiftAccent = viewModel::shiftAccent,
                    onToggleInterrogative = viewModel::toggleInterrogative,
                    onMoraClick = viewModel::selectMora,
                    onPhrasePitchShift = viewModel::shiftPhrasePitch,
                    onResetEdits = viewModel::resetMoraEdits,
                )

                if (state.fineEditMode != FineEditMode.Accent) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            MoraFineTuner(
                                selected = viewModel.selectedMoraInfo(),
                                mode = state.fineEditMode,
                                onPitchChange = viewModel::setMoraPitch,
                                onLengthChange = viewModel::setMoraLength,
                            )
                        }
                    }
                }
            }

            if (showTuning) {
                TuningCard(
                    state = state,
                    onSpeed = viewModel::onSpeedChange,
                    onPitch = viewModel::onPitchChange,
                    onIntonation = viewModel::onIntonationChange,
                    onVolume = viewModel::onVolumeChange,
                    onPre = viewModel::onPrePhonemeChange,
                    onPost = viewModel::onPostPhonemeChange,
                    onSamplingRate = viewModel::onSamplingRateChange,
                )
            }

            PlaybackBar(
                hasWav = state.hasWav,
                synthesizing = state.synthesizing,
                playing = state.playing,
                progress = state.playbackProgress,
                export = state.export,
                onPlay = viewModel::play,
                onStop = viewModel::stop,
                onSave = { showExportSheet = true },
                onShare = {
                    state.export.lastSaved?.let(onShare)
                        ?: viewModel.exportWav { saved -> onShare(saved) }
                },
            )

            if (state.lastSynthesisMs != null) {
                val ms = state.lastSynthesisMs ?: 0L
                val seconds = state.lastAudioSeconds ?: 0.0
                val rtf = if (seconds > 0) (ms / 1000.0) / seconds else 0.0
                Text(
                    text = "合成: ${ms}ms / 音声 ${String.format(Locale.JAPAN, "%.2f", seconds)}秒" +
                        if (rtf > 0) "（実時間の ${String.format(Locale.JAPAN, "%.2f", rtf)} 倍）" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // デリゲートプロパティ（by collectAsStateWithLifecycle）はスマートキャストできないため
            // ローカル変数に受けてから分岐する
            val message = state.errorMessage
            if (message != null && state.phase != EditorPhase.Failed) {
                Text(
                    text = message,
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

    if (showExportSheet) {
        ExportSettingsSheet(
            export = state.export,
            onDismiss = { showExportSheet = false },
            onTargetChange = viewModel::onSaveTargetChange,
            onTemplateChange = viewModel::onFileNameTemplateChange,
            onAutoNumberChange = viewModel::onAutoNumberChange,
            onPickFolder = onPickExportFolder,
            onClearFolder = viewModel::clearFolder,
            onSave = {
                viewModel.exportWav { saved ->
                    showExportSheet = false
                    onSaved(exportToastMessage(saved))
                }
            },
        )
    }

    if (state.showCredits) {
        CreditsScreen(
            currentCredit = viewModel.creditForCurrentVoice(),
            onDismiss = { viewModel.showCredits(false) },
        )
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
    state: EditorUiState,
    onSpeed: (Float) -> Unit,
    onPitch: (Float) -> Unit,
    onIntonation: (Float) -> Unit,
    onVolume: (Float) -> Unit,
    onPre: (Float) -> Unit,
    onPost: (Float) -> Unit,
    onSamplingRate: (Int) -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("調整", style = MaterialTheme.typography.titleSmall)
            // format が最後の引数なので、末尾ラムダではなく名前付き引数で渡す
            SliderRow(
                label = "話速",
                value = state.speedScale,
                range = 0.5f..2.0f,
                onChange = onSpeed,
                format = { String.format(Locale.JAPAN, "%.2fx", it) },
            )
            SliderRow(
                label = "音高",
                value = state.pitchScale,
                range = -0.15f..0.15f,
                onChange = onPitch,
                format = { String.format(Locale.JAPAN, "%+.2f", it) },
            )
            SliderRow(
                label = "抑揚",
                value = state.intonationScale,
                range = 0f..2.0f,
                onChange = onIntonation,
                format = { String.format(Locale.JAPAN, "%.2fx", it) },
            )
            SliderRow(
                label = "音量",
                value = state.volumeScale,
                range = 0f..2.0f,
                onChange = onVolume,
                format = { String.format(Locale.JAPAN, "%.2fx", it) },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("無音とサンプリングレート", style = MaterialTheme.typography.labelMedium)
            SliderRow(
                label = "前の無音",
                value = state.prePhonemeLength,
                range = 0f..1.5f,
                onChange = onPre,
                format = { String.format(Locale.JAPAN, "%.2f 秒", it) },
            )
            SliderRow(
                label = "後の無音",
                value = state.postPhonemeLength,
                range = 0f..1.5f,
                onChange = onPost,
                format = { String.format(Locale.JAPAN, "%.2f 秒", it) },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("サンプリング", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(76.dp))
                SingleChoiceSegmentedButtonRow {
                    EditorViewModel.SAMPLING_RATES.forEachIndexed { index, rate ->
                        SegmentedButton(
                            selected = state.outputSamplingRate == rate,
                            onClick = { onSamplingRate(rate) },
                            shape = SegmentedButtonDefaults.itemShape(index, EditorViewModel.SAMPLING_RATES.size),
                            label = { Text("${rate / 1000}kHz", fontSize = 11.sp) },
                        )
                    }
                }
            }
            Text(
                "サンプリングレートは CORE の制約で 24kHz の倍数のみ選べます。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlaybackBar(
    hasWav: Boolean,
    synthesizing: Boolean,
    playing: Boolean,
    progress: Float,
    export: ExportUiState,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = if (playing) onStop else onPlay,
                enabled = !synthesizing || playing,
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
                onClick = onSave,
                enabled = !synthesizing && !export.saving,
                modifier = Modifier.height(52.dp),
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("保存")
            }
            OutlinedButton(
                onClick = onShare,
                enabled = !synthesizing && hasWav,
                modifier = Modifier.height(52.dp),
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
            }
        }
        Text(
            text = "保存先: ${export.targetLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "ファイル名: ${export.preview}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (playing) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}
