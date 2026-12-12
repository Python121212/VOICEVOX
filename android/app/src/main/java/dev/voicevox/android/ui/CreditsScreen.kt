package dev.voicevox.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.voicevox.android.core.VoiceModelCatalog

/**
 * クレジット画面。
 *
 * VOICEVOX の音声を公開する際は「VOICEVOX:キャラクター名」の表記が必須なので、
 * コピーしやすい形で常に表示できるようにしておく。
 */
@Composable
fun CreditsScreen(
    currentCredit: String,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("クレジット / ライセンス") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "このアプリで生成した音声を公開する場合、次の表記が必要です。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    currentCredit.ifEmpty { "VOICEVOX:（話者名）" },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "ソフトウェア",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    """
                    VOICEVOX CORE — MIT License
                    Copyright (c) VOICEVOX
                    https://github.com/VOICEVOX/voicevox_core

                    Open JTalk — 修正 BSD ライセンス
                    Copyright (c) 2009, Nagoya Institute of Technology

                    ONNX Runtime — MIT License
                    Copyright (c) Microsoft Corporation
                    """.trimIndent(),
                    style = MaterialTheme.typography.labelSmall,
                )
                TextButton(onClick = { uriHandler.openUri(VoiceModelCatalog.TERMS_URL) }) {
                    Text("音声モデルの利用規約")
                }
                Text(
                    "本アプリは VOICEVOX 非公式のサードパーティ実装です。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
        modifier = Modifier.fillMaxWidth(),
    )
}
