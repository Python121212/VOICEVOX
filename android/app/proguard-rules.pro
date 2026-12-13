# VOICEVOX CORE (Java API) は JNI のメソッドシグネチャに依存しているので
# 難読化・最適化でシグネチャが変わると UnsatisfiedLinkError になる。
# 現状 release ビルドでは isMinifyEnabled = false のため未使用だが、
# 将来 minify を有効化する場合に備えてルールを用意しておく。
-keep class jp.hiroshiba.voicevoxcore.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
