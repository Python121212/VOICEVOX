package dev.voicevox.android.core

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/**
 * 音声モデル（VVM）と Open JTalk 辞書の配置・ダウンロードを管理する。
 *
 * 端末内のレイアウト:
 * ```
 * filesDir/
 * ├── dict/open_jtalk_dic_utf_8-1.11/   … sys.dic, unk.dic, *.def ...
 * └── models/
 *     ├── 0.vvm
 *     └── 5.vvm
 * ```
 *
 * 注意:
 * - VVM は 58〜67 MB あるので**メモリに全部読まずストリームで書く**。
 * - ダウンロードは `.part` に書いてから rename する（中断時に壊れたファイルを残さない）。
 * - `assets/dict/` に辞書の tar.gz があればそれを優先し、無ければネットワークから取得する。
 */
class ModelRepository(private val context: Context) {

    companion object {
        private const val TAG = "ModelRepository"

        private const val PREFS = "voicevox"
        private const val KEY_ENABLED_MODELS = "enabled_models"
        private const val KEY_LAST_MODEL = "last_model"

        /** Open JTalk 辞書（VOICEVOX CORE のダウンローダと同じもの）。 */
        const val DICT_URL =
            "https://github.com/r9y9/open_jtalk/releases/download/v1.11.1/open_jtalk_dic_utf_8-1.11.tar.gz"

        const val DICT_DIR_NAME = "open_jtalk_dic_utf_8-1.11"
    }

    sealed interface DownloadState {
        data object Idle : DownloadState

        data class Downloading(
            val fileName: String,
            val fraction: Float,
            val bytes: Long,
        ) : DownloadState

        data class Failed(val fileName: String, val message: String) : DownloadState

        data class Done(val fileName: String) : DownloadState
    }

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    private val http =
        OkHttpClient.Builder()
            // 60MB のファイルを落とすのでタイムアウトは長めに
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    val dictDir: File
        get() = File(File(context.filesDir, "dict"), DICT_DIR_NAME)

    private val prefs
        get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun modelFile(fileName: String): File = File(modelsDir, fileName)

    fun isDownloaded(fileName: String): Boolean =
        modelFile(fileName).let { it.isFile && it.length() > 0 }

    fun downloadedModels(): List<String> =
        modelsDir
            .listFiles { f -> f.isFile && f.name.endsWith(".vvm") }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()

    // ------------------------------------------------------------------ 辞書

    /** 辞書が未配置なら assets（またはネットワーク）から展開する。 */
    suspend fun installDictFromAssetsIfNeeded(onProgress: (Float) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            if (dictDir.resolve("sys.dic").isFile) {
                onProgress(1f)
                return@withContext
            }
            Log.i(TAG, "Installing Open JTalk dict")
            val staging = File(context.filesDir, "dict/.incoming")
            staging.deleteRecursively()
            staging.mkdirs()

            // アプリ専用領域に置かれた tar.gz を優先する（adb push で配置できる）
            val localArchive = File(context.filesDir, "dict/$DICT_DIR_NAME.tar.gz")
            val assetArchive = "$DICT_DIR_NAME.tar.gz"
            when {
                localArchive.isFile ->
                    localArchive.inputStream().use { extractTarGz(it, staging) }
                context.assets.list("dict").orEmpty().contains(assetArchive) ->
                    context.assets.open("dict/$assetArchive").use { extractTarGz(it, staging) }
                else -> downloadDict(staging)
            }
            onProgress(0.95f)

            // tar のルートが DICT_DIR_NAME/ になっている場合は 1 段繰り上げる
            val inner = File(staging, DICT_DIR_NAME)
            val source = if (inner.isDirectory) inner else staging
            val target = dictDir
            target.parentFile?.mkdirs()
            target.deleteRecursively()
            if (!source.renameTo(target)) {
                source.copyRecursively(target, overwrite = true)
            }
            staging.deleteRecursively()

            val ok = target.resolve("sys.dic").isFile
            Log.i(TAG, "Dict installed=$ok at ${target.absolutePath}")
            onProgress(1f)
        }

