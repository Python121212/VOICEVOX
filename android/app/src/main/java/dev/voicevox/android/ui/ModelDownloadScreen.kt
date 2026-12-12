package dev.voicevox.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.voicevox.android.core.ModelRepository
import dev.voicevox.android.core.VoiceModelCatalog

/**
 * 初回起動時のモデル選択画面。
 *
 * VVM は 1 体 60MB 前後あるので、APK に同梱せずここで必要なものだけ取得する。
 * 「ダウンロード済み」のものはそのまま読み込んで [EditorScreen] に戻れる。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelDownloadScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit,
) {
    val downloadState by viewModel.downloadState().collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    // 自前ビルドした VVM などを取り込むためのピッカー
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                // 表示名は取れないことがあるので固定名で保存する（上書き可）
                viewModel.importModel(uri, "imported.vvm")
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("音声モデルを選択") },
                navigationIcon = {
                    if (state.voices.isNotEmpty()) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "戻る")
                        }
                    }
                },
            )
        },
    ) { padding ->
        // ダウンロード完了で再コンポーズされるので、ここで都度取得する
        val installed = viewModel.installedModels().toSet()
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "VOICEVOX の声は「音声モデル（VVM）」単位で配布されています。1 つ選んでダウンロードしてください（約 60MB）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            items(VoiceModelCatalog.models, key = { it.fileName }) { model ->
                val downloading =
                    (downloadState as? ModelRepository.DownloadState.Downloading)
                        ?.takeIf { it.fileName == model.fileName }
                val failed =
                    (downloadState as? ModelRepository.DownloadState.Failed)
                        ?.takeIf { it.fileName == model.fileName }
                val isInstalled = model.fileName in installed

                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(model.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    model.characters.joinToString("、") { it.name } +
                                        "（${model.characters.sumOf { it.styles.size }} スタイル）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when {
                                downloading != null ->
                                    CircularProgressIndicator(
                                        modifier = Modifier.padding(8.dp),
                                        strokeWidth = 2.dp,
                                    )
                                isInstalled ->
                                    IconButton(onClick = { viewModel.deleteModel(model.fileName) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "削除")
                                    }
                                else ->
                                    IconButton(
                                        onClick = { viewModel.downloadModel(model.fileName) },
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = "ダウンロード")
                                    }
                            }
                        }

                        if (downloading != null) {
                            LinearProgressIndicator(
                                progress = { downloading.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "${(downloading.fraction * 100).toInt()}% " +
                                    "(${downloading.bytes / 1024 / 1024} MB)",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }

                        if (isInstalled) {
                            Button(
                                onClick = { viewModel.downloadModel(model.fileName) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Text("  この声を使う")
                            }
                        }

                        if (failed != null) {
                            Text(
                                failed.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(vertical = 16.dp)) {
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/octet-stream", "application/zip"),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("VVM ファイルを読み込む") }
                    Text(
                        "自前でビルドした VVM や、他端末から移した VVM を使う場合はこちら。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "音声モデルには利用規約があります。生成した音声を公開する際はクレジット表記が必要です。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    TextButton(onClick = { uriHandler.openUri(VoiceModelCatalog.TERMS_URL) }) {
                        Text("利用規約を開く")
                    }
                }
            }
        }
    }
}
