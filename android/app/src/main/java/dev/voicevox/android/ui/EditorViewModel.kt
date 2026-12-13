package dev.voicevox.android.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.voicevox.android.core.AudioPlayer
import dev.voicevox.android.core.CharacterInfo
import dev.voicevox.android.core.ModelRepository
import dev.voicevox.android.core.SaveTarget
import dev.voicevox.android.core.SavedAudio
import dev.voicevox.android.core.VoiceModelCatalog
import dev.voicevox.android.core.VoicevoxEngine
import dev.voicevox.android.core.Wav
import dev.voicevox.android.core.WavExportSettings
import dev.voicevox.android.core.WavExportSettingsStore
import dev.voicevox.android.core.WavExporter
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 初期表示するテキスト。 */
private const val DEFAULT_TEXT = "こんにちは。VOICEVOXのAndroid版へようこそ。"

/** デバウンスしてからアクセント解析を走らせる待ち時間。 */
private const val ANALYZE_DEBOUNCE_MS = 450L

/** 話者 + スタイルの組み合わせ（UI の選択単位）。 */
data class VoiceOption(
    val characterName: String,
    val styleName: String,
    val styleId: Int,
) {
    val label: String get() = "$characterName（$styleName）"
}

/** 1 拍分の UI 表現。 */
data class MoraUi(
    val text: String,
    val consonant: String?,
    val vowel: String?,
    /**
     * `consonantLength` / `pitch` は `null` を取りうる（無音の拍など）ので、
     * UI では「未定義」を表現できるよう nullable のまま持つ。
     */
    val consonantLength: Double?,
    val vowelLength: Double,
    val pitch: Double,
) {
    /** 音素の長さ＝子音 + 母音（ミリ秒）。UI のスライダーはこれ 1 本で扱う。 */
    val totalLengthMs: Double get() = ((consonantLength ?: 0.0) + vowelLength) * 1000.0
}

/** アクセント句 1 つ分の UI 表現。 */
data class PhraseUi(
    val index: Int,
    val moras: List<MoraUi>,
    val accent: Int,
    val isInterrogative: Boolean,
    val pauseMora: MoraUi? = null,
) {
    /** どの拍が高いか（`AccentPhrase.accent` は 1 始まり）。 */
    fun accentMarks(): List<Boolean> = moras.indices.map { it < accent }
}

/** 音高（ピッチ）の編集単位。 */
enum class FineEditMode {
    /** 拍の高さ（H / L）をタップで切り替える。 */
    Accent,

    /** 拍ごとのピッチをスライダーで動かす（Hz）。 */
    Pitch,

    /** 拍ごとの長さをスライダーで動かす（ミリ秒）。 */
    Length,
}

enum class EditorPhase {
    /** ONNX Runtime / 辞書の準備中。 */
    Initializing,

    /** 音声モデルが無い（モデル選択画面を出す）。 */
    NeedsModel,

    /** 編集・合成できる。 */
    Ready,

    /** 初期化に失敗（原因を表示）。 */
    Failed,
}

/** 書き出し設定の UI 状態。 */
data class ExportUiState(
    val settings: WavExportSettings = WavExportSettings(),
    /** 実際に保存されるファイル名のプレビュー。 */
    val preview: String = "",
    /** 直前の保存結果（トーストと共有シートに使う）。 */
    val lastSaved: SavedAudio? = null,
    val saving: Boolean = false,
) {
    /** 保存先の表示用ラベル。 */
    val targetLabel: String
        get() =
            when (settings.effectiveTarget()) {
                SaveTarget.Folder -> "フォルダ: ${settings.folderLabel ?: "未選択"}"
                SaveTarget.Music -> "Music/VOICEVOX"
                SaveTarget.AppStorage -> "アプリ専用領域"
            }
}

