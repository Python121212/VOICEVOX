package dev.voicevox.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.voicevox.android.core.SaveTarget
import dev.voicevox.android.core.WavExportSettings

/**
 * WAV の保存設定（ファイル名・保存先）を編集するボトムシート。
 *
 * Android は Scoped Storage のため、保存先は「SAF で選んだフォルダ」「Music」
 * 「アプリ内」から選ぶ形にしている。フォルダ選択は Activity 側の SAF ランチャーに委譲する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSettingsSheet(
    export: ExportUiState,
    onDismiss: () -> Unit,
    onTargetChange: (SaveTarget) -> Unit,
    onTemplateChange: (String) -> Unit,
    onAutoNumberChange: (Boolean) -> Unit,
    onPickFolder: () -> Unit,
    onClearFolder: () -> Unit,
    onSave: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settings = export.settings

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("WAV の保存設定", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            // ---------------------------------------------------------- ファイル名
            Text("ファイル名", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = settings.fileNameTemplate,
                onValueChange = onTemplateChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                supportingText = {
                    Text(
                        "実際の名前: ${export.preview}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
            Text(
                "使えるタグ（タップで末尾に追加）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WavExportSettings.PLACEHOLDERS.forEach { (key, description) ->
                    AssistChip(
                        onClick = { onTemplateChange(settings.fileNameTemplate + "{$key}") },
                        label = { Text("{$key}", fontSize = 11.sp) },
                        leadingIcon = {
                            Text(description, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("同名ファイルは連番にする", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "_2, _3 … を付けます。オフにすると上書きします。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.autoNumber, onCheckedChange = onAutoNumberChange)
            }

            HorizontalDivider()

            // ---------------------------------------------------------- 保存先
            Text("保存先", style = MaterialTheme.typography.titleSmall)
            TargetRow(
                label = "選択したフォルダ",
                description =
                    settings.folderLabel?.let { "現在: $it" }
                        ?: "フォルダを選ぶと、その中に保存します（Android の制限でアプリが自由に場所を選べないため）",
                selected = settings.target == SaveTarget.Folder,
                onSelect = { onTargetChange(SaveTarget.Folder) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickFolder) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  フォルダを選ぶ")
                }
                if (settings.folderUri != null) {
                    TextButton(onClick = onClearFolder) { Text("解除") }
                }
            }
            TargetRow(
                label = "Music/VOICEVOX",
                description = "端末の Music フォルダ（アプリ専用）。権限不要で他アプリからも見えます。",
                selected = settings.target == SaveTarget.Music,
                onSelect = { onTargetChange(SaveTarget.Music) },
            )
            TargetRow(
                label = "アプリ専用領域",
                description = "他アプリからは見えませんが、確実に保存できます。",
                selected = settings.target == SaveTarget.AppStorage,
                onSelect = { onTargetChange(SaveTarget.AppStorage) },
            )

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("現在の保存先", style = MaterialTheme.typography.labelSmall)
                    Text(export.targetLabel, style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = onSave, enabled = !export.saving) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (export.saving) "  保存中…" else "  保存する")
                }
            }
        }
    }
}

@Composable
private fun TargetRow(
    label: String,
    description: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(12.dp),
                )
                .clickable(onClick = onSelect)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 保存直後に出す小さな確認バンドル（トースト用の文言）。 */
fun exportToastMessage(saved: dev.voicevox.android.core.SavedAudio): String =
    "${saved.displayName} を ${saved.locationLabel} に保存しました"
