pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()

        // VOICEVOX CORE の Java API。
        // java_packages.zip を展開したディレクトリを指す（README の手順 ①）。
        maven {
            name = "voicevoxCoreLocal"
            url = uri(rootProject.layout.projectDirectory.dir("libs/m2"))
            metadataSources { artifact() } // .module が無いので POM だけで解決する
        }
    }
}

rootProject.name = "VoicevoxAndroid"
include(":app")
