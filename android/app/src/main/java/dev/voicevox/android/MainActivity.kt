package dev.voicevox.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.voicevox.android.core.SavedAudio
import dev.voicevox.android.ui.EditorScreen
import dev.voicevox.android.ui.EditorViewModel
import dev.voicevox.android.ui.theme.VoicevoxTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoicevoxTheme {
                val vm: EditorViewModel = viewModel()
                // SAF のフォルダ選択。結果は ViewModel に渡して永続化する。
                val pickFolder =
                    androidx.activity.compose.rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocumentTree(),
                    ) { uri ->
                        if (uri != null) {
                            // 再起動後も書き込めるよう、読み書き権限を永続化する
                            runCatching {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                )
                            }
                            vm.onFolderPicked(uri, folderLabelOf(uri))
                        }
                    }
                EditorScreen(
                    viewModel = vm,
                    onPickExportFolder = { pickFolder.launch(null) },
                    onShare = ::shareSavedAudio,
                    onSaved = { message -> Toast.makeText(this, message, Toast.LENGTH_LONG).show() },
                )
            }
        }
    }

    /** SAF の tree URI から表示用のフォルダ名を取る。 */
    private fun folderLabelOf(uri: Uri): String? =
        runCatching {
                if (DocumentsContract.isTreeUri(uri)) {
                    val treeId = DocumentsContract.getTreeDocumentId(uri)
                    treeId.substringAfterLast(':').ifBlank { treeId }
                } else {
                    DocumentFile.fromTreeUri(this, uri)?.name
                }
            }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }

    /** 保存した WAV を他アプリ（LINE・メール・ファイル等）へ共有する。 */
    private fun shareSavedAudio(saved: SavedAudio) {
        val uri: Uri =
            when {
                saved.uri != null -> Uri.parse(saved.uri)
                saved.file != null ->
                    FileProvider.getUriForFile(
                        this,
                        "$packageName.fileprovider",
                        saved.file,
                    )
                else -> return
            }
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, saved.displayName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        startActivity(Intent.createChooser(intent, "WAV を共有"))
    }
}
