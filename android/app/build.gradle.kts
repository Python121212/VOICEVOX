import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/**
 * `java_packages.zip` を展開した `libs/m2` から、Android 用 AAR を `app/libs` にコピーする。
 *
 *   ./gradlew :app:installVoicevoxAar
 *
 * java_packages.zip の中身は Maven リポジトリのツリーなので Gradle の依存解決にも使えるが、
 * `metadataSources { artifact() }` では POM の推移依存が解決されない環境があるため、
 * AAR はファイル依存として明示的に持つ方が事故が少ない。
 */
val voicevoxCoreVersion = libs.versions.voicevoxCore.get()

val installVoicevoxAar by tasks.registering(Copy::class) {
    description = "VOICEVOX CORE の Android AAR を libs/m2 から app/libs へコピーする"
    group = "voicevox"

    val sourceDir =
        rootProject.layout.projectDirectory.dir(
            "libs/m2/jp/hiroshiba/voicevoxcore/voicevoxcore-android/$voicevoxCoreVersion",
        )

    from(sourceDir) {
        include("*.aar")
        include("*.pom")
    }
    into(layout.projectDirectory.dir("libs"))

    doFirst {
        val aar = sourceDir.file("voicevoxcore-android-$voicevoxCoreVersion.aar").asFile
        if (!aar.isFile) {
            throw GradleException(
                """
                VOICEVOX CORE の AAR が見つかりません: ${aar.absolutePath}

                次の手順で取得してください（android/README.md 参照）:
                  curl -sSfL -o /tmp/java_packages.zip \
                    https://github.com/VOICEVOX/voicevox_core/releases/download/$voicevoxCoreVersion/java_packages.zip
                  unzip -o /tmp/java_packages.zip -d libs/m2
                  ./gradlew :app:installVoicevoxAar
                """.trimIndent(),
            )
        }
    }
}

android {
    namespace = "dev.voicevox.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.voicevox.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.2.1"

        // VOICEVOX CORE は arm64-v8a と x86_64 のバイナリを配布している。
        // 既定は実機向けの arm64 のみ。エミュレータ検証時は -PvoicevoxAbis=arm64-v8a,x86_64 を渡す。
        val voicevoxAbis =
            (providers.gradleProperty("voicevoxAbis").orNull ?: "arm64-v8a")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        require(voicevoxAbis.isNotEmpty()) { "-PvoicevoxAbis が空です" }
        ndk {
            abiFilters += voicevoxAbis
        }
    }

    /**
     * リリース用署名。
     *
     * 既定はリポジトリ同梱の CI 用リリース鍵（`android/ci-signing/`）で署名する。
     * これがある限り、どの環境（GitHub Actions / 手元）でも同じ鍵で署名され、
     * 上書きインストールできる release APK が作れる。
     * CI 用鍵は公開リポジトリに含まれるため「配布用の本鍵」ではない点に注意
     * （気軽な sideload 用の身元として使う）。
     *
     * 自前の鍵に差し替える場合は次の優先順位で解決する:
     *   1. 環境変数 VOICEVOX_KEYSTORE_PATH / _PASSWORD / _KEY_ALIAS / _KEY_PASSWORD
     *   2. keystore.properties（リポジトリ直下・.gitignore 済み）の storeFile など
     *   3. android/ci-signing/ci-release.p12（同梱の CI 用鍵）
     * どれも無ければ debug 鍵で署名する。
     *
     * keystore.properties の例:
     *   storeFile=release.keystore
     *   storePassword=****
     *   keyAlias=voicevox
     *   keyPassword=****
     */
    signingConfigs {
        create("release") {
            val propsFile = rootProject.file("keystore.properties")
            val props = Properties()
            if (propsFile.isFile) {
                propsFile.inputStream().use { props.load(it) }
            }
            // CI で Secrets 未設定の場合、環境変数は「空文字」で渡ってくる。
            // 空文字をパスとして解決すると IllegalArgumentException になるので弾く。
            fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

            val bundledKeystore = rootProject.file("ci-signing/ci-release.p12")
            val propsStorePath = props.getProperty("storeFile")?.takeIf { it.isNotBlank() }
            val storePath =
                env("VOICEVOX_KEYSTORE_PATH")
                    ?: propsStorePath?.let { rootProject.file(it).absolutePath }
                    ?: bundledKeystore.takeIf { it.isFile }?.absolutePath

            // 存在しないパスを設定するとビルドが失敗するので、実在するときだけ使う
            if (storePath != null && file(storePath).isFile) {
                storeFile = file(storePath)
                // PKCS#12 同梱鍵はパスワード等も既定値を持たせておく
                storeType = if (storePath.endsWith(".p12", ignoreCase = true)) "PKCS12" else "JKS"
                val isBundled = propsStorePath == null && env("VOICEVOX_KEYSTORE_PATH") == null
                storePassword =
                    env("VOICEVOX_KEYSTORE_PASSWORD")
                        ?: props.getProperty("storePassword")
                        ?: if (isBundled) "voicevox-ci-release" else null
                keyAlias =
                    env("VOICEVOX_KEY_ALIAS")
                        ?: props.getProperty("keyAlias")
                        ?: if (isBundled) "voicevox" else null
                keyPassword =
                    env("VOICEVOX_KEY_PASSWORD")
                        ?: props.getProperty("keyPassword")
                        ?: if (isBundled) "voicevox-ci-release" else null
            }
        }
    }

    buildTypes {
        release {
            // JNI のクラス名・メソッド名が難読化されると UnsatisfiedLinkError になるため無効化
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 署名鍵が解決できていれば release 鍵、無ければ debug 鍵
            signingConfig =
                if (signingConfigs.getByName("release").storeFile != null) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    // jniLibs は app/src/main/jniLibs を既定で参照する（ONNX Runtime を置く場所）
    packaging {
        // AAR / 依存が持ち込む重複メタデータを除外（Gradle 8 系の既定値と揃える）
        resources {
            pickFirsts +=
                listOf(
                    "/META-INF/AL2.0",
                    "/META-INF/LGPL2.1",
                )
        }
    }
}

/**
 * 出力 APK のファイル名を `voicevox-android-<versionName>-<buildType>.apk` にする。
 * （AGP 8 系では applicationVariants ではなく androidComponents を使う）
 */
androidComponents {
    onVariants { variant ->
        // AGP 8 の Variant には versionName が無いので defaultConfig から取る
        val versionName = variant.outputs.firstNotNullOfOrNull { it.versionName.orNull } ?: "0.0.0"
        variant.outputs.forEach { output ->
            // outputFileName は内部実装クラスのプロパティなので、名前解決はここで行う
            (output as com.android.build.api.variant.impl.VariantOutputImpl).outputFileName.set(
                "voicevox-android-$versionName-${variant.buildType}.apk",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // collectAsStateWithLifecycle は lifecycle-runtime-compose に含まれる
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    // Open JTalk 辞書（tar.gz）の展開に使用
    implementation(libs.commons.compress)
    // WAV を SAF のフォルダへ書き出すのに使用
    implementation(libs.androidx.documentfile)

    // VOICEVOX CORE（Java API）。AAR は prepare_device_libs.sh / installVoicevoxAar で配置する。
    // 無い場合は build.gradle.kts 末尾の警告どおり失敗する（無言で落ちるのを避ける）。
    implementation(files("libs/voicevoxcore-android-$voicevoxCoreVersion.aar"))
    // AAR が実行時に使うライブラリ。推移解決に頼らず明示しておく。
    implementation(libs.gson)
    implementation(libs.jakarta.annotation)
    implementation(libs.jakarta.validation)
}
