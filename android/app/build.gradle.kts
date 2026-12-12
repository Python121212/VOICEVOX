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
        // 実機配布は arm64 のみで十分。エミュレータで試すときは x86_64 も追加する。
        ndk {
            abiFilters += listOf("arm64-v8a")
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

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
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

    // VOICEVOX CORE（Java API）。AAR は installVoicevoxAar で配置する。
    implementation(files("libs/voicevoxcore-android-$voicevoxCoreVersion.aar"))
    // AAR が実行時に使うライブラリ。推移解決に頼らず明示しておく。
    implementation(libs.gson)
    implementation(libs.jakarta.annotation)
    implementation(libs.jakarta.validation)
}
