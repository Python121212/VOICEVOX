# VOICEVOX Android — オンデバイス音声合成アプリ

VOICEVOX CORE を Android 上で直接呼び出す、完全オフラインの音声合成アプリです。
サーバー不要。テキストを入力するだけで端末内で合成が完結します。

```
┌──────────────────────────────────────────────┐
│  Jetpack Compose UI                          │
│  ├ 話者選択（キャラクター / スタイル）        │
│  ├ テキスト入力                               │
│  ├ アクセント句エディタ（高さ / ピッチ / 長さ） │
│  └ 話速 / 音高 / 抑揚 / 音量 / 無音 / 24-48kHz │
├──────────────────────────────────────────────┤
│  VoicevoxEngine (singleton, 専用スレッド)      │
│  ├ Onnxruntime  (libvoicevox_onnxruntime.so)  │
│  ├ OpenJtalk    (open_jtalk_dic_utf_8-1.11)   │
│  └ Synthesizer  (jp.hiroshiba.voicevoxcore)   │
├──────────────────────────────────────────────┤
│  AudioTrack (PCM 16bit) ─ キュー再生 / WAV 保存 │
│  WavExporter (SAF フォルダ / Music / アプリ内)   │
├──────────────────────────────────────────────┤
│  ModelRepository                             │
│  └ 初回起動時に VVM を選択ダウンロード         │
└──────────────────────────────────────────────┘
```

## なぜこの構成なのか

VOICEVOX は 3 層構造で、Android に必要なのは一番下のコアだけです。

| 層 | リポジトリ | Android |
| :- | :- | :- |
| エディタ | `VOICEVOX/voicevox` (Electron) | ✗ UI は作り直し |
| ENGINE | `VOICEVOX/voicevox_engine` (Python + FastAPI) | △ Termux / Chaquopy は非現実的 |
| **CORE** | `VOICEVOX/voicevox_core` (Rust + ONNX Runtime) | **◎ 公式が Android 向けバイナリと AAR を配布** |

`voicevox_core` のリリースには `java_packages.zip`（`jp.hiroshiba.voicevoxcore` の AAR）と
`voicevox_core-android-{arm64,x86_64}-<ver>.zip`（C API）が含まれています。
**自前でビルドしたコアは公式配布の VVM を読めない**という既知の罠があるため、必ず公式バイナリを使います。

---

## 1. 準備（手元の PC で 1 回だけ）

このリポジトリはバイナリを同梱していません（サイズが大きいため）。以下を取得して配置します。

```bash
cd android

# ① Java API の AAR（Desktop 用 + Android 用の Maven リポジトリ一式）
VERSION=0.17.1
curl -sSfL -o /tmp/java_packages.zip \
  https://github.com/VOICEVOX/voicevox_core/releases/download/${VERSION}/java_packages.zip
unzip -o /tmp/java_packages.zip -d libs/m2
./gradlew :app:installVoicevoxAar        # libs/m2 から app/libs へ AAR をコピー

# ② VOICEVOX ONNX Runtime（Android / arm64）
curl -sSfL -o /tmp/ort.tgz \
  https://github.com/VOICEVOX/onnxruntime-builder/releases/download/voicevox_onnxruntime-1.23.2/voicevox_onnxruntime-android-arm64-1.23.2.tgz
mkdir -p /tmp/ort && tar xzf /tmp/ort.tgz -C /tmp/ort
find /tmp/ort -name '*.so'        # → libvoicevox_onnxruntime.so を app/src/main/jniLibs/arm64-v8a/ へ
```

`libs/m2` の中身はこうなっています（`java_packages.zip` は `~/.m2/repository` 相当のツリー）。

```
libs/m2/jp/hiroshiba/voicevoxcore/
├── voicevoxcore/<ver>/voicevoxcore-<ver>.jar          … JVM 用（jniLibs なし）
└── voicevoxcore-android/<ver>/voicevoxcore-android-<ver>.aar … Android 用（jniLibs あり）
```

**注意**: `voicevoxcore-android` の AAR を使うこと。`voicevoxcore`（JVM 用）は Android では動きません。

## 2. GitHub Actions で APK を作る（推奨・手元に SDK 不要）