data class EditorUiState(
    val phase: EditorPhase = EditorPhase.Initializing,
    val errorMessage: String? = null,
    val text: String = DEFAULT_TEXT,
    val voices: List<VoiceOption> = emptyList(),
    val selectedVoice: VoiceOption? = null,
    val speedScale: Float = 1.0f,
    val pitchScale: Float = 0.0f,
    val intonationScale: Float = 1.0f,
    val volumeScale: Float = 1.0f,
    /** 音声の前後の無音（秒）。 */
    val prePhonemeLength: Float = 0.1f,
    val postPhonemeLength: Float = 0.1f,
    /** 出力サンプリングレート。CORE は 24000 の倍数のみ受け付ける。 */
    val outputSamplingRate: Int = 24000,
    val phrases: List<PhraseUi> = emptyList(),
    val analyzing: Boolean = false,
    val synthesizing: Boolean = false,
    /** 最初の音が出るまでの待ちか（ストリーミング）。 */
    val streaming: Boolean = false,
    val playing: Boolean = false,
    val playbackProgress: Float = 0f,
    /** 直近の合成にかかった時間（ミリ秒）。高速化の効果が分かるように表示する。 */
    val lastSynthesisMs: Long? = null,
    val lastAudioSeconds: Double? = null,
    val fineEditMode: FineEditMode = FineEditMode.Accent,
    /** 選択中の拍（`句index:拍index`）。ピッチ・長さの微調整に使う。 */
    val selectedMora: Pair<Int, Int>? = null,
    /** 音素長・ピッチを手で動かしたか（コアの再計算で消えるため表示に出す）。 */
    val moraEdited: Boolean = false,
    /** 合成済みの WAV があり、書き出しできるか。 */
    val hasWav: Boolean = false,
    val showCredits: Boolean = false,
    val export: ExportUiState = ExportUiState(),
)

