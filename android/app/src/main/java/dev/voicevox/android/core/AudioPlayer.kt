package dev.voicevox.android.core

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WAV を [android.media.AudioTrack] でストリーミング再生する。
 *
 * 再生位置を UI に反映するため、[progress] を 100ms 間隔で更新する。
 * 再生・停止は繰り返し呼ばれる前提なので、常に前回の再生を止めてから始める。
 */
class AudioPlayer(private val scope: CoroutineScope) {

    companion object {
        private const val TAG = "AudioPlayer"
    }

    /** 再生位置 0.0〜1.0（UI バインディング用）。 */
    var progress: Float = 0f
        private set

    var isPlaying: Boolean = false
        private set

    private var job: Job? = null
    private var track: android.media.AudioTrack? = null

    /** 再生終了時に呼ぶフック（進捗ポーリングの停止など）。 */
    private var onFinishHook: (() -> Unit)? = null

    /** WAV を再生する。前回の再生は停止する。 */
    fun play(wav: ByteArray, onFinished: () -> Unit = {}) {
        stop()
        onFinishHook = onFinished
        val format = Wav.parseFormat(wav)
        if (format == null) {
            Log.e(TAG, "Cannot parse WAV")
            onFinished()
            return
        }
        val pcm = Wav.pcm(wav)
        val totalBytes = pcm.size.coerceAtLeast(1)
        val audioTrack = Wav.newAudioTrack(format)
        track = audioTrack
        isPlaying = true
        progress = 0f

        job =
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        audioTrack.play()
                        // 20ms 分ずつ書き込む（小さいとオーバーヘッド、大きいと停止が遅れる）
                        val chunk = (format.sampleRate * format.channels * 2 / 50).coerceAtLeast(2048)
                        var written = 0
                        while (written < pcm.size) {
                            val end = minOf(written + chunk, pcm.size)
                            val count = audioTrack.write(pcm, written, end - written)
                            if (count <= 0) break
                            written += count
                            progress = written.toFloat() / totalBytes
                        }
                    }
                    // 書き込み後、再生バッファが空になるまで待つ
                    waitForDrain(audioTrack, format)
                } catch (e: Exception) {
                    Log.w(TAG, "Playback aborted", e)
                } finally {
                    runCatching { audioTrack.stop() }
                    runCatching { audioTrack.release() }
                    // キャンセル（stop()）後はフックを呼ばない。呼ぶと状態を上書きしてしまう。
                    if (isActive) {
                        track = null
                        isPlaying = false
                        progress = 0f
                        onFinishHook?.invoke()
                        onFinishHook = null
                    }
                }
            }
    }

    private suspend fun waitForDrain(
        audioTrack: android.media.AudioTrack,
        format: Wav.Format,
    ) {
        // AudioTrack には「残り再生時間」の API が無いので、バッファ分だけ待つ
        val bufferSeconds =
            (audioTrack.bufferSizeInFrames.toDouble() / format.sampleRate).coerceAtLeast(0.05)
        kotlinx.coroutines.delay((bufferSeconds * 1000).toLong() + 50)
    }

    /** 再生中のフォアグラウンド保証用（将来のサービス化で使う）。 */
    @Suppress("unused")
    fun currentTrack(): android.media.AudioTrack? = track

    /** 再生停止。 */
    fun stop() {
        onFinishHook = null
        job?.cancel()
        job = null
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        track = null
        isPlaying = false
        progress = 0f
    }

    /**
     * PCM を順に再生する（将来の低遅延ストリーミング用）。
     * `synthesis()` は全体を返すため現状は未使用だが、C API の `render` に差し替える土台。
     */
    fun playSegments(format: Wav.Format, segments: List<ByteArray>) {
        stop()
        if (segments.isEmpty()) return
        isPlaying = true
        job =
            scope.launch {
                val audioTrack = Wav.newAudioTrack(format)
                track = audioTrack
                try {
                    withContext(Dispatchers.IO) {
                        audioTrack.play()
                        segments.forEach { audioTrack.write(it, 0, it.size) }
                    }
                    waitForDrain(audioTrack, format)
                } finally {
                    runCatching { audioTrack.stop() }
                    runCatching { audioTrack.release() }
                    track = null
                    isPlaying = false
                    onFinishHook?.invoke()
                    onFinishHook = null
                }
            }
    }
}