`.github/workflows/apk.yml` が、VOICEVOX CORE の AAR と ONNX Runtime を取得して
**本物の APK** をビルドします。手元に Android SDK が無くても APK が得られます。
ビルド成功時は APK 内に `libvoicevox_core_java_api.so` と `libvoicevox_onnxruntime.so` が
入っていることも自動検証しています。

| いつ | 何が作られるか | どこに置かれるか |
| :- | :- | :- |
| ブランチへの push / PR | `assembleRelease`（**リリース署名**） | Actions の artifact `voicevox-apk-<sha>-arm64-v8a` |
| 手動実行（Actions → Build APK → Run workflow） | `assembleRelease`（**リリース署名**） | artifact（ABI も指定可） |
| `v*` タグを push | `assembleRelease`（**リリース署名**） | artifact **＋ GitHub Release に APK 添付** |

### リリース（配布用）

タグを push すると Release が作られ、APK が添付されます。**署名は CI のリリース鍵**です。

```bash
git tag v0.1.0 && git push origin v0.1.0
# → https://github.com/Python121212/VOICEVOX/releases/tag/v0.1.0
```

公開済み: `voicevox-android-0.1.0-release.apk`（36.4MB）+ `signature.txt`（apksigner の検証結果）

### 取得方法（gh CLI）

```bash
# 最新の成功したビルドの APK を dist/ に取ってくる
./scripts/fetch_apk.sh

# このリポジトリでの検証済み実行（debug + release の 2 本）
./scripts/fetch_apk.sh --run 49048066322

# 実行 ID を指定 / 一覧 / タグの Release から
./scripts/fetch_apk.sh --run 49046072942
./scripts/fetch_apk.sh --list
./scripts/fetch_apk.sh --release v0.1.0

# gh を使わない場合（ブラウザ）
gh run view --web        # Actions の実行ページ → Artifacts からダウンロード
```

> 初回ビルドは AAR（約 30MB）と ONNX Runtime（約 20MB）のダウンロードを含めて **5〜8 分**、
> 2 回目以降はキャッシュにより短縮されます。
> 検証済みの実行: debug + release を含む artifact が **47MB**（APK 2 本）でした。

### 署名について

`assembleRelease` は **リポジトリ同梱のリリース鍵** `android/ci-signing/ci-release.p12`
で署名されます（debug 鍵ではありません）。CI でもビルド後に `apksigner verify` で
`CN=VOICEVOX Android Release` になっていることを検証しており、違えば失敗します。

```
証明書: C=JP, O=VOICEVOX Android, CN=VOICEVOX Android Release
SHA-256: 15a486369bac3b84eed946873ae01231b7be6f90aa35e6860aba5fa6441c7173
方式: APK Signature Scheme v2 / RSA 2048
```

- 鍵の詳細・扱い上の注意は [`ci-signing/README.md`](ci-signing/README.md)。
- **公開リポジトリなのでこの鍵は誰でも使えます**。気軽な sideload 用の身元としては十分ですが、
  Play 配布など本番用の秘密鍵にはしないでください。
- 本番鍵に差し替える場合は、次の優先順位で解決されます
  （`app/build.gradle.kts` の `signingConfigs`）。
  1. 環境変数 `VOICEVOX_KEYSTORE_PATH` / `VOICEVOX_KEYSTORE_PASSWORD` /
     `VOICEVOX_KEY_ALIAS` / `VOICEVOX_KEY_PASSWORD`
  2. `android/keystore.properties`（`.gitignore` 済み）
  3. 同梱の `ci-signing/ci-release.p12`
  4. どれも無ければ debug 鍵

ローカルで署名付き release を作る場合は `android/keystore.properties` を置きます
（`.gitignore` 済み）。

```properties
storeFile=release.keystore
storePassword=****
keyAlias=voicevox
keyPassword=****
```

### ABI（arm64 / x86_64）

既定は実機向けの `arm64-v8a` のみです。エミュレータも試す場合は手動実行で
`abis` に `arm64-v8a,x86_64` を指定するか、ローカルでは次のようにします。

```bash
./scripts/prepare_device_libs.sh --abi arm64-v8a,x86_64
cd android && ./gradlew :app:assembleDebug -PvoicevoxAbis=arm64-v8a,x86_64
```

## 3. ローカルでビルドする場合

`assembleRelease` がリリース署名（同梱鍵）で APK を作ります。`assembleDebug` は debug 署名です。


