package dev.voicevox.android.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * WAV（16bit PCM）の再生と、PCM の切り出しを担当する。
 *
 * VOICEVOX CORE の `synthesis()` は「44 バイトの WAV ヘッダ + 16bit PCM」を返すので、
 * ヘッダを解析して PCM 部分だけ [AudioTrack] に流す。
 *
 * WAV 構造（RIFF）:
 * ```
 *  0  "RIFF"  size  "WAVE"
 * 12  "fmt "  16  audioFormat(1=PCM) ch  sampleRate  byteRate  blockAlign  bitDepth
 * 36  "data"  dataSize  PCM...
 * ```
 * チャンクは順序・個数が可変なので、`fmt ` と `data` を走査して探す。
 */
object Wav {

    private const val TAG = "Wav"

    data class Format(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val dataSize: Int,
        val headerSize: Int,
    )

    private class Chunk(val id: String, val size: Int, val payloadOffset: Int)

    /** WAV ヘッダを解析する。解析できなければ null。 */
    fun parseFormat(wav: ByteArray): Format? {
        if (wav.size < 44) return null
        val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null

        var offset = 12
        var sampleRate = 0
        var channels = 0
        var bits = 0
        var dataSize = 0
        var dataOffset = -1

        while (offset + 8 <= wav.size) {
            val id = String(wav, offset, 4, Charsets.US_ASCII)
            val size = buf.getInt(offset + 4)
            val payload = offset + 8
            when (id) {
                "fmt " -> {
                    channels = buf.getShort(payload + 2).toInt().coerceAtLeast(1)
                    sampleRate = buf.getInt(payload + 4)
                    bits = buf.getShort(payload + 14).toInt()
                }
                "data" -> {
                    dataOffset = payload
                    dataSize = minOf(size, wav.size - payload).coerceAtLeast(0)
                }
            }
            // チャンクは偶数バイト境界にパディングされる
            offset = payload + size + (size and 1)
        }

        if (sampleRate <= 0 || channels <= 0 || bits != 16 || dataOffset < 0) {
            Log.w(TAG, "Unsupported WAV: rate=$sampleRate ch=$channels bits=$bits")
            return null
        }
        return Format(sampleRate, channels, bits, dataSize, dataOffset)
    }

    /** PCM（ヘッダ除く）を取り出す。 */
    fun pcm(wav: ByteArray): ByteArray {
        val format = parseFormat(wav) ?: return ByteArray(0)
        return wav.copyOfRange(format.headerSize, format.headerSize + format.dataSize)
    }

    /**
     * WAV のフォーマットに合わせて [AudioTrack] を作る。
     *
     * `AudioTrack.getMinBufferSize` の 2 倍を確保する（小さいと音が途切れる）。
     */
    fun newAudioTrack(format: Format): AudioTrack {
        val channelMask =
            if (format.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuffer =
            AudioTrack.getMinBufferSize(
                format.sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        val bufferSize = maxOf(minBuffer * 2, 16 * 1024)

        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(format.sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferSize)
            .build()
            .apply { setVolume(AudioTrack.getMaxVolume().coerceAtMost(1.0f)) }
    }

    /**
     * 16bit PCM 用の WAV ヘッダ（44 バイト）を組み立てる。
     *
     * ストリーミング合成では「先にヘッダだけ作って再生を始め、PCM を後から積む」ので、
     * 全体サイズが分からない状態でも正しいヘッダを用意できるようにしておく。
     * （再生時はヘッダを [pcm] で捨てるのでサイズが 0 でも問題ない）
     */
    fun header(sampleRate: Int, channels: Int, dataSize: Int): ByteArray {
        val bitsPerSample = 16
        val blockAlign = channels * bitsPerSample / 8
        val byteRate = sampleRate * blockAlign
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // fmt チャンクサイズ
        buf.putShort(1) // PCM
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign.toShort())
        buf.putShort(bitsPerSample.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        return buf.array()
    }

    /** 生成した WAV を他アプリへ共有するためのファイル名（クレジット表記を含める）。 */
    fun suggestedFileName(characterName: String, styleName: String): String =
        "voicevox_${characterName}_${styleName}.wav"

    /** 分割再生用に PCM を等分する（低遅延ストリーミングの土台）。 */
    fun split(pcm: ByteArray, segmentBytes: Int): List<ByteArray> {
        if (segmentBytes <= 0 || pcm.isEmpty()) return listOf(pcm)
        val out = ArrayList<ByteArray>()
        var offset = 0
        while (offset < pcm.size) {
            val end = minOf(offset + segmentBytes, pcm.size)
            out += pcm.copyOfRange(offset, end)
            offset = end
        }
        return out
    }

    /** PCM の実時間（秒）。UI の残り時間表示に使う。 */
    fun durationSeconds(format: Format): Double {
        if (format.sampleRate <= 0 || format.channels <= 0) return 0.0
        return format.dataSize.toDouble() / (format.sampleRate * format.channels * 2)
    }

    /** WAV を 1 本のバイト列に束ねる（複数セグメントを連結する場合用）。 */
    fun concatPcm(segments: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        segments.forEach { out.write(it) }
        return out.toByteArray()
    }

}
