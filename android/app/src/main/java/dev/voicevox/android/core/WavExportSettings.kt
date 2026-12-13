package dev.voicevox.android.core

import java.io.File

/**
 * WAV の保存先。
 *
 * Android 10 以降は Scoped Storage のため、アプリが任意のパスへ直接書くことはできない。
 * そこで保存先は「ユーザーが選んだフォルダ（SAF の tree URI）」「アプリ専用 Music フォルダ」
 * 「アプリ内部領域」の 3 通りに限定し、[dev.voicevox.android.core.WavExporter] が書き分ける。
 */
enum class SaveTarget(val label: String, val description: String) {
    /** ユーザーが SAF で選んだフォルダ。ここが既定。 */
    Folder("選択したフォルダ", "フォルダを選んで、その中に WAV を保存します"),

    /** アプリ専用の Music/ ディレクトリ（権限不要・他アプリから見える）。 */
    Music("Music フォルダ", "Music/VOICEVOX に保存します（権限不要）"),

    /** アプリ内部領域。他アプリからは見えないが、失敗しにくい。 */
    AppStorage("アプリ内", "アプリ専用領域に保存します（他アプリからは見えません）"),
    ;

    companion object {
        fun fromName(name: String?): SaveTarget =
            entries.firstOrNull { it.name == name } ?: Folder
    }
}

/**
 * WAV 書き出しの設定。[WavExportSettingsStore] が SharedPreferences に永続化する。
 *
 * @param fileNameTemplate ファイル名のテンプレート。`{title}` `{character}` `{style}` `{date}`
 *   `{time}` `{index}` を置換する。拡張子は自動で `.wav` を付ける。
 * @param folderUri SAF で選んだフォルダの tree URI（[SaveTarget.Folder] のときだけ使う）。
 * @param folderLabel 画面表示用のフォルダ名（URI からは読めないので保存時の表示名）。
 * @param autoNumber 同名ファイルがあるときに `_2`, `_3` … を付けるか。false なら上書き。
 */
data class WavExportSettings(
    val target: SaveTarget = SaveTarget.Folder,
    val fileNameTemplate: String = DEFAULT_TEMPLATE,
    val folderUri: String? = null,
    val folderLabel: String? = null,
    val autoNumber: Boolean = true,
) {
    /** 実際に使える保存先か（フォルダ未選択なら Music にフォールバックする）。 */
    fun effectiveTarget(): SaveTarget =
        if (target == SaveTarget.Folder && folderUri.isNullOrBlank()) SaveTarget.Music else target

    companion object {
        const val DEFAULT_TEMPLATE = "voicevox_{character}_{date}_{time}"

        /** UI で選べるプレースホルダ。 */
        val PLACEHOLDERS: List<Pair<String, String>> =
            listOf(
                "title" to "テキストの先頭",
                "character" to "話者名",
                "style" to "スタイル名",
                "date" to "日付 (20261213)",
                "time" to "時刻 (153045)",
                "index" to "連番 (001)",
            )
    }
}

/**
 * 保存した WAV の記録。共有シートを出すときに使う。
 *
 * @param uri `content://` URI。SAF / MediaStore 経由で保存したときだけ入る。
 * @param file アプリ内に保存したときの実ファイル。
 */
data class SavedAudio(
    val displayName: String,
    val uri: String? = null,
    val file: File? = null,
    val locationLabel: String,
    val target: SaveTarget,
)
