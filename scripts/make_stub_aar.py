#!/usr/bin/env python3
"""VOICEVOX CORE（Java API）の「コンパイル検証用スタブ」AAR を作る。

本物の AAR は GitHub Releases の java_packages.zip に入っているが、約 30MB あり
CI で毎回ダウンロードするのは重い。Kotlin 側のコンパイルが通るかだけを確かめたい
場合は、Java API と同じ FQCN / シグネチャを持つ空実装で十分。

使い方:
    python3 scripts/make_stub_aar.py --out android/app/libs

生成物:
    <out>/voicevoxcore-android-0.17.1.aar  … classes.jar（スタブ）+ AndroidManifest.xml
    <out>/voicevoxcore-android-0.17.1.pom

注意: このスタブは実行時に JNI を呼べないので、**実機では動かない**。
      配布用ビルドでは必ず本物の AAR に差し替えること。
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

VERSION = "0.17.1"
MANIFEST = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="jp.hiroshiba.voicevoxcore">
    <uses-sdk android:minSdkVersion="26" />
</manifest>
"""

POM = f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>jp.hiroshiba.voicevoxcore</groupId>
  <artifactId>voicevoxcore-android</artifactId>
  <version>{VERSION}</version>
  <packaging>aar</packaging>
  <description>CI 用スタブ（実体は空実装）</description>
</project>
"""

SOURCES: dict[str, str] = {
    "AudioQuery.java": """
package jp.hiroshiba.voicevoxcore;
import java.util.List;
public final class AudioQuery {
  public List<AccentPhrase> accentPhrases;
  public double speedScale, pitchScale, intonationScale, volumeScale;
  public double prePhonemeLength, postPhonemeLength;
  public int outputSamplingRate;
  public boolean outputStereo;
  public String kana;
  public AudioQuery() {}
  public void validate() {}
  public static AudioQuery fromAccentPhrases(List<AccentPhrase> p) { return null; }
}
""",
    "AccentPhrase.java": """
package jp.hiroshiba.voicevoxcore;
import java.util.List;
public final class AccentPhrase {
  public List<Mora> moras;
  public int accent;
  public Mora pauseMora;
  public boolean isInterrogative;
  public AccentPhrase() {}
  public void validate() {}
}
""",
    "Mora.java": """
package jp.hiroshiba.voicevoxcore;
public final class Mora {
  public String text, consonant, vowel;
  public Double consonantLength;
  public double vowelLength, pitch;
  public Mora() {}
}
""",
    "CharacterMeta.java": """
package jp.hiroshiba.voicevoxcore;
public final class CharacterMeta {
  public final String name = null;
  public final StyleMeta[] styles = null;
}
""",
    "StyleMeta.java": """
package jp.hiroshiba.voicevoxcore;
public final class StyleMeta {
  public final String name = null;
  public final int id = 0;
  public final StyleType type = null;
}
""",
    "StyleType.java": """
package jp.hiroshiba.voicevoxcore;
public final class StyleType {
  public static final StyleType TALK = null, SING = null, SINGING_TEACHER = null,
      FRAME_DECODE = null, STREAMING_TALK = null;
}
""",
    "AccelerationMode.java": """
package jp.hiroshiba.voicevoxcore;
public final class AccelerationMode {
  public static final AccelerationMode AUTO = null, CPU = null, GPU = null;
}
""",
    "SupportedDevices.java": """
package jp.hiroshiba.voicevoxcore;
public final class SupportedDevices { public final boolean cpu = false, cuda = false, dml = false; }
""",
    "AudioFeature.java": """
package jp.hiroshiba.voicevoxcore;
public final class AudioFeature {
  public int length() { return 0; }
  public boolean isEmpty() { return true; }
  public Slice slice(int s, int e) { return null; }
  public static final class Slice {
    public int length() { return 0; }
    public Slice slice(int s, int e) { return null; }
  }
}
""",
    "OnExistingVoiceModelId.java": """
package jp.hiroshiba.voicevoxcore;
public final class OnExistingVoiceModelId {
  public static final OnExistingVoiceModelId ERROR = null, RELOAD = null, SKIP = null;
}
""",
    "blocking/Onnxruntime.java": """
package jp.hiroshiba.voicevoxcore.blocking;
import java.util.Optional;
import jp.hiroshiba.voicevoxcore.SupportedDevices;
public final class Onnxruntime {
  public static final int LIB_MIN_REQUIRED_MINOR_VERSION = 17, LIB_MAX_SUPPORTED_MINOR_VERSION = 29;
  public static final String LIB_RECOMMENDED_NAME = "voicevox_onnxruntime", LIB_RECOMMENDED_VERSION = "1.23.2";
  public static final String LIB_RECOMMENDED_VERSIONED_FILENAME = "libvoicevox_onnxruntime.so",
      LIB_RECOMMENDED_UNVERSIONED_FILENAME = "libvoicevox_onnxruntime.so";
  public static Optional<Onnxruntime> get() { return Optional.empty(); }
  public static LoadOnce loadOnce() { return null; }
  public SupportedDevices supportedDevices() { return null; }
  public static final class LoadOnce {
    public LoadOnce filename(String f) { return this; }
    public Onnxruntime perform() { return null; }
  }
}
""",
    "blocking/OpenJtalk.java": """
