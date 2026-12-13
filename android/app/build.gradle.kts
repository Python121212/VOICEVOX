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
        versionCode = 1
        versionName = "0.1.0"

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
     * CI では debug のキーストアで署名する（`assembleRelease` の成果物 = インストール可能な APK）。
     * 配布用に自分のキーを使う場合は、リポジトリ直下に置いた `release.keystore` と
     * `keystore.properties` を用意するか、環境変数
     * `VOICEVOX_KEYSTORE_PATH` / `VOICEVOX_KEYSTORE_PASSWORD` /
     * `VOICEVOX_KEY_ALIAS` / `VOICEVOX_KEY_PASSWORD` を設定する。
     *
     * keystore.properties の例:
     *   storeFile=release.keystore
     *   storePassword=****
     *   keyAlias=voicevox
     *   keyPassword=****
     */
    signingConfigs {
        create("releaseFromProps") {
            val propsFile = rootProject.file("keystore.properties")
            val props = Properties()
            if (propsFile.isFile) {
                propsFile.inputStream().use { props.load(it) }
            }
            // CI で Secrets 未設定の場合、環境変数は「空文字」で渡ってくる。
            // 空文字をパスとして解決すると IllegalArgumentException になるので弾く。
            fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

            val propsStorePath = props.getProperty("storeFile")?.takeIf { it.isNotBlank() }
            val storePath =
                env("VOICEVOX_KEYSTORE_PATH")
                    ?: propsStorePath?.let { rootProject.file(it).absolutePath }
            // 存在しないパスを設定するとビルドが失敗するので、実在するときだけ使う
            if (storePath != null && file(storePath).isFile) {
                storeFile = file(storePath)
                storePassword =
                    env("VOICEVOX_KEYSTORE_PASSWORD") ?: props.getProperty("storePassword")
                keyAlias = env("VOICEVOX_KEY_ALIAS") ?: props.getProperty("keyAlias")
                keyPassword =
                    env("VOICEVOX_KEY_PASSWORD") ?: props.getProperty("keyPassword")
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
            // 自前のキーが用意されていればそれで、無ければ debug 鍵で署名する（CI 既定）
            signingConfig =
                if (signingConfigs.getByName("releaseFromProps").storeFile != null) {
                    signingConfigs.getByName("releaseFromProps")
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

    // VOICEVOX CORE（Java API）。AAR は prepare_device_libs.sh / installVoicevoxAar で配置する。
    // 無い場合は build.gradle.kts 末尾の警告どおり失敗する（無言で落ちるのを避ける）。
    implementation(files("libs/voicevoxcore-android-$voicevoxCoreVersion.aar"))
    // AAR が実行時に使うライブラリ。推移解決に頼らず明示しておく。
    implementation(libs.gson)
    implementation(libs.jakarta.annotation)
    implementation(libs.jakarta.validation)
}
