package dev.voicevox.android.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * WAV を「ユーザーが選んだフォルダ」「Music フォルダ」「アプリ内」へ保存する。
 *
 * Scoped Storage 対応の要点:
 * - 任意パスへの書き込みは不可。ユーザーが SAF で選んだ tree URI へは
 *   [DocumentFile] 経由で書ける（再起動後も永続化した権限で書き込める）。
 * - アプリ専用 Music フォルダ（`getExternalFilesDir(DIRECTORY_MUSIC)`）は権限不要。
 *   他アプリからも見えるが、アプリをアンインストールすると消える。
 * - MediaStore は API 29 以降のみ対応。API 26〜28 では権限が必要になるため使わない。
 */
class WavExporter(private val context: Context) {

    companion object {
        private const val TAG = "WavExporter"
        private const val MIME_WAV = "audio/wav"

        /** アプリ専用 Music フォルダ。 */
        fun musicDir(context: Context): File =
            File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "VOICEVOX")

        /** アプリ内部のフォールバック先。 */
        fun appInternalDir(context: Context): File = File(context.filesDir, "export")
    }

    /**
     * 保存する。[settings] の保存先に応じて書き分け、[SavedAudio] を返す。
     *
     * 失敗しても「アプリ内部領域に保存」だけは成功させたいので、
     * 外部への書き込みが失敗したら内部へフォールバックする。
     */
    suspend fun save(
        bytes: ByteArray,
        settings: WavExportSettings,
        desiredName: String,
    ): SavedAudio =
        withContext(Dispatchers.IO) {
            // 拡張子の無い名前・空の名前でも保存できるように整える
            val base = desiredName.trim().ifBlank { "voicevox.wav" }
            val desired = if (base.endsWith(".wav", ignoreCase = true)) base else "$base.wav"
            val target = settings.effectiveTarget()
            when (target) {
                SaveTarget.Folder -> {
                    val treeUri = settings.folderUri
                    if (treeUri == null) {
                        saveToMusic(desired, settings, bytes, note = "フォルダが未選択のため Music に保存しました")
                    } else {
                        saveToFolder(treeUri, desired, settings, bytes)
                            ?: saveToMusic(
                                desired,
                                settings,
                                bytes,
                                note = "フォルダに書き込めないため Music に保存しました",
                            )
                    }
                }
                SaveTarget.Music ->
                    saveToMusic(desired, settings, bytes)
                SaveTarget.AppStorage -> saveInternal(desired, bytes)
            }
        }

    private fun uniqueName(
        desired: String,
        autoNumber: Boolean,
        exists: (String) -> Boolean,
    ): String = WavExportSettingsStore.pickAvailable(desired, autoNumber, exists)

    // 式本体（=）だと `return` が使えないので、ブロック本体で書く
    private fun saveToFolder(
        treeUri: String,
        desired: String,
        settings: WavExportSettings,
        bytes: ByteArray,
    ): SavedAudio? {
        return try {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
            if (tree == null || !tree.canWrite()) {
                Log.w(TAG, "Tree is not writable: $treeUri")
                null
            } else {
                val name =
                    uniqueName(desired, settings.autoNumber) { candidate ->
                        tree.findFile(candidate) != null
                    }
                val created =
                    tree.createFile(MIME_WAV, name)
                        ?: run {
                            Log.w(TAG, "createFile failed: $name")
                            return null
                        }
                // createFile は拡張子を補うことがあるので、実際の名前を尊重する
                context.contentResolver.openOutputStream(created.uri)?.use { out ->
                    out.write(bytes)
                } ?: return null
                SavedAudio(
                    displayName = created.name ?: name,
                    uri = created.uri.toString(),
                    locationLabel = tree.name ?: "選択したフォルダ",
                    target = SaveTarget.Folder,
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "saveToFolder failed", e)
            null
        }
    }

    private fun saveToMusic(
        desired: String,
        settings: WavExportSettings,
        bytes: ByteArray,
        note: String? = null,
    ): SavedAudio {
        val dir =
            musicDir(context).apply {
                if (!isDirectory) mkdirs()
            }
        val name = uniqueName(desired, settings.autoNumber) { File(dir, it).exists() }
        val file = File(dir, name)
        file.writeBytes(bytes)
        return SavedAudio(
            displayName = name,
            file = file,
            locationLabel = note ?: "Music/VOICEVOX",
            target = SaveTarget.Music,
        )
    }

    private fun saveInternal(desired: String, bytes: ByteArray): SavedAudio {
        val dir =
            appInternalDir(context).apply {
                if (!isDirectory) mkdirs()
            }
        val name = uniqueName(desired, autoNumber = true) { File(dir, it).exists() }
        val file = File(dir, name)
        file.writeBytes(bytes)
        return SavedAudio(
            displayName = name,
            file = file,
            locationLabel = "アプリ専用領域",
            target = SaveTarget.AppStorage,
        )
    }

    /**
     * API 29 以降なら MediaStore の Music に直接置く（他アプリから見える）。
     * 現状はアプリ専用 Music フォルダを使っているので未使用だが、
     * 「端末の Music に置きたい」という要望が出たときの実装メモとして残す。
     */
    @Suppress("unused")
    private fun saveToMediaStore(desired: String, bytes: ByteArray): SavedAudio? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values =
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, desired)
                put(MediaStore.Audio.Media.MIME_TYPE, MIME_WAV)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/VOICEVOX")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        val resolver = context.contentResolver
        val uri =
            resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: return null
        resolver.openOutputStream(uri)?.use { it.write(bytes) }
        values.clear()
        values.put(MediaStore.Audio.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return SavedAudio(displayName = desired, uri = uri.toString(), locationLabel = "Music/VOICEVOX", target = SaveTarget.Music)
    }

    /** 共有用の MIME タイプ。 */
    fun mimeType(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', ""))
            ?: MIME_WAV
}
