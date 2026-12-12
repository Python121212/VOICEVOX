package dev.voicevox.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.voicevox.android.ui.EditorScreen
import dev.voicevox.android.ui.EditorViewModel
import dev.voicevox.android.ui.theme.VoicevoxTheme
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoicevoxTheme {
                val vm: EditorViewModel = viewModel()
                EditorScreen(
                    viewModel = vm,
                    onExport = ::shareWav,
                )
            }
        }
    }

    /** 生成した WAV を他アプリ（LINE・メール・ファイル等）へ共有する。 */
    private fun shareWav(file: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            file,
        )
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "VOICEVOX で生成した音声")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        startActivity(Intent.createChooser(intent, "WAV を共有"))
    }
}