package jp.hiroshiba.voicevoxcore.blocking;
import java.util.List;
import jp.hiroshiba.voicevoxcore.AccentPhrase;
public final class OpenJtalk {
  public OpenJtalk(String dictDir) {}
  public List<AccentPhrase> analyze(String text) { return null; }
}
""",
    "blocking/VoiceModelFile.java": """
package jp.hiroshiba.voicevoxcore.blocking;
import java.io.Closeable;
import java.util.UUID;
import jp.hiroshiba.voicevoxcore.CharacterMeta;
public final class VoiceModelFile implements Closeable {
  public final UUID id = null;
  public final CharacterMeta[] metas = null;
  public VoiceModelFile(String path) {}
  public void close() {}
}
""",
    "blocking/Synthesizer.java": """
package jp.hiroshiba.voicevoxcore.blocking;
import java.util.List;
import java.util.UUID;
import jp.hiroshiba.voicevoxcore.*;
import jp.hiroshiba.voicevoxcore.exceptions.*;
public final class Synthesizer {
  public CharacterMeta[] metas() { return null; }
  public LoadVoiceModelConfigurator loadVoiceModel(VoiceModelFile m) { return null; }
  public void unloadVoiceModel(UUID id) {}
  public AudioQuery createAudioQuery(String t, int s) throws RunModelException { return null; }
  public List<AccentPhrase> replaceMoraData(List<AccentPhrase> p, int s) throws RunModelException { return null; }
  public List<AccentPhrase> replacePhonemeLength(List<AccentPhrase> p, int s) throws RunModelException { return null; }
  public List<AccentPhrase> replaceMoraPitch(List<AccentPhrase> p, int s) throws RunModelException { return null; }
  public SynthesisConfigurator synthesis(AudioQuery q, int s) { return null; }
  public CreateAudioFeatureConfigurator createAudioFeature(AudioQuery q, int s) { return null; }
  public byte[] render(AudioFeature.Slice s) throws RunModelException { return null; }
  public byte[] render(AudioFeature f) throws RunModelException { return null; }
  public TtsConfigurator tts(String t, int s) { return null; }
  public static Builder builder(Onnxruntime o, OpenJtalk j) { return null; }
  public static final class Builder {
    public Builder(Onnxruntime o, OpenJtalk j) {}
    public Builder accelerationMode(AccelerationMode m) { return this; }
    public Builder cpuNumThreads(int n) { return this; }
    public Synthesizer build() { return null; }
  }
  public final class LoadVoiceModelConfigurator {
    public LoadVoiceModelConfigurator onExisting(OnExistingVoiceModelId o) { return this; }
    public void perform() throws InvalidModelDataException {}
  }
  public final class SynthesisConfigurator {
    public SynthesisConfigurator interrogativeUpspeak(boolean b) { return this; }
    public byte[] perform() throws RunModelException { return null; }
  }
  public final class CreateAudioFeatureConfigurator {
    public CreateAudioFeatureConfigurator interrogativeUpspeak(boolean b) { return this; }
    public AudioFeature perform() throws RunModelException { return null; }
  }
  public final class TtsConfigurator {
    public TtsConfigurator interrogativeUpspeak(boolean b) { return this; }
    public byte[] perform() throws RunModelException { return null; }
  }
}
""",
    "exceptions/RunModelException.java": """
package jp.hiroshiba.voicevoxcore.exceptions;
public class RunModelException extends Exception {}
""",
    "exceptions/InvalidModelDataException.java": """
package jp.hiroshiba.voicevoxcore.exceptions;
public class InvalidModelDataException extends Exception {}
""",
}


def javac() -> str:
    """javac を探す（JAVA_HOME 優先）。"""
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = Path(java_home) / "bin" / "javac"
        if candidate.exists():
            return str(candidate)
    found = shutil.which("javac")
    if not found:
        sys.exit("javac が見つかりません。JDK 17 をインストールし JAVA_HOME を設定してください。")
    return found


def build(out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        src_dir = tmp_dir / "src"
        classes_dir = tmp_dir / "classes"
        for rel, code in SOURCES.items():
            dest = src_dir / rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_text(code.lstrip(), encoding="utf-8")

        sources = [str(p) for p in src_dir.rglob("*.java")]
        cmd = [
            javac(),
            "--release",
            "8",
            "-encoding",
            "UTF-8",
            "-d",
            str(classes_dir),
            *sources,
        ]
        print(" ".join(cmd[:6]), f"... ({len(sources)} files)")
        subprocess.run(cmd, check=True)

        jar_path = tmp_dir / "classes.jar"
        with zipfile.ZipFile(jar_path, "w", zipfile.ZIP_DEFLATED) as jar:
            for path in classes_dir.rglob("*.class"):
                jar.write(path, path.relative_to(classes_dir).as_posix())

        aar_path = out_dir / f"voicevoxcore-android-{VERSION}.aar"
        with zipfile.ZipFile(aar_path, "w", zipfile.ZIP_DEFLATED) as aar:
            aar.writestr("AndroidManifest.xml", MANIFEST)
            aar.write(jar_path, "classes.jar")
            aar.writestr("R.txt", "")
        (out_dir / f"voicevoxcore-android-{VERSION}.pom").write_text(POM, encoding="utf-8")
        print(f"created: {aar_path} ({aar_path.stat().st_size} bytes)")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", default="android/app/libs", help="AAR の出力先ディレクトリ")
    args = parser.parse_args()
    build(Path(args.out).resolve())


if __name__ == "__main__":
    main()