```bash
cd android
./gradlew :app:assembleDebug          # APK 生成
./gradlew :app:installDebug           # 実機 / エミュレータへ
```

エミュレータ（x86_64）で試す場合は、ONNX Runtime も `x86_64` 版を
`app/src/main/jniLibs/x86_64/` に置き、`app/build.gradle.kts` の `abiFilters` に
`"x86_64"` を追加してください（実機配布は arm64 のみで十分です）。

```kotlin
// app/build.gradle.kts
ndk { abiFilters += listOf("arm64-v8a", "x86_64") } // エミュレータ用に追加
```

### Gradle wrapper について

`gradle/wrapper/` に wrapper 一式（`gradle-wrapper.jar` / `gradlew` / `gradlew.bat`）を
含めていますが、実行権限はクローン環境によって落ちることがあります。その場合:

```bash
chmod +x gradlew
# もしくは手元の Gradle で再生成（推奨: Gradle 8.11 以上）
gradle wrapper --gradle-version 8.11.1
```

## 4. 初回起動

アプリは VVM（音声モデル）を持っていないため、起動時に **モデル選択画面** が開きます。

1. 一覧から好きなキャラクターをタップ（1 体 約 58〜67 MB）
2. ダウンロード完了後、自動で読み込まれて話者一覧に現れます
3. テキストを入力して「再生」

ダウンロード先は `filesDir/models/`、選択状態は `SharedPreferences` に保存されます。
モデルは後から追加・削除できます（ストレージ節約のため 1〜2 体が現実的）。

---

## 実装のポイント（つまずきどころ）

### assets は「実ファイルパス」ではない

`/android_asset/...` は ZIP 内の仮想パスなので、`VoiceModelFile` も `OpenJtalk` も開けません。
**起動時に `filesDir` へコピー**する必要があります。VVM は数十 MB あるため、
コピーは初回のみ・ストリーミングで行い、進捗を UI に出しています
（`ModelRepository` / `AssetInstaller` 参照）。

実際に起きるエラー:

```
jp.hiroshiba.voicevoxcore.exceptions.OpenZipFileException:
  `/android_asset/model/5.vvm`の読み込みに失敗しました: ZIPファイルとして開くことができませんでした
```

### ONNX Runtime のファイル名を間違えると落ちる

`Onnxruntime.loadOnce().perform()` は既定で `voicevox_onnxruntime` という**モジュール名**を
`dlopen` します。したがって jniLibs に置くファイル名は次のどちらかに揃える必要があります。

- `libvoicevox_onnxruntime.so`（推奨。`lib` 接頭辞 + `System.loadLibrary` 解決）
- または `Onnxruntime.loadOnce().filename("libvoicevox_onnxruntime.so")` と明示指定

`libonnxruntime.so`（Google 配布の `com.microsoft.onnxruntime:onnxruntime-android`）でも
1.17 以降なら動きますが、VOICEVOX 版（1.23.2）の方が推奨です。**バージョンを混在させない**こと。

### ストリーミング合成は Java API では未実装

0.17.x で `streamingSynthesis` が入りましたが、これは Python API のみ。
Java / C API では `synthesis()` が WAV 全体を返します。

低遅延にしたい場合は **C API の `voicevox_synthesizer_create_audio_feature` と
`voicevox_synthesizer_render` を JNI で直接叩き**、`AudioTrack` に小分けで書き込みます
（`render` は 16bit PCM を返すので、WAV ヘッダ処理すら不要）。
本アプリはまず `synthesis()` で確実に動かし、`VoicevoxEngine.synthesizeStreaming()` に
拡張ポイントを用意しています。

### 16 KB ページサイズ（Google Play 要件）

Android 15 以降、ネイティブライブラリは 16 KB アラインメントが必須です。
**VOICEVOX CORE 0.16.4 以降**と **VOICEVOX ONNX Runtime 1.23.2** の組み合わせなら満たします。
古いバージョンを使うと Play 審査で落ちます。

### APK サイズ

VVM を全員分同梱すると数百 MB になります。本アプリは「初回 DL + 選択制」にしてあります。
`android:extractNativeLibs="false"` と `abiFilters` の限定も忘れずに。

---

## ライセンスとクレジット（重要）

