package dev.voicevox.android

import android.app.Application
import dev.voicevox.android.core.VoicevoxEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * アプリ全体の初期化。
 *
 * ONNX Runtime のロードには数百ミリ秒〜数秒かかるため、
 * Activity の描画を待たせないようここで先に走らせる（結果は使わない）。
 */
class VoicevoxApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // warmUp は専用スレッド上で動くので、ここでメインスレッドをブロックしない
        val engine = VoicevoxEngine.get(this)
        if (engine.isRuntimeAvailable()) {
            appScope.launch { runCatching { engine.warmUp() } }
        }
    }
}