    private fun downloadDict(target: File) {
        val request = Request.Builder().url(DICT_URL).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("empty body")
            extractTarGz(body.byteStream(), target)
        }
    }

    // ------------------------------------------------------------------ VVM

    /** VVM をダウンロードする。既にあれば即 Done。 */
    suspend fun downloadModel(fileName: String) {
        if (isDownloaded(fileName)) {
            setEnabled(fileName, true)
            _state.value = DownloadState.Done(fileName)
            return
        }
        _state.value = DownloadState.Downloading(fileName, 0f, 0L)
        try {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(VoiceModelCatalog.downloadUrl(fileName)).build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("empty body")
                    val total =
                        body.contentLength().takeIf { it > 0 }
                            ?: VoiceModelCatalog.APPROXIMATE_BYTES
                    val part = File(modelsDir, "$fileName.part")
                    part.delete()
                    var written = 0L
                    body.byteStream().use { input ->
                        part.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                                _state.value =
                                    DownloadState.Downloading(
                                        fileName,
                                        (written.toFloat() / total).coerceIn(0f, 1f),
                                        written,
                                    )
                            }
                            output.flush()
                        }
                    }
                    val dest = modelFile(fileName)
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    Log.i(TAG, "Downloaded $fileName (${dest.length()} bytes)")
                }
            }
            setEnabled(fileName, true)
            _state.value = DownloadState.Done(fileName)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download $fileName", e)
            File(modelsDir, "$fileName.part").delete()
            _state.value = DownloadState.Failed(fileName, e.message ?: "ダウンロードに失敗しました")
        }
    }

    fun deleteModel(fileName: String) {
        modelFile(fileName).delete()
        setEnabled(fileName, false)
    }

    // ------------------------------------------------------------------ 有効化状態

    /** 話者一覧に出すモデル（ユーザーが有効にしたもの）。 */
    fun enabledModels(): Set<String> =
        prefs.getStringSet(KEY_ENABLED_MODELS, emptySet()).orEmpty().toSet()

    fun setEnabled(fileName: String, enabled: Boolean) {
        val current = enabledModels().toMutableSet()
        if (enabled) current += fileName else current -= fileName
        prefs.edit().putStringSet(KEY_ENABLED_MODELS, current).apply()
    }

    /** 最後に使ったモデル（起動時に自動ロードする）。 */
    fun lastModel(): String? = prefs.getString(KEY_LAST_MODEL, null)

    fun setLastModel(fileName: String) {
        prefs.edit().putString(KEY_LAST_MODEL, fileName).apply()
    }

    /**
     * ユーザーが選んだ VVM をコピーして取り込む（ストレージアクセスフレームワーク経由）。
     * 自前でビルドした VVM や、別端末から移した VVM を使いたい場合の逃げ道。
     */
    suspend fun importModel(uri: Uri, fileName: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                    val dest = modelFile(fileName)
                    val part = File(modelsDir, "$fileName.part")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        part.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching false
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    setEnabled(fileName, true)
                    true
                }
                .getOrElse {
                    Log.e(TAG, "importModel failed", it)
                    false
                }
        }

    // ------------------------------------------------------------------ tar.gz

    /**
     * tar.gz を展開する。
     *
     * `java.util.zip` に tar は無いので Apache Commons Compress を使う。
     * 手書きしたくなければこれが一番安全（長いファイル名・シンボリックリンク対応済み）。
     */
    private fun extractTarGz(input: java.io.InputStream, target: File) {
        GZIPInputStream(input).use { gz ->
            TarArchiveInputStream(gz).use { tar ->
                var count = 0
                var entry = tar.nextEntry
                while (entry != null) {
                    val out = File(target, entry.name)
                    // Zip Slip（../ で外へ書き出す）対策
                    val base = target.canonicalPath + File.separator
                    if (!out.canonicalPath.startsWith(base)) {
                        Log.w(TAG, "Skipping suspicious path: ${entry.name}")
                        entry = tar.nextEntry
                        continue
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { tar.copyTo(it) }
                    }
                    count++
                    entry = tar.nextEntry
                }
                Log.i(TAG, "Extracted $count entries to ${target.absolutePath}")
            }
        }
    }
}
