#!/usr/bin/env bash
# VOICEVOX CORE (AAR) と VOICEVOX ONNX Runtime を取得して Android プロジェクトへ配置する。
#
#   scripts/prepare_device_libs.sh --abi arm64-v8a
#   scripts/prepare_device_libs.sh --abi arm64-v8a,x86_64
#
# 取得するもの:
#   1. voicevox_core の java_packages.zip  → android/libs/m2 （Maven ツリー）
#      → installVoicevoxAar で android/app/libs に AAR をコピー
#   2. onnxruntime-builder の voicevox_onnxruntime-android-<abi>.tgz
#      → android/app/src/main/jniLibs/<abi>/libvoicevox_onnxruntime.so
#
# 環境変数:
#   VOICEVOX_CORE_VERSION   (default: 0.17.1)
#   ONNXRUNTIME_VERSION     (default: 1.23.2)
#   CACHE_DIR               (default: .ci-cache) … ダウンロード済みアーカイブの置き場
#   GH_TOKEN                … 未認証の rate limit を避けたい場合に設定（任意）
set -euo pipefail

CORE_VERSION="${VOICEVOX_CORE_VERSION:-0.17.1}"
ORT_VERSION="${ONNXRUNTIME_VERSION:-1.23.2}"
CACHE_DIR="${CACHE_DIR:-.ci-cache}"
ABIS="arm64-v8a"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$ROOT_DIR/android"

usage() {
  # 先頭のコメントブロックだけを表示する
  awk 'NR == 1 { next } /^#/ { sub(/^# ?/, ""); print; next } { exit }' "${BASH_SOURCE[0]}"
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --abi)
      ABIS="${2:?--abi には arm64-v8a などを指定してください}"
      shift 2
      ;;
    --abi=*)
      ABIS="${1#*=}"
      shift
      ;;
    -h | --help)
      usage
      exit 0
      ;;
    *)
      echo "unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

if [[ ! -d "$ANDROID_DIR" ]]; then
  echo "android/ が見つかりません: $ANDROID_DIR" >&2
  exit 1
fi

mkdir -p "$CACHE_DIR"

# curl は GH Actions ランナーに既定で入っている。認証付きにしたい場合だけ gh を使う。
download() {
  local url="$1" dest="$2"
  if [[ -s "$dest" ]]; then
    echo "  cached: $(basename "$dest")"
    return 0
  fi
  echo "  downloading: $url"
  if command -v gh >/dev/null 2>&1 && [[ -n "${GH_TOKEN:-}" ]]; then
    # リリースアセットは gh api 経由だと 302 を追えないので、素直に curl + トークン
    curl -fsSL --retry 3 --retry-delay 2 \
      -H "Authorization: Bearer $GH_TOKEN" \
      -H "Accept: application/octet-stream" \
      -o "$dest.part" "$url"
  else
    curl -fsSL --retry 3 --retry-delay 2 -o "$dest.part" "$url"
  fi
  mv "$dest.part" "$dest"
}

ort_abi_name() {
  case "$1" in
    arm64-v8a) echo "arm64" ;;
    x86_64) echo "x64" ;;
    armeabi-v7a) echo "armhf" ;;
    *)
      echo "未対応の ABI: $1" >&2
      return 1
      ;;
  esac
}

echo "== VOICEVOX CORE $CORE_VERSION =="
core_zip="$CACHE_DIR/java_packages-$CORE_VERSION.zip"
download \
  "https://github.com/VOICEVOX/voicevox_core/releases/download/$CORE_VERSION/java_packages.zip" \
  "$core_zip"

aarm="$ANDROID_DIR/libs/m2/jp/hiroshiba/voicevoxcore/voicevoxcore-android/$CORE_VERSION/voicevoxcore-android-$CORE_VERSION.aar"
if [[ ! -f "$aarm" ]]; then
  rm -rf "$ANDROID_DIR/libs/m2"
  mkdir -p "$ANDROID_DIR/libs/m2"
  unzip -q "$core_zip" -d "$ANDROID_DIR/libs/m2"
fi
# AAR を app/libs へ（Gradle のファイル依存として使う）
mkdir -p "$ANDROID_DIR/app/libs"
cp -f "$aarm" "$ANDROID_DIR/app/libs/"
echo "  AAR: $(basename "$aarm") ($(du -h "$aarm" | cut -f1))"

IFS=',' read -r -a ABI_LIST <<<"$ABIS"
for abi in "${ABI_LIST[@]}"; do
  abi="$(echo "$abi" | xargs)" # trim
  [[ -z "$abi" ]] && continue
  ort_arch="$(ort_abi_name "$abi")"

  echo "== VOICEVOX ONNX Runtime $ORT_VERSION ($abi) =="
  tgz="$CACHE_DIR/voicevox_onnxruntime-android-$ort_arch-$ORT_VERSION.tgz"
  download \
    "https://github.com/VOICEVOX/onnxruntime-builder/releases/download/voicevox_onnxruntime-$ORT_VERSION/voicevox_onnxruntime-android-$ort_arch-$ORT_VERSION.tgz" \
    "$tgz"

  extract="$CACHE_DIR/extract/$ort_arch-$ORT_VERSION"
  rm -rf "$extract"
  mkdir -p "$extract"
  tar xzf "$tgz" -C "$extract"

  so="$(find "$extract" -type f -name 'libvoicevox_onnxruntime.so' | head -n 1)"
  if [[ -z "$so" ]]; then
    # VOICEVOX パッチ前の名前で入っている場合のフォールバック
    so="$(find "$extract" -type f -name 'libonnxruntime.so' | head -n 1)"
  fi
  if [[ -z "$so" ]]; then
    echo "  ERROR: .so が見つかりません。中身:" >&2
    find "$extract" -type f | sed 's/^/    /' >&2
    exit 1
  fi

  dest_dir="$ANDROID_DIR/app/src/main/jniLibs/$abi"
  mkdir -p "$dest_dir"
  cp -f "$so" "$dest_dir/libvoicevox_onnxruntime.so"
  echo "  installed: app/src/main/jniLibs/$abi/libvoicevox_onnxruntime.so ($(du -h "$so" | cut -f1))"
done

echo
echo "完了。次は:"
echo "  cd android && gradle :app:assembleDebug -PvoicevoxAbis=$ABIS"