- **VOICEVOX CORE**: MIT
- **Open JTalk**: 修正 BSD（辞書は `r9y9/open_jtalk` の `open_jtalk_dic_utf_8-1.11.tar.gz`）
- **ONNX Runtime**: MIT
- **音声モデル（VVM）**: **キャラクターごとに利用規約が異なります**

生成した音声を公開する場合、原則として **「VOICEVOX:キャラクター名」** のクレジット表記が必要です。
企業利用に事前確認が必要なキャラクター（青山龍星・もち子さん・後鬼・No.7 など）もあるため、
アプリ内にクレジット画面（`CreditsScreen`）と、
ダウンロード時に規約を表示する導線を必ず入れてください。

利用規約の原文: https://github.com/VOICEVOX/voicevox_vvm/blob/main/README.md

本アプリは VOICEVOX 非公式のサードパーティ実装です。アプリ名に「VOICEVOX」を単独で使うと
公式と誤認されるため、`〜 for VOICEVOX` のような表記を推奨します。

---

## ディレクトリ構成

```
android/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/libs.versions.toml        # 依存バージョン集約
├── gradlew, gradlew.bat, gradle/wrapper/
└── app/
    ├── build.gradle.kts
    ├── libs/                        # ← installVoicevoxAar が AAR を置く（git 管理外）
    └── src/main/
        ├── AndroidManifest.xml
        ├── jniLibs/arm64-v8a/       # ← libvoicevox_onnxruntime.so を置く（git 管理外）
        ├── res/
        └── java/dev/voicevox/android/
            ├── MainActivity.kt
            ├── VoicevoxApplication.kt
            ├── core/
            │   ├── VoicevoxEngine.kt      # Synthesizer のライフサイクルと合成
            │   ├── AudioPlayer.kt         # AudioTrack 再生 + WAV 書き出し
            │   ├── ModelRepository.kt     # VVM の DL / 一覧 / 削除
            │   └── CharacterStyle.kt      # 話者 + スタイルの UI モデル
            └── ui/
                ├── EditorScreen.kt
                ├── AccentEditor.kt
                ├── ModelDownloadScreen.kt
                ├── CreditsScreen.kt
                └── theme/
```

## 実機でハマりやすい点（チェックリスト）

1. `./gradlew :app:installVoicevoxAar` を忘れて **AAR が無い** → `installVoicevoxAar` が親切に止まります
2. `libvoicevox_onnxruntime.so` の **jniLibs への配置忘れ** → 起動直後に `RuntimeException: Failed to load ...`
3. 辞書が展開されていない → 「Open JTalk の辞書が見つかりません」と表示（`dictDir` のパスを確認）
4. VVM を `assets` に置いた → 読めません。`filesDir/models/` へコピーするか、アプリ内の
   「VVM ファイルを読み込む」から取り込んでください
5. 実機が arm64 以外（古い x86 端末・一部エミュレータ）→ `abiFilters` と ONNX Runtime の
   アーキテクチャを揃える必要があります
6. release ビルドで `UnsatisfiedLinkError` → `isMinifyEnabled = true` にしていませんか。
   `proguard-rules.pro` の `-keep class jp.hiroshiba.voicevoxcore.**` が効いていても、
   JNI 側のシグネチャが変わる最適化は避けてください

## 既知の制限

- 合成は実質 CPU。`accelerationMode(AUTO)` を指定しているので GPU/NNAPI があれば使われるが、
  Android 向け配布バイナリは CPU 推論が基本。ミドルレンジ端末で 1 文 1〜2 秒程度。
- ストリーミング合成は VVM の形式（vvm_format_version 2 以降）に依存する。
  古い VVM では `createAudioFeature` が失敗する可能性があるため、失敗時は
  通常の `synthesis` にフォールバックする実装にしている（エラー時は再生ボタンからやり直せる）。
- ピッチ・音素長の手動編集は「合成のたびに効く」が、テキストを変えると解析し直しになり
  編集内容は失われる（VOICEVOX エディタと同じ挙動）。
- 歌唱音声合成（ソング）は未実装。`s0.vvm` + `createSingFrameAudioQuery` で拡張可能。
- ユーザー辞書（`UserDict`）は未実装。読みが意図と違う場合はアクセント句エディタで調整してください。
- バックグラウンド再生・通知は未実装（フォアグラウンドサービス化は今後の課題）。
