package dev.voicevox.android.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.voicevox.android.core.AudioPlayer
import dev.voicevox.android.core.CharacterInfo
import dev.voicevox.android.core.ModelRepository
import dev.voicevox.android.core.VoiceModelCatalog
import dev.voicevox.android.core.VoicevoxEngine
import dev.voicevox.android.core.Wav
import java.io.File
import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/** アクセント句 1 つ分の UI 表現。 */
data class PhraseUi(
    val index: Int,
    val moras: List<String>,
    val accent: Int,
    val isInterrogative: Boolean,
) {
    /** どの拍が高いか（`AccentPhrase.accent` は 1 始まり）。 */
    fun accentMarks(): List<Boolean> = moras.indices.map { it < accent }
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
    val phrases: List<PhraseUi> = emptyList(),
    val analyzing: Boolean = false,
    val synthesizing: Boolean = false,
    val playing: Boolean = false,
    val playbackProgress: Float = 0f,
    /** 合成済みの WAV があり、書き出しできるか。 */
    val hasWav: Boolean = false,
    val showCredits: Boolean = false,
)

/**
 * エディタ画面の状態管理。
 *
 * - 合成は必ず [VoicevoxEngine] の専用スレッド上で行う（[viewModelScope] から suspend で呼ぶ）。
 * - テキスト変更はデバウンスしてからアクセント解析する（1 文字ごとに推論しない）。
 * - スライダーは合成直前に [AudioQuery] へ流し込む（解析のやり直しは不要）。
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        private const val TAG = "EditorViewModel"
        private const val PROGRESS_INTERVAL_MS = 120L
    }

    private val engine = VoicevoxEngine.get(app)
    private val repository = ModelRepository(app)
    private val player = AudioPlayer(viewModelScope)

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val _downloadState =
        MutableStateFlow<ModelRepository.DownloadState>(ModelRepository.DownloadState.Idle)

    // ---- 内部状態（UI に出さないもの）

    /** コアが返すアクセント句（編集対象の実体）。 */
    private var accentPhrases: List<AccentPhrase> = emptyList()

    /** 現在のクエリ。スライダーの値は合成直前にここへ反映する。 */
    private var audioQuery: AudioQuery? = null

    /** 直近の合成結果。テキスト・話者・スライダーが変わったら破棄する。 */
    private var pendingWav: ByteArray? = null

    private var analyzeJob: Job? = null
    private var progressJob: Job? = null
    private var currentModel: String? = null

    init {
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
        _state.update { it.copy(selectedVoice = option, phrases = emptyList(), hasWav = false) }
        viewModelScope.launch { analyze(_state.value.text) }
    }

    private suspend fun analyze(text: String) {
        val voice = _state.value.selectedVoice ?: return
        if (text.isBlank()) {
            audioQuery = null
            accentPhrases = emptyList()
            pendingWav = null
            _state.update { it.copy(phrases = emptyList(), hasWav = false) }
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
                )
            }
        } catch (e: Throwable) {
            Log.e(TAG, "analyze failed", e)
            _state.update { it.copy(analyzing = false, errorMessage = e.message) }
        }
    }

    private fun toPhraseUi(index: Int, phrase: AccentPhrase): PhraseUi =
        PhraseUi(
            index = index,
            moras = phrase.moras.map { it.text?.takeIf { t -> t.isNotEmpty() } ?: "?" },
            accent = phrase.accent,
            isInterrogative = phrase.isInterrogative,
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
        recalculate()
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
        recalculate()
    }

    /** 編集後に音素長・音高をコアに再計算させる（ENGINE の `/accent_phrases` 相当）。 */
    private fun recalculate() {
        val voice = _state.value.selectedVoice ?: return
        viewModelScope.launch {
            try {
                val rebuilt = engine.rebuildQuery(accentPhrases, voice.styleId)
                audioQuery = rebuilt
                accentPhrases = rebuilt.accentPhrases
                pendingWav = null
                _state.update { s ->
                    s.copy(
                        phrases = accentPhrases.mapIndexed { i, p -> toPhraseUi(i, p) },
                        hasWav = false,
                    )
                }
            } catch (e: Throwable) {
                Log.e(TAG, "rebuildQuery failed", e)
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

    private fun updateScale(block: (EditorUiState) -> EditorUiState) {
        pendingWav = null
        _state.update { block(it).copy(hasWav = false) }
    }

    // ------------------------------------------------------------------ 再生

    fun play() {
        val voice = _state.value.selectedVoice ?: return
        if (_state.value.synthesizing) return
        _state.update { it.copy(synthesizing = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val query = audioQuery ?: engine.createAudioQuery(_state.value.text, voice.styleId)
                audioQuery = query
                applyScales(query)
                val wav = engine.synthesize(query, voice.styleId)
                pendingWav = wav
                _state.update { it.copy(synthesizing = false, hasWav = true) }
                startPlayback(wav)
            } catch (e: Throwable) {
                Log.e(TAG, "synthesis failed", e)
                _state.update { it.copy(synthesizing = false, errorMessage = e.message) }
            }
        }
    }

    private fun startPlayback(wav: ByteArray) {
        player.play(wav) {
            _state.update { it.copy(playing = false, playbackProgress = 0f) }
        }
        _state.update { it.copy(playing = true, playbackProgress = 0f) }
        // AudioTrack はコールバックを出さないので、再生位置はポーリングして反映する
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
        progressJob?.cancel()
        player.stop()
        _state.update { it.copy(playing = false, playbackProgress = 0f) }
    }

    /** スライダーの値をクエリへ反映する。 */
    private fun applyScales(query: AudioQuery) {
        val s = _state.value
        query.speedScale = s.speedScale.toDouble()
        query.pitchScale = s.pitchScale.toDouble()
        query.intonationScale = s.intonationScale.toDouble()
        query.volumeScale = s.volumeScale.toDouble()
    }

    // ------------------------------------------------------------------ 書き出し

    /**
     * 直近の WAV をキャッシュに書き出して [onReady] に渡す。
     * 未合成なら合成してから書き出す。
     */
    fun exportWav(onReady: (File) -> Unit) {
        val voice = _state.value.selectedVoice ?: return
        viewModelScope.launch {
            try {
                val file =
                    withContext(Dispatchers.IO) {
                        val cached = pendingWav
                        val bytes =
                            cached
                                ?: engine
                                    .synthesize(
                                        (audioQuery
                                                ?: engine.createAudioQuery(
                                                    _state.value.text,
                                                    voice.styleId,
                                                ))
                                            .also { applyScales(it) },
                                        voice.styleId,
                                    )
                                    .also { pendingWav = it }
                        val dir =
                            File(getApplication<Application>().cacheDir, "export").apply {
                                mkdirs()
                            }
                        File(dir, Wav.suggestedFileName(voice.characterName, voice.styleName)).apply {
                            writeBytes(bytes)
                        }
                    }
                _state.update { it.copy(hasWav = true) }
                onReady(file)
            } catch (e: Throwable) {
                Log.e(TAG, "export failed", e)
                _state.update { it.copy(errorMessage = e.message) }
            }
        }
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
        progressJob?.cancel()
        player.stop()
        super.onCleared()
    }
}
