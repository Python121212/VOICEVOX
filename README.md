# VOICEVOX Android

VOICEVOX CORE を Android 端末内で直接動かす、オンデバイス日本語音声合成アプリのプロジェクトです。
サーバーは不要で、テキスト入力 → 合成 → 再生までが完全にオフラインで完結します。

- Kotlin / Jetpack Compose（Material 3）
- VOICEVOX CORE 0.17.1（Java API / AAR）
- 音声モデル（VVM）は初回起動時に選択ダウンロード
- アクセント句の編集・話速/音高/抑揚/音量の調整・WAV 書き出しに対応

詳しい設計・つまずきどころ・ライセンスは [`android/README.md`](android/README.md) を参照してください。

## APK を入手する（いちばん簡単）

GitHub Actions が本物の APK をビルドします。手元に Android SDK は不要です。

```bash
# 最新の成功ビルドから APK を dist/ に取得
./scripts/fetch_apk.sh

# 検証済みの実行（debug + release の 2 本、約 47MB）
./scripts/fetch_apk.sh --run 49048066322

# 実行一覧 / 実行 ID 指定 / タグの Release から
./scripts/fetch_apk.sh --list
./scripts/fetch_apk.sh --run <RUN_ID>
./scripts/fetch_apk.sh --release v0.1.0
```

ブラウザからは `gh run view --web`（またはリポジトリの Actions タブ）→ Artifacts で取得できます。
`v*` タグを push すると GitHub Release にも APK が添付されます。

## クイックスタート（ローカルビルド）

```bash
cd android

# 1) VOICEVOX CORE の AAR を取得
VERSION=0.17.1
curl -sSfL -o /tmp/java_packages.zip \
  https://github.com/VOICEVOX/voicevox_core/releases/download/${VERSION}/java_packages.zip
unzip -o /tmp/java_packages.zip -d libs/m2
./gradlew :app:installVoicevoxAar

# 2) VOICEVOX ONNX Runtime（Android arm64）を jniLibs へ
curl -sSfL -o /tmp/ort.tgz \
  https://github.com/VOICEVOX/onnxruntime-builder/releases/download/voicevox_onnxruntime-1.23.2/voicevox_onnxruntime-android-arm64-1.23.2.tgz
mkdir -p /tmp/ort && tar xzf /tmp/ort.tgz -C /tmp/ort
mkdir -p app/src/main/jniLibs/arm64-v8a
find /tmp/ort -name 'libvoicevox_onnxruntime.so' \
  -exec cp {} app/src/main/jniLibs/arm64-v8a/ \;

# 3) ビルド
chmod +x gradlew
./gradlew :app:assembleDebug
```

Open JTalk の辞書は初回起動時に自動で取得します（`app/src/main/assets/dict/` に
`open_jtalk_dic_utf_8-1.11.tar.gz` を置いておけばオフラインでも初回起動できます）。

## 動作環境

| 項目 | 要件 |
| :- | :- |
| Android | 8.0（API 26）以上 |
| ABI | arm64-v8a（エミュレータは x86_64 も可） |
| JDK | 17 |
| Android SDK | compileSdk 35 |
| 空き容量 | 辞書 約 26MB + モデル 1 体 約 60MB |

## ライセンス

- アプリのコード: このリポジトリのライセンスに従います
- VOICEVOX CORE: MIT / Open JTalk: 修正 BSD / ONNX Runtime: MIT
- **音声モデル（VVM）はキャラクターごとに利用規約があります。**
  生成した音声を公開する場合は「VOICEVOX:キャラクター名」のクレジット表記が必要です。
  詳細: https://github.com/VOICEVOX/voicevox_vvm/blob/main/README.md

本プロジェクトは VOICEVOX 非公式のサードパーティ実装です。
