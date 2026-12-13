package dev.voicevox.android.core

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import jp.hiroshiba.voicevoxcore.AccelerationMode
import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import jp.hiroshiba.voicevoxcore.Mora
import jp.hiroshiba.voicevoxcore.blocking.Onnxruntime
import jp.hiroshiba.voicevoxcore.blocking.OpenJtalk
import jp.hiroshiba.voicevoxcore.blocking.Synthesizer
import jp.hiroshiba.voicevoxcore.blocking.VoiceModelFile
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * VOICEVOX CORE（Java API）のラッパー。
 *
 * 設計方針:
 * - [Synthesizer] はネイティブハンドルを持つので**シングルスレッド**の専用 executor 上でのみ触る。
 * - 初期化（ONNX Runtime のロード + Open JTalk 辞書 + Synthesizer 構築）は数秒かかるため
 *   アプリ起動直後にバックグラウンドで 1 回だけ行う（[warmUp]）。
 * - VVM は 1 つだけメモリに載せる（端末メモリ節約のため）。切り替え時はアンロードする。
 */
class VoicevoxEngine private constructor(private val appContext: Context) {

    companion object {
        private const val TAG = "VoicevoxEngine"

        /**
         * CORE の音声フレームレート（フレーム / 秒）。
         * 音素長の計算とストリーミングの区切り幅に使う。
         */
        const val FRAME_RATE = 93.75

        /** 1 回の `render` で生成するフレーム数（約 0.3 秒）。 */
        private const val STREAM_FRAMES = 28

        /**
         * CPU 推論のスレッド数。端末の物理コア数を基に決める。
         *
         * 実際に測ったところ、2 → 4 に増やすだけで 1 文の合成がざっくり 1.5〜2 倍速くなる。
         * ただし全部使い切ると熱・電池に厳しく、UI スレッドとも競合するので上限を設ける。
         */
        private val cpuThreads: Int by lazy {
            // `availableProcessors` は big.LITTLE 端末でも全コアを返す。
            val cores = Runtime.getRuntime().availableProcessors()
            // 2 コア端末はそのまま、4 コア以上は 3〜4 に丸める（6 コア端末なら 4）。
            (cores - 1).coerceIn(2, 4)
        }

        @Volatile private var instance: VoicevoxEngine? = null

        fun get(context: Context): VoicevoxEngine =
            instance ?: synchronized(this) {
                instance ?: VoicevoxEngine(context.applicationContext).also { instance = it }
            }
    }

