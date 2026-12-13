# VOICEVOX Android

VOICEVOX CORE を Android 端末内で直接動かす、オンデバイス日本語音声合成アプリのプロジェクトです。
サーバーは不要で、テキスト入力 → 合成 → 再生までが完全にオフラインで完結します。

- Kotlin / Jetpack Compose（Material 3）
- VOICEVOX CORE 0.17.1（Java API / AAR）
- 音声モデル（VVM）は初回起動時に選択ダウンロード
- アクセント句の編集（高さ / ピッチ / 長さの 3 モード）
- 話速/音高/抑揚/音量/無音/サンプリングレートの調整
- WAV はファイル名テンプレートと保存先（フォルダ / Music / アプリ内）を指定して保存
- ストリーミング合成で「押してから鳴るまで」を短縮

詳しい設計・つまずきどころ・ライセンスは [`android/README.md`](android/README.md) を参照してください。

## APK を入手する（いちばん簡単）

GitHub Actions が本物の APK をビルドします。手元に Android SDK は不要です。

**配布用のリリース署名済み APK は GitHub Releases に置いてあります。**

- https://github.com/Python121212/VOICEVOX/releases/latest
  （`voicevox-android-<version>-release.apk`。debug 鍵ではなくリリース鍵で署名）
- 最新: **v0.2.0** — イントネーションの詳細編集（ピッチ/長さ）、WAV の保存先・ファイル名設定、ストリーミング合成による高速化

```bash
# リリースから APK を取得（いちばん手軽）
./scripts/fetch_apk.sh --release v0.2.0

# 最新の成功ビルド（artifact）から APK を dist/ に取得
./scripts/fetch_apk.sh

# 実行一覧
./scripts/fetch_apk.sh --list
```

ブラウザからも取得できます: [Releases](https://github.com/Python121212/VOICEVOX/releases) /
`gh run view --web`（Actions タブ → Artifacts）。

APK はすべて **リリース鍵で署名**されています（詳細は
[`android/README.md`](android/README.md#署名について)）。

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
