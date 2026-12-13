package dev.voicevox.android.core

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * [WavExportSettings] を SharedPreferences に保存する。
 *
 * 画面を開くたびに読むので、インスタンスは使い回さず状態を持たない。
 */
class WavExportSettingsStore(private val context: Context) {

    private val prefs =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun current(): WavExportSettings =
        WavExportSettings(
            target = SaveTarget.fromName(prefs.getString(KEY_TARGET, null)),
            fileNameTemplate = prefs.getString(KEY_TEMPLATE, null).orEmpty().ifBlank {
                WavExportSettings.DEFAULT_TEMPLATE
            },
            folderUri = prefs.getString(KEY_FOLDER_URI, null)?.takeIf { it.isNotBlank() },
            folderLabel = prefs.getString(KEY_FOLDER_LABEL, null)?.takeIf { it.isNotBlank() },
            autoNumber = prefs.getBoolean(KEY_AUTO_NUMBER, true),
        )

    fun save(settings: WavExportSettings) {
        prefs
            .edit()
            .putString(KEY_TARGET, settings.target.name)
            .putString(KEY_TEMPLATE, settings.fileNameTemplate)
            .putString(KEY_FOLDER_URI, settings.folderUri)
            .putString(KEY_FOLDER_LABEL, settings.folderLabel)
            .putBoolean(KEY_AUTO_NUMBER, settings.autoNumber)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "wav_export"
        private const val KEY_TARGET = "target"
        private const val KEY_TEMPLATE = "template"
        private const val KEY_FOLDER_URI = "folder_uri"
        private const val KEY_FOLDER_LABEL = "folder_label"
        private const val KEY_AUTO_NUMBER = "auto_number"

        /**
         * テンプレートからファイル名を作る。
         *
         * - `{title}` はテキスト先頭（改行・記号を落として 24 文字まで）
         * - `{index}` は呼び出し側が渡す連番
         * - 拡張子は常に `.wav`
         * - ファイル名に使えない文字は `_` に置き換える
         */
        fun renderFileName(
            template: String,
            text: String,
            characterName: String,
            styleName: String,
            index: Int,
            now: Date = Date(),
        ): String {
            val title = sanitize(text.lineSequence().firstOrNull().orEmpty()).take(24).trim('_')
            val date = SimpleDateFormat("yyyyMMdd", Locale.JAPAN).format(now)
            val time = SimpleDateFormat("HHmmss", Locale.JAPAN).format(now)
            val replaced =
                template
                    .replace("{title}", title)
                    .replace("{character}", characterName)
                    .replace("{style}", styleName)
                    .replace("{date}", date)
                    .replace("{time}", time)
                    .replace("{index}", "%03d".format(index))
            val cleaned = sanitize(replaced).trim('_').ifBlank { "voicevox_$date" }
            return "$cleaned.wav"
        }

        /** ファイル名・ディレクトリ名に使えない文字を落とす。 */
        fun sanitize(raw: String): String =
            raw.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                .replace(Regex("_+"), "_")
                .trim('_', '.')

        /** `name.wav` に `_2`, `_3` … を付ける（[exists] が true を返す限り）。 */
        fun withSuffix(name: String, attempt: Int): String {
            if (attempt <= 1) return name
            val base = name.removeSuffix(".wav")
            return "${base}_$attempt.wav"
        }

        /** 同名ファイルがあるかだけを見る簡易ヘルパ。 */
        fun pickAvailable(name: String, autoNumber: Boolean, exists: (String) -> Boolean): String {
            if (!autoNumber || !exists(name)) return name
            var attempt = 2
            while (exists(withSuffix(name, attempt)) && attempt < 1000) attempt++
            return withSuffix(name, attempt)
        }
    }
}