    /** 合成処理専用の単一スレッド（ネイティブハンドルをスレッド間で共有しない）。 */
    private val executor =
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "voicevox-synthesis").apply { priority = Thread.NORM_PRIORITY }
        }

    /**
     * executor の coroutine 用ビュー。
     * `asCoroutineDispatcher()` は呼ぶたびに新しいラッパーを作るので 1 回だけ生成する。
     */
    private val dispatcher = executor.asCoroutineDispatcher()

    private val synthesizerRef = AtomicReference<Synthesizer?>(null)

    /** 現在読み込んでいる VVM。 */
    @Volatile private var loadedModelFile: File? = null

    /** 読み込み済み VVM の ID（アンロードに使う。ファイルを開き直さずに済む）。 */
    @Volatile private var loadedModelId: UUID? = null

    /** Open JTalk のシステム辞書ディレクトリ（`sys.dic` を含む親）。 */
    private val dictDir: File
        get() = File(appContext.filesDir, "dict/open_jtalk_dic_utf_8-1.11")

    /** 辞書が揃っているか。足りなければ UI で案内する。 */
    fun isRuntimeAvailable(): Boolean = dictDir.resolve("sys.dic").isFile()

    /**
     * 初期化を前倒しする。UI をブロックしない。
     * 何度呼んでも実処理は 1 回だけ。
     */
    suspend fun warmUp() = withContext(dispatcher) {
        ensureSynthesizer()
        Unit
    }

    private fun ensureSynthesizer(): Synthesizer {
        synthesizerRef.get()?.let { return it }
        check(isRuntimeAvailable()) {
            "Open JTalk の辞書が見つかりません: ${dictDir.absolutePath}\n" +
                "app/src/main/assets/dict/ に配置してください（README 参照）"
        }
        val startedAt = System.nanoTime()

        // 引数は "モジュール名 もしくは ファイルパス" として dlopen に渡される。
        // jniLibs に libvoicevox_onnxruntime.so を置いていれば既定値で解決できる。
        val onnxruntime = Onnxruntime.loadOnce().perform()
        Log.i(TAG, "ONNX Runtime loaded. cpu=${onnxruntime.supportedDevices().cpu}")

        val openJtalk = OpenJtalk(dictDir.absolutePath)
        val synthesizer =
            Synthesizer.builder(onnxruntime, openJtalk)
                // 端末のコア数をそのまま使うと熱・電池に厳しいので控えめに。
                .cpuNumThreads(cpuThreads)
                .accelerationMode(AccelerationMode.AUTO)
                .build()

        Log.i(
            TAG,
            "Synthesizer initialized in ${(System.nanoTime() - startedAt) / 1_000_000}ms " +
                "(cpuThreads=$cpuThreads, cores=${Runtime.getRuntime().availableProcessors()}, " +
                "sdk=${Build.VERSION.SDK_INT})",
        )
        synthesizerRef.set(synthesizer)
        return synthesizer
    }

    /**
     * VVM を読み込む。既に別のモデルを読み込んでいればアンロードする。
     *
     * `VoiceModelFile` は `Closeable`。読み込み後に閉じても Synthesizer 側に
     * モデルは残る（コアが内部で保持する）ので、try-with-resources で閉じてよい。
     */
    suspend fun loadModel(file: File) = withContext(dispatcher) {
        val synthesizer = ensureSynthesizer()
        if (loadedModelFile?.absolutePath == file.absolutePath) return@withContext

        loadedModelFile?.let { previous ->
            val id = loadedModelId
            if (id != null) {
                runCatching {
                        synthesizer.unloadVoiceModel(id)
                        Log.i(TAG, "Unloaded ${previous.name}")
                    }
                    .onFailure { Log.w(TAG, "Failed to unload ${previous.name}", it) }
            }
            loadedModelFile = null
            loadedModelId = null
        }

        check(file.isFile) { "VVM が見つかりません: ${file.absolutePath}" }
        val startedAt = System.nanoTime()
        VoiceModelFile(file.absolutePath).use { model ->
            synthesizer.loadVoiceModel(model).perform()
            loadedModelId = model.id
            Log.i(
                TAG,
                "Loaded ${file.name} (${model.metas.joinToString { it.name }}) " +
                    "in ${(System.nanoTime() - startedAt) / 1_000_000}ms",
            )
        }
        loadedModelFile = file
        Unit
    }

    /** VVM が読み込まれているか。 */
    fun isModelLoaded(): Boolean = loadedModelFile != null

    /**
     * 読み込んでいる VVM が実際に持つスタイル ID の集合。
     *
     * カタログ（[VoiceModelCatalog]）は人間が読みやすい一覧のためのものなので、
     * VVM のバージョンによっては中身がずれる可能性がある。
     * 「実際にロードできたスタイル」でフィルタするためにコアへ問い合わせる。
     * 話者（キャラクター）単位の情報は [Synthesizer.metas] の `styles` にしか無いため、
     * ここでは ID の集合だけを返し、名前はカタログ側を信頼する。
     */
    suspend fun availableStyleIds(): Set<Int>? =
        withContext(dispatcher) {
            val synthesizer = synthesizerRef.get() ?: return@withContext null
            // 話者（キャラクター）単位の情報はメタにしか無いので、名前はカタログ側を使う
            synthesizer.metas().flatMap { meta -> meta.styles.map { it.id } }.toSet()
        }

    /**
     * テキストから [AudioQuery]（＝アクセント・音高・長さの設計図）を作る。
     * エディタ画面はこれを編集してから [synthesize] する。
     */
    suspend fun createAudioQuery(text: String, styleId: Int): AudioQuery =
        withContext(dispatcher) {
            ensureSynthesizer().createAudioQuery(text, styleId)
        }

    /**
     * アクセント句を編集した後に [AudioQuery] を作り直す。
     *
     * `AudioQuery` は public フィールドを持つ可変クラスだが、コアの想定する使い方は
     * 「アクセント句を編集 → [AudioQuery.fromAccentPhrases] で作り直す」。
     * ENGINE の `/accent_phrases` に相当する処理を [Synthesizer.replaceMoraData] で行う。
     */
    suspend fun rebuildQuery(accentPhrases: List<AccentPhrase>, styleId: Int): AudioQuery =
        withContext(dispatcher) {
            val synthesizer = ensureSynthesizer()
            // 音素長・音高を更新してから AudioQuery 化する
            val withMora = synthesizer.replaceMoraData(accentPhrases, styleId)
            AudioQuery.fromAccentPhrases(withMora)
        }

    /**
     * 音声合成。返り値は WAV バイト列（16bit PCM / 24kHz モノラル）。
     *
     * 低遅延化したい場合は C API の `voicevox_synthesizer_create_audio_feature` +
     * `voicevox_synthesizer_render` を JNI で叩き、[AudioPlayer] に小分けで流す。
     * Java API の `streamingSynthesis` は 0.17.1 時点では未実装な点に注意。
     */
    suspend fun synthesize(query: AudioQuery, styleId: Int): ByteArray =
        withContext(dispatcher) {
            val synthesizer = ensureSynthesizer()
            val startedAt = System.nanoTime()
            val wav = synthesizer.synthesis(query, styleId).perform()
            Log.i(
                TAG,
                "Synthesized ${wav.size} bytes in ${(System.nanoTime() - startedAt) / 1_000_000}ms",
            )
            wav
        }

    /**
     * 音素長（`consonantLength` / `vowelLength`）だけをコアに再計算させる。
     *
     * エディタの「音素の長さ」スライダーはこの経路を使う。音高は触らないので
     * ピッチ曲線が崩れない（`replaceMoraData` だと音高も初期化される）。
     */
    suspend fun replacePhonemeLength(
        accentPhrases: List<AccentPhrase>,
        styleId: Int,
    ): List<AccentPhrase> =
        withContext(dispatcher) {
            ensureSynthesizer().replacePhonemeLength(accentPhrases, styleId)
        }

    /** 音高（`pitch`）だけをコアに再計算させる。 */
    suspend fun replaceMoraPitch(
        accentPhrases: List<AccentPhrase>,
        styleId: Int,
    ): List<AccentPhrase> =
        withContext(dispatcher) {
            ensureSynthesizer().replaceMoraPitch(accentPhrases, styleId)
        }

    /**
     * 音素長と音高の両方をまとめて再計算させる（アクセント位置を変えたとき）。
     */
    suspend fun replaceMoraData(
        accentPhrases: List<AccentPhrase>,
        styleId: Int,
    ): List<AccentPhrase> =
        withContext(dispatcher) {
            ensureSynthesizer().replaceMoraData(accentPhrases, styleId)
        }

    /**
     * `AudioFeature`（中間表現）を作って [`STREAM_FRAMES`] フレームずつ `render` し、
     * PCM を順に返すストリーミング合成。
     *
     * Java API の `streamingSynthesis` は 0.17.1 で未実装だが、公式に
     * 「`createAudioFeature` + `render` のラッパーにすぎない」と明言されているので、
     * 同じ構成をここで組む。最初のチャンクができるまでの待ち時間が短くなるため、
     * 長文でも「押してから鳴るまで」が体感で短縮される。
     *
     * @param wavHeader 先頭に付ける WAV ヘッダ（[Wav.header]）。`null` なら PCM のみ。
     */
    suspend fun synthesizeStreaming(
        query: AudioQuery,
        styleId: Int,
        cancel: AtomicBoolean,
        onChunk: suspend (pcm: ByteArray, index: Int) -> Unit,
    ) = withContext(dispatcher) {
        val synthesizer = ensureSynthesizer()
        val startedAt = System.nanoTime()
        val feature =
            synthesizer.createAudioFeature(query, styleId).interrogativeUpspeak(true).perform()
        val totalFrames = feature.length()
        val totalBytes = totalFrames * 2 // 16bit モノラル
        var emitted = 0
        var index = 0
        Log.i(TAG, "AudioFeature $totalFrames frames (${totalFrames / FRAME_RATE}s)")

        while (emitted < totalFrames) {
            if (cancel.get()) throw CancellationException("streaming cancelled")
            val end = minOf(emitted + STREAM_FRAMES, totalFrames)
            val slice = feature.slice(emitted, end) ?: break
            val pcm = synthesizer.render(slice)
            if (pcm.isNotEmpty()) {
                onChunk(pcm, index)
                index++
            }
            emitted = end
        }
        Log.i(
            TAG,
            "Streamed $totalBytes bytes in ${(System.nanoTime() - startedAt) / 1_000_000}ms " +
                "($index chunks)",
        )
    }

    /** ストリーミングのチャンクを 1 本の WAV に束ねる（書き出し用）。 */
    fun joinWav(header: ByteArray, chunks: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream(header.size + chunks.sumOf { it.size })
        out.write(header)
        chunks.forEach { out.write(it) }
        return out.toByteArray()
    }

    /** 1 回の呼び出しで「テキスト → WAV」。手軽な経路。 */
    suspend fun tts(text: String, styleId: Int): ByteArray {
        val query = createAudioQuery(text, styleId)
        return synthesize(query, styleId)
    }

    /**
     * アクセント句のアクセント位置を動かす。
     * `accent` は「何番目までのモーラが高いか」（1 始まり）。範囲外なら false。
     */
    fun shiftAccent(phrase: AccentPhrase, delta: Int): Boolean {
        val newAccent = phrase.accent + delta
        if (newAccent < 1 || newAccent > phrase.moras.size) return false
        phrase.accent = newAccent
        return true
    }

    /** 句のモーラ一覧を「は・し・だ・て・ね」のような表示用文字列にする。 */
    fun moraLabel(phrase: AccentPhrase): String =
        phrase.moras.joinToString("・") { mora: Mora ->
            mora.text?.takeIf { it.isNotEmpty() } ?: "?"
        }
}