/**
 * エディタ画面の状態管理。
 *
 * 設計の要点:
 * - **編集（アクセント / ピッチ / 長さ）は推論を呼ばずに手元のデータへ直接書く。**
 *   UI は即座に反映され、音は「再生」を押したときに初めて合成される。
 *   これによりスライダーを動かすたびに数秒待たされることがなくなる（体感速度の要）。
 * - コアの再計算（`replaceMoraData`）は「アクセントを変えたとき」と
 *   「音素長を変えたとき」だけ、必要な範囲に絞って呼ぶ。
 * - 合成はストリーミング（`createAudioFeature` + `render`）で行い、
 *   最初のチャンクができた時点で再生を始める。
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        private const val TAG = "EditorViewModel"
        private const val PROGRESS_INTERVAL_MS = 120L

        /** 選べるサンプリングレート（CORE の制約: 24000 の倍数）。 */
        val SAMPLING_RATES = listOf(24000, 48000)
    }

    private val engine = VoicevoxEngine.get(app)
    private val repository = ModelRepository(app)
    private val player = AudioPlayer(viewModelScope)
    private val exportStore = WavExportSettingsStore(app)
    private val exporter = WavExporter(app)

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val _downloadState =
        MutableStateFlow<ModelRepository.DownloadState>(ModelRepository.DownloadState.Idle)

    // ---- 内部状態（UI に出さないもの）

    /** コアが返すアクセント句（編集対象の実体）。UI の表示はこれを元に作る。 */
    private var accentPhrases: List<AccentPhrase> = emptyList()

    /** 現在のクエリ。スライダーの値は合成直前にここへ反映する。 */
    private var audioQuery: AudioQuery? = null

    /** 直近の合成結果（完成した WAV）。 */
    private var pendingWav: ByteArray? = null

    /** 合成中のキャンセルフラグ。 */
    private val synthCancel = AtomicBoolean(false)

    private var analyzeJob: Job? = null
    private var progressJob: Job? = null
    private var currentModel: String? = null

    init {
        refreshExportPreview()
        bootstrap()
    }

    // ------------------------------------------------------------------ 起動

    private fun bootstrap() {
        viewModelScope.launch {
            try {
                // 1. 辞書（初回のみ展開 or ダウンロード）
                repository.installDictFromAssetsIfNeeded()

                // 2. Synthesizer 初期化（数秒かかる）
                engine.warmUp()

                // 3. 有効なモデルがあれば読み込む
                val enabled = repository.enabledModels().filter { repository.isDownloaded(it) }
                val target =
                    repository.lastModel()?.takeIf { it in enabled } ?: enabled.firstOrNull()
                if (target == null) {
                    _state.update { it.copy(phase = EditorPhase.NeedsModel) }
                    return@launch
                }
                activateModel(target)
            } catch (e: Throwable) {
                Log.e(TAG, "Initialization failed", e)
                _state.update {
                    it.copy(
                        phase = EditorPhase.Failed,
                        errorMessage = e.message ?: e.javaClass.simpleName,
                    )
                }
            }
        }
    }

    /** モデルを読み込み、話者一覧を作り、現在のテキストを解析する。 */
    private suspend fun activateModel(fileName: String) {
        currentModel = fileName
        engine.loadModel(repository.modelFile(fileName))
        repository.setLastModel(fileName)

        val available = engine.availableStyleIds()
        val voices =
            buildVoices(VoiceModelCatalog.model(fileName)?.characters.orEmpty(), available)
        val selected = voices.firstOrNull()

        pendingWav = null
        _state.update {
            it.copy(
                phase = EditorPhase.Ready,
                voices = voices,
                selectedVoice = selected,
                errorMessage = null,
                hasWav = false,
                phrases = emptyList(),
                selectedMora = null,
                moraEdited = false,
            )
        }
        analyze(_state.value.text)
    }

    /**
     * カタログ（名前）とコア（実際に使えるスタイル ID）を突き合わせる。
     * コアが ID 集合を返せない場合はカタログをそのまま使う。
     */
    private fun buildVoices(
        characters: List<CharacterInfo>,
        available: Set<Int>?,
    ): List<VoiceOption> =
        characters.flatMap { character ->
            character.styles
                .filter { available == null || it.styleId in available }
                .map { style -> VoiceOption(character.name, style.name, style.styleId) }
        }

    // ------------------------------------------------------------------ 解析

    fun onTextChange(text: String) {
        pendingWav = null
        _state.update { it.copy(text = text, hasWav = false) }
        analyzeJob?.cancel()
        analyzeJob =
            viewModelScope.launch {
                delay(ANALYZE_DEBOUNCE_MS)
                analyze(text)
            }
    }

    fun onVoiceSelected(option: VoiceOption) {
        if (option == _state.value.selectedVoice) return
        stop()
        pendingWav = null
        _state.update {
            it.copy(
                selectedVoice = option,
                phrases = emptyList(),
                hasWav = false,
                selectedMora = null,
                moraEdited = false,
            )
        }
        viewModelScope.launch { analyze(_state.value.text) }
    }

    private suspend fun analyze(text: String) {
        val voice = _state.value.selectedVoice ?: return
        if (text.isBlank()) {
            audioQuery = null
            accentPhrases = emptyList()
            pendingWav = null
            _state.update { it.copy(phrases = emptyList(), hasWav = false, selectedMora = null) }
            return
        }
        _state.update { it.copy(analyzing = true) }
        try {
            val query = engine.createAudioQuery(text, voice.styleId)
            audioQuery = query
            accentPhrases = query.accentPhrases
            pendingWav = null
            _state.update {
                it.copy(
                    analyzing = false,
                    phrases = accentPhrases.mapIndexed { i, p -> toPhraseUi(i, p) },
                    hasWav = false,
                    errorMessage = null,
                    selectedMora = null,
                    moraEdited = false,
                )
            }
            refreshExportPreview()
        } catch (e: Throwable) {
            Log.e(TAG, "analyze failed", e)
            _state.update { it.copy(analyzing = false, errorMessage = e.message) }
        }
    }

    private fun toPhraseUi(index: Int, phrase: AccentPhrase): PhraseUi =
        PhraseUi(
            index = index,
            moras =
                phrase.moras.map { mora ->
                    MoraUi(
                        text = mora.text?.takeIf { it.isNotEmpty() } ?: "?",
                        consonant = mora.consonant,
                        vowel = mora.vowel,
                        consonantLength = mora.consonantLength,
                        vowelLength = mora.vowelLength,
                        pitch = mora.pitch,
                    )
                },
            accent = phrase.accent,
            isInterrogative = phrase.isInterrogative,
            pauseMora = phrase.pauseMora?.let { toMoraUi(it) },
        )

    private fun toMoraUi(mora: jp.hiroshiba.voicevoxcore.Mora): MoraUi =
        MoraUi(
            text = mora.text?.takeIf { it.isNotEmpty() } ?: "?",
            consonant = mora.consonant,
            vowel = mora.vowel,
            consonantLength = mora.consonantLength,
            vowelLength = mora.vowelLength,
            pitch = mora.pitch,
        )

    // ------------------------------------------------------------------ アクセント編集

    /** 句のアクセント位置を動かす（-1 / +1）。 */
    fun shiftAccent(index: Int, delta: Int) {
        val phrase = accentPhrases.getOrNull(index) ?: return
        if (!engine.shiftAccent(phrase, delta)) return
        pendingWav = null
        // UI は即時反映（コアの再計算を待たない）
        _state.update { s ->
            s.copy(
                phrases =
                    s.phrases.map {
                        if (it.index == index) it.copy(accent = phrase.accent) else it
                    },
                hasWav = false,
            )
        }
        recalculateMoraData()
    }

    /** 疑問文の語尾上げを切り替える。 */
    fun toggleInterrogative(index: Int) {
        val phrase = accentPhrases.getOrNull(index) ?: return
        phrase.isInterrogative = !phrase.isInterrogative
        _state.update { s ->
            s.copy(
                phrases =
                    s.phrases.map {
                        if (it.index == index) {
                            it.copy(isInterrogative = phrase.isInterrogative)
                        } else {
                            it
                        }
                    },
            )
        }
        recalculateMoraData()
    }

    /** 拍をタップして H / L を切り替える（[FineEditMode.Accent] の操作）。 */
    fun toggleMoraAccent(phraseIndex: Int, moraIndex: Int) {
        // 「この拍まで高い」= accent を moraIndex + 1 に設定するのと同じ
        val phrase = accentPhrases.getOrNull(phraseIndex) ?: return
        val target = moraIndex + 1
        val newAccent = if (phrase.accent == target) 1 else target
        val delta = newAccent - phrase.accent
        if (delta != 0 && engine.shiftAccent(phrase, delta)) {
            pendingWav = null
            _state.update { s ->
                s.copy(
                    phrases =
                        s.phrases.map {
                            if (it.index == phraseIndex) it.copy(accent = phrase.accent) else it
                        },
                    hasWav = false,
                )
            }
            recalculateMoraData()
        }
    }

    /**
     * アクセントを変えたときの再計算。
     *
     * 以前は `replaceMoraData` を毎回呼んでいたが、これは音高と音素長の両方を
     * 初期化してしまう（手で動かしたピッチ・長さが消える）。そこで
     * 「音素長 → 音高」を個別に呼んで、意図した範囲だけ更新する。
     */
    private fun recalculateMoraData() {
        val voice = _state.value.selectedVoice ?: return
        val edited = _state.value.moraEdited
        viewModelScope.launch {
            try {
                val recalculated =
                    if (edited) {
                        // 手動編集を尊重: 音素長だけコアに合わせて取り直す
                        engine.replacePhonemeLength(accentPhrases, voice.styleId)
                    } else {
                        engine.replaceMoraData(accentPhrases, voice.styleId)
                    }
                applyRecalculated(recalculated)
            } catch (e: Throwable) {
                Log.e(TAG, "recalculate failed", e)
                _state.update { it.copy(errorMessage = e.message) }
            }
        }
    }

    private fun applyRecalculated(recalculated: List<AccentPhrase>) {
        accentPhrases = recalculated
        audioQuery =
            audioQuery?.let { query ->
                query.accentPhrases = recalculated
                query
            } ?: AudioQuery.fromAccentPhrases(recalculated)
        pendingWav = null
        _state.update { s ->
            s.copy(
                phrases = accentPhrases.mapIndexed { i, p -> toPhraseUi(i, p) },
                hasWav = false,
            )
        }
    }

    // ------------------------------------------------------------------ ピッチ・音素長の微調整

    fun setFineEditMode(mode: FineEditMode) = _state.update { it.copy(fineEditMode = mode) }

    fun selectMora(phraseIndex: Int, moraIndex: Int) {
        val current = _state.value.selectedMora
        val next = phraseIndex to moraIndex
        _state.update { it.copy(selectedMora = if (current == next) null else next) }
    }

    /** 選択中の拍、無ければ null。 */
    fun selectedMoraInfo(): Triple<Int, Int, MoraUi>? {
        val (phraseIndex, moraIndex) = _state.value.selectedMora ?: return null
        val mora = accentPhrases.getOrNull(phraseIndex)?.moras?.getOrNull(moraIndex) ?: return null
        return Triple(phraseIndex, moraIndex, toMoraUi(mora))
    }

    /**
     * 選択中の拍のピッチを Hz で設定する（推論なし・即時反映）。
     *
     * コアは合成時にモーラの `pitch` をそのまま使うので、ここで書き換えれば
     * 次回の合成に反映される。intonationScale とは独立に効く。
     */
    fun setMoraPitch(hz: Float) {
        val (phraseIndex, moraIndex, _) = selectedMoraInfo() ?: return
        val mora = accentPhrases[phraseIndex].moras[moraIndex]
        mora.pitch = hz.toDouble()
        pendingWav = null
        _state.update { s ->
            s.copy(
                phrases =
                    s.phrases.map {
                        if (it.index != phraseIndex) {
                            it
                        } else {
                            it.copy(
                                moras =
                                    it.moras.mapIndexed { i, m ->
                                        if (i == moraIndex) m.copy(pitch = hz.toDouble()) else m
                                    },
                            )
                        }
                    },
                hasWav = false,
                moraEdited = true,
            )
        }
    }

    /**
     * 選択中の拍の音素長をミリ秒で設定する（推論なし・即時反映）。
     *
     * 子音がある拍（か・さ・た…）は子音と母音の比率を保ったまま配分する。
     */
    fun setMoraLength(ms: Float) {
        val (phraseIndex, moraIndex, _) = selectedMoraInfo() ?: return
        val mora = accentPhrases[phraseIndex].moras[moraIndex]
        val seconds = (ms / 1000.0).coerceIn(0.02, 1.5)
        val consonant = mora.consonantLength
        if (consonant == null) {
            mora.vowelLength = seconds
        } else {
            val ratio = (consonant / ((consonant + mora.vowelLength).coerceAtLeast(1e-6)))
                .coerceIn(0.1, 0.9)
            mora.consonantLength = seconds * ratio
            mora.vowelLength = seconds * (1 - ratio)
        }
        pendingWav = null
        _state.update { s ->
            s.copy(
                phrases =
                    s.phrases.map {
                        if (it.index != phraseIndex) {
                            it
                        } else {
                            it.copy(
                                moras =
                                    it.moras.mapIndexed { i, m ->
                                        if (i == moraIndex) {
                                            m.copy(
                                                consonantLength = mora.consonantLength,
                                                vowelLength = mora.vowelLength,
                                            )
                                        } else {
                                            m
                                        }
                                    },
                            )
                        }
                    },
                hasWav = false,
                moraEdited = true,
            )
        }
    }

    /** 拍のピッチを ±delta Hz 動かす（スライダー補助）。 */
    fun nudgeMoraPitch(delta: Float) {
        val (_, _, ui) = selectedMoraInfo() ?: return
        setMoraPitch((ui.pitch + delta).toFloat().coerceIn(20f, 1200f))
    }

    /** 選択中の句全体のピッチを上下させる（まとめて動かしたいとき）。 */
    fun shiftPhrasePitch(phraseIndex: Int, deltaHz: Float) {
        val phrase = accentPhrases.getOrNull(phraseIndex) ?: return
        phrase.moras.forEach { mora ->
            mora.pitch = (mora.pitch + deltaHz).coerceIn(20.0, 1200.0)
        }
        pendingWav = null
        _state.update { s ->
            s.copy(
                phrases =
                    s.phrases.map {
                        if (it.index != phraseIndex) {
                            it
                        } else {
                            it.copy(
                                moras = it.moras.map { m -> m.copy(pitch = (m.pitch + deltaHz).coerceAtLeast(20.0)) },
                            )
                        }
                    },
                hasWav = false,
                moraEdited = true,
            )
        }
    }

    /** 手動編集を破棄してコアの推定値に戻す。 */
    fun resetMoraEdits() {
        val voice = _state.value.selectedVoice ?: return
        viewModelScope.launch {
            try {
                val recalculated = engine.replaceMoraData(accentPhrases, voice.styleId)
                _state.update { it.copy(moraEdited = false) }
                applyRecalculated(recalculated)
            } catch (e: Throwable) {
                Log.e(TAG, "resetMoraEdits failed", e)
                _state.update { it.copy(errorMessage = e.message) }
            }
        }
    }

    // ------------------------------------------------------------------ スライダー

    // スライダーを動かしたら合成済み WAV は古くなるので破棄する
    fun onSpeedChange(value: Float) = updateScale { it.copy(speedScale = value) }

    fun onPitchChange(value: Float) = updateScale { it.copy(pitchScale = value) }

    fun onIntonationChange(value: Float) = updateScale { it.copy(intonationScale = value) }

    fun onVolumeChange(value: Float) = updateScale { it.copy(volumeScale = value) }

    fun onPrePhonemeChange(value: Float) = updateScale { it.copy(prePhonemeLength = value) }

    fun onPostPhonemeChange(value: Float) = updateScale { it.copy(postPhonemeLength = value) }

    fun onSamplingRateChange(value: Int) =
        updateScale { it.copy(outputSamplingRate = value.coerceIn(24000, 48000)) }

    private fun updateScale(block: (EditorUiState) -> EditorUiState) {
        pendingWav = null
        _state.update { block(it).copy(hasWav = false) }
    }

    // ------------------------------------------------------------------ 再生

    /**
     * 合成して再生する。
     *
     * ストリーミング: `AudioFeature` を作ったら 28 フレーム（約 0.3 秒）ずつ `render` し、
     * 出来た分から [AudioPlayer] に積む。1 チャンク目が届いた瞬間に音が出始めるので、
     * 長文でも待ち時間が短い。合成が全部終わると WAV として書き出し用に保持する。
     */
    fun play() {
        val voice = _state.value.selectedVoice ?: return
        if (_state.value.synthesizing) return
        val startedAt = System.nanoTime()
        _state.update { it.copy(synthesizing = true, streaming = true, errorMessage = null) }
        synthCancel.set(false)
        viewModelScope.launch {
            try {
                val query = audioQuery ?: engine.createAudioQuery(_state.value.text, voice.styleId)
                audioQuery = query
                applyScales(query)
                query.validate()

                val rate = query.outputSamplingRate.takeIf { it > 0 } ?: 24000
                val channels = if (query.outputStereo) 2 else 1
                val format = Wav.Format(rate, channels, 16, 0, 44)
                val chunks = ArrayList<ByteArray>()
                val expectedBytes = estimateBytes(query, rate, channels)

                try {
                    streamInto(query, voice, format, expectedBytes, chunks) {
                        _state.update {
                            it.copy(
                                synthesizing = false,
                                streaming = false,
                                playing = true,
                                playbackProgress = 0f,
                            )
                        }
                        startProgressPolling()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // 古い VVM（vvm_format_version 1）では createAudioFeature が使えない。
                    // その場合は従来の一括合成にフォールバックし、少なくとも音は出す。
                    Log.w(TAG, "streaming failed; falling back to one-shot synthesis", e)
                    player.stop()
                    _state.update { it.copy(playing = false, playbackProgress = 0f) }
                    val wav = engine.synthesize(query, voice.styleId)
                    pendingWav = wav
                    val elapsed = (System.nanoTime() - startedAt) / 1_000_000
                    _state.update {
                        it.copy(
                            synthesizing = false,
                            streaming = false,
                            hasWav = true,
                            lastSynthesisMs = elapsed,
                            lastAudioSeconds =
                                Wav.parseFormat(wav)?.let { Wav.durationSeconds(it) } ?: 0.0,
                        )
                    }
                    player.play(wav) {
                        _state.update { it.copy(playing = false, playbackProgress = 0f) }
                    }
                    _state.update { it.copy(playing = true) }
                    startProgressPolling()
                    refreshExportPreview()
                    return@launch
                }
                player.endStream()

                val pcmBytes = concat(chunks)
                val wav =
                    ByteArrayOutputStream(pcmBytes.size + 44)
                        .apply {
                            write(Wav.header(rate, channels, pcmBytes.size))
                            write(pcmBytes)
                        }
                        .toByteArray()
                pendingWav = wav

                val elapsed = (System.nanoTime() - startedAt) / 1_000_000
                val seconds = pcmBytes.size.toDouble() / (rate * channels * 2).coerceAtLeast(1)
                _state.update {
                    it.copy(
                        synthesizing = false,
                        streaming = false,
                        hasWav = true,
                        lastSynthesisMs = elapsed,
                        lastAudioSeconds = seconds,
                    )
                }
                refreshExportPreview()
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.i(TAG, "synthesis cancelled")
                _state.update { it.copy(synthesizing = false, streaming = false) }
            } catch (e: Throwable) {
                Log.e(TAG, "synthesis failed", e)
                player.stop()
                _state.update {
                    it.copy(
                        synthesizing = false,
                        streaming = false,
                        playing = false,
                        errorMessage = e.message,
                    )
                }
            }
        }
    }

    /**
     * ストリーミング合成の本体。最初のチャンクが届いた時点で [onStarted] を呼び、再生を始める。
     */
    private suspend fun streamInto(
        query: AudioQuery,
        voice: VoiceOption,
        format: Wav.Format,
        expectedBytes: Int,
        chunks: MutableList<ByteArray>,
        onStarted: () -> Unit,
    ) {
        var started = false
        engine.synthesizeStreaming(query, voice.styleId, synthCancel) { pcm, _ ->
            chunks += pcm
            if (!started) {
                // 最初のチャンクで再生開始（prePhonemeLength の無音中に鳴り始める）
                // 長い文ほど末尾の余韻を長めに取り、語尾が切れないようにする
                val tailMs = (120 + expectedBytes / 48000 * 8).coerceIn(120, 400)
                player.startStream(format, expected = expectedBytes, tailMarginMs = tailMs) {
                    _state.update { it.copy(playing = false, playbackProgress = 0f) }
                }
                onStarted()
                started = true
            }
            if (!player.enqueue(pcm)) {
                throw kotlinx.coroutines.CancellationException("playback stopped")
            }
        }
    }

    /** クエリからおおよその PCM バイト数を見積もる（進捗表示用）。 */
    private fun estimateBytes(query: AudioQuery, rate: Int, channels: Int): Int {
        val moraSeconds =
            query.accentPhrases.sumOf { phrase ->
                phrase.moras.sumOf { (it.consonantLength ?: 0.0) + it.vowelLength } +
                    (phrase.pauseMora?.let { (it.consonantLength ?: 0.0) + it.vowelLength } ?: 0.0)
            }
        val totalSeconds =
            (moraSeconds / query.speedScale.coerceAtLeast(0.1)) +
                query.prePhonemeLength + query.postPhonemeLength
        return (totalSeconds * rate * channels * 2).toInt().coerceAtLeast(0)
    }

    private fun concat(chunks: List<ByteArray>): ByteArray {
        if (chunks.size == 1) return chunks[0]
        val out = ByteArrayOutputStream(chunks.sumOf { it.size })
        chunks.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun startProgressPolling() {
        progressJob?.cancel()
        progressJob =
            viewModelScope.launch {
                while (isActive && player.isPlaying) {
                    _state.update { it.copy(playbackProgress = player.progress) }
                    delay(PROGRESS_INTERVAL_MS)
                }
            }
    }

    fun stop() {
        synthCancel.set(true)
        progressJob?.cancel()
        player.stop()
        _state.update { it.copy(playing = false, playbackProgress = 0f, streaming = false) }
    }

    /** スライダーの値をクエリへ反映する。 */
    private fun applyScales(query: AudioQuery) {
        val s = _state.value
        query.speedScale = s.speedScale.toDouble()
        query.pitchScale = s.pitchScale.toDouble()
        query.intonationScale = s.intonationScale.toDouble()
        query.volumeScale = s.volumeScale.toDouble()
        query.prePhonemeLength = s.prePhonemeLength.toDouble()
        query.postPhonemeLength = s.postPhonemeLength.toDouble()
        query.outputSamplingRate = s.outputSamplingRate
    }

    // ------------------------------------------------------------------ 書き出し

    /** 書き出す（未合成なら合成してから）。 */
    fun exportWav(onSaved: (SavedAudio) -> Unit) {
        val voice = _state.value.selectedVoice ?: return
        if (_state.value.export.saving) return
        _state.update { it.copy(export = it.export.copy(saving = true)) }
        viewModelScope.launch {
            try {
                val bytes =
                    pendingWav
                        ?: synthWholeWav(voice).also { pendingWav = it }
                val settings = _state.value.export.settings
                val desiredName = buildExportFileName(settings)
                val saved = exporter.save(bytes, settings, desiredName)
                _state.update {
                    it.copy(
                        hasWav = true,
                        export = it.export.copy(saving = false, lastSaved = saved),
                    )
                }
                onSaved(saved)
            } catch (e: Throwable) {
                Log.e(TAG, "export failed", e)
                _state.update {
                    it.copy(
                        export = it.export.copy(saving = false),
                        errorMessage = "保存に失敗しました: ${e.message}",
                    )
                }
            }
        }
    }

    /** 一括合成（書き出し用。ストリーミングせずに 1 本の WAV を作る）。 */
    private suspend fun synthWholeWav(voice: VoiceOption): ByteArray {
        val query = audioQuery ?: engine.createAudioQuery(_state.value.text, voice.styleId)
        audioQuery = query
        applyScales(query)
        query.validate()
        return engine.synthesize(query, voice.styleId)
    }

    // ------------------------------------------------------------------ 書き出し設定

    /** 設定を更新し、ファイル名プレビューも作り直す。 */
    fun updateExportSettings(block: (WavExportSettings) -> WavExportSettings) {
        val next = block(_state.value.export.settings)
        exportStore.save(next)
        _state.update { it.copy(export = it.export.copy(settings = next)) }
        refreshExportPreview()
    }

    fun onSaveTargetChange(target: SaveTarget) =
        updateExportSettings { it.copy(target = target) }

    fun onFileNameTemplateChange(template: String) =
        updateExportSettings { it.copy(fileNameTemplate = template) }

    fun onAutoNumberChange(enabled: Boolean) =
        updateExportSettings { it.copy(autoNumber = enabled) }

    /**
     * SAF でフォルダを選んだとき。
     * 表示名は URI から取れないので、[folderLabel]（Activity 側で解決）を受け取る。
     */
    fun onFolderPicked(uri: Uri, folderLabel: String?) {
        updateExportSettings {
            it.copy(
                target = SaveTarget.Folder,
                folderUri = uri.toString(),
                folderLabel = folderLabel,
            )
        }
    }

    fun clearFolder() =
        updateExportSettings { it.copy(folderUri = null, folderLabel = null) }

    /** 直前の保存結果を消す（共有シートを出した後など）。 */
    fun clearLastSaved() = _state.update { it.copy(export = it.export.copy(lastSaved = null)) }

    /** 設定に基づくファイル名（拡張子込み）。 */
    fun buildExportFileName(settings: WavExportSettings = _state.value.export.settings): String {
        val voice = _state.value.selectedVoice
        return WavExportSettingsStore.renderFileName(
            template = settings.fileNameTemplate,
            text = _state.value.text,
            characterName = voice?.characterName ?: "voicevox",
            styleName = voice?.styleName ?: "normal",
            index = 1,
        )
    }

    private fun refreshExportPreview() {
        val settings = _state.value.export.settings
        val preview = buildExportFileName(settings)
        _state.update { it.copy(export = it.export.copy(preview = preview)) }
    }

    /** 共有用のクレジット表記（利用規約対応）。 */
    fun creditForCurrentVoice(): String {
        val voice = _state.value.selectedVoice ?: return ""
        val character =
            VoiceModelCatalog.models
                .flatMap { it.characters }
                .firstOrNull { it.name == voice.characterName }
        return character?.credit ?: "VOICEVOX:${voice.characterName}"
    }

    // ------------------------------------------------------------------ モデル管理

    fun downloadState(): StateFlow<ModelRepository.DownloadState> = _downloadState

    /** モデルを取得（済なら即）して読み込む。 */
    fun downloadModel(fileName: String) {
        if (_state.value.synthesizing) return
        viewModelScope.launch {
            stop()
            if (repository.isDownloaded(fileName)) {
                activateAndReturn(fileName)
                return@launch
            }
            repository.downloadModel(fileName)
            _downloadState.value = repository.state.value
            if (repository.state.value is ModelRepository.DownloadState.Done) {
                activateAndReturn(fileName)
            }
        }
    }

    /** ストレージから VVM を取り込む（自前ビルドした VVM など）。 */
    fun importModel(uri: Uri, fileName: String) {
        viewModelScope.launch {
            if (repository.importModel(uri, fileName)) {
                activateAndReturn(fileName)
            } else {
                _state.update { it.copy(errorMessage = "VVM の取り込みに失敗しました") }
            }
        }
    }

    /** 読み込んで、成功したらエディタ画面へ戻す。 */
    private suspend fun activateAndReturn(fileName: String) {
        try {
            activateModel(fileName)
            if (_state.value.voices.isNotEmpty()) {
                _state.update { it.copy(phase = EditorPhase.Ready) }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to activate $fileName", e)
            _state.update { it.copy(errorMessage = e.message) }
        }
    }

    fun deleteModel(fileName: String) {
        repository.deleteModel(fileName)
        if (currentModel != fileName) return

        stop()
        currentModel = null
        audioQuery = null
        pendingWav = null
        accentPhrases = emptyList()
        _state.update {
            it.copy(
                phase = EditorPhase.NeedsModel,
                voices = emptyList(),
                selectedVoice = null,
                phrases = emptyList(),
                hasWav = false,
            )
        }
    }

    fun installedModels(): List<String> = repository.downloadedModels()

    /** エディタからモデル選択画面を開く。 */
    fun openModelPicker() {
        stop()
        _state.update { it.copy(phase = EditorPhase.NeedsModel) }
    }

    /** モデル選択画面からエディタへ戻る（モデル読み込み済みのときのみ）。 */
    fun backToEditor() {
        if (engine.isModelLoaded() && _state.value.voices.isNotEmpty()) {
            _state.update { it.copy(phase = EditorPhase.Ready) }
        }
    }

    fun showCredits(show: Boolean) = _state.update { it.copy(showCredits = show) }

    fun clearError() = _state.update { it.copy(errorMessage = null) }

    override fun onCleared() {
        synthCancel.set(true)
        progressJob?.cancel()
        player.stop()
        super.onCleared()
    }
}
