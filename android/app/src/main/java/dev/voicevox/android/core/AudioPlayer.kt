package dev.voicevox.android.core

import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PCM（16bit）を [AudioTrack] で再生する。
 *
 * 2 通りの使い方がある:
 * - [play] : 完成した WAV を一括で流す（従来からある経路）。
 * - [startStream] / [enqueue] / [endStream] : 合成が終わったチャンクから順に流す。
 *   長文でも「押してから鳴るまで」が短くなる。
 *
 * キュー方式にしたのは、合成側（推論スレッド）と再生側（IO スレッド）を
 * 完全に分離するため。合成が遅れても音が途切れず、逆に再生が詰まっても合成は進む。
 */
class AudioPlayer(private val scope: CoroutineScope) {

    companion object {
        private const val TAG = "AudioPlayer"

        /** 合成側が詰まったときに待つ上限。超えたら「合成が止まった」とみなす。 */
        private const val ENQUEUE_TIMEOUT_MS = 30_000L
    }

    /** 再生位置 0.0〜1.0（[expectedBytes] が分かっているときのみ進む）。 */
    @Volatile
    var progress: Float = 0f
        private set

    @Volatile
    var isPlaying: Boolean = false
        private set

    private var job: Job? = null
    private var track: AudioTrack? = null

    /** 書き込み待ちの PCM チャンク。`null` は終端マーカー。 */
    private val queue = LinkedBlockingQueue<ByteArray?>()

    /** 全体のバイト数（進捗表示用）。ストリーミングでは合成前に分かることが多い。 */
    @Volatile
    private var expectedBytes: Int = 0

    /** 終了時に呼ぶフック。 */
    @Volatile
    private var onFinishHook: (() -> Unit)? = null

    /** 現在のセッション ID。[stop] 後に古いセッションのフックが走るのを防ぐ。 */
    @Volatile
    private var sessionId: Int = 0

    /** 再生終了時に呼ぶフック（進捗ポーリングの停止など）。 */
    fun play(wav: ByteArray, onFinished: () -> Unit = {}) {
        stop()
        val format = Wav.parseFormat(wav)
        if (format == null) {
            Log.e(TAG, "Cannot parse WAV")
            onFinished()
            return
        }
        val pcm = Wav.pcm(wav)
        startStream(format, expected = pcm.size, onFinished = onFinished)
        enqueue(pcm)
        endStream()
    }

    /**
     * ストリーミング再生を開始する。
     *
     * @param expected 全体のバイト数（分からなければ 0。進捗は進まない）
     */
    fun startStream(
        format: Wav.Format,
        expected: Int = 0,
        onFinished: () -> Unit = {},
    ) {
        stop()
        sessionId++
        val session = sessionId
        expectedBytes = expected
        onFinishHook = onFinished
        queue.clear()

        val audioTrack = Wav.newAudioTrack(format)
        track = audioTrack
        isPlaying = true
        progress = 0f

        job =
            scope.launch {
                var written = 0
                try {
                    withContext(Dispatchers.IO) {
                        audioTrack.play()
                        while (isActive) {
                            val chunk = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                            if (chunk == null) break // 終端
                            var offset = 0
                            while (offset < chunk.size && isActive) {
                                val count = audioTrack.write(chunk, offset, chunk.size - offset)
                                if (count <= 0) break
                                offset += count
                                written += count
                                if (expectedBytes > 0) {
                                    progress =
                                        (written.toFloat() / expectedBytes).coerceIn(0f, 1f)
                                }
                            }
                        }
                    }
                    // 書き込み完了後、バッファが吐き切られるまで待つ
                    waitForDrain(audioTrack, format)
                } catch (e: Exception) {
                    Log.w(TAG, "Playback aborted", e)
                } finally {
                    runCatching { audioTrack.stop() }
                    runCatching { audioTrack.release() }
                    // stop() でセッションが変わっていたら状態を触らない（上書き防止）
                    if (isActive && sessionId == session) {
                        track = null
                        isPlaying = false
                        progress = 0f
                        onFinishHook?.invoke()
                        onFinishHook = null
                    }
                }
            }
    }

    /**
     * PCM を再生キューへ積む。満杯なら少し待つ（合成側をブロックしてよい場面のみ）。
     *
     * @return 積めたら true。停止済みなら false。
     */
    fun enqueue(pcm: ByteArray): Boolean {
        if (!isPlaying) return false
        if (pcm.isEmpty()) return true
        return try {
            // キューが詰まっている＝再生が追いついていない。少しだけ待つ。
            var waited = 0L
            while (queue.size > 64 && waited < ENQUEUE_TIMEOUT_MS) {
                Thread.sleep(10)
                waited += 10
                if (!isPlaying) return false
            }
            queue.put(pcm)
            true
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    /** もう積まないことを伝える（再生は積まれた分を流し切ってから終わる）。 */
    fun endStream() {
        queue.offer(null)
    }

    /**
     * PCM をまとめて再生する（旧 API。互換のため残す）。
     */
    fun playSegments(format: Wav.Format, segments: List<ByteArray>) {
        if (segments.isEmpty()) return
        stop()
        startStream(format, expected = segments.sumOf { it.size })
        segments.forEach { enqueue(it) }
        endStream()
    }

    private suspend fun waitForDrain(audioTrack: AudioTrack, format: Wav.Format) {
        // AudioTrack には「残り再生時間」の API が無いので、バッファ分だけ待つ
        val bufferSeconds =
            (audioTrack.bufferSizeInFrames.toDouble() / format.sampleRate).coerceAtLeast(0.05)
        kotlinx.coroutines.delay((bufferSeconds * 1000).toLong() + 50)
    }

    /** 再生中のフォアグラウンド保証用（将来のサービス化で使う）。 */
    @Suppress("unused")
    fun currentTrack(): AudioTrack? = track

    /** 再生停止。 */
    fun stop() {
        sessionId++
        onFinishHook = null
        job?.cancel()
        job = null
        queue.clear()
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        track = null
        isPlaying = false
        progress = 0f
    }

    /** 再生中かどうか（合成ループの中断判定に使う）。 */
    fun isActive(): Boolean = isPlaying
}
