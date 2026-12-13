#!/usr/bin/env bash
# GitHub Actions でビルドされた APK を gh CLI で取得する。
#
#   scripts/fetch_apk.sh                 # 最新の成功した Build APK の artifact
#   scripts/fetch_apk.sh --run 123456    # 実行 ID を指定
#   scripts/fetch_apk.sh --release v0.1.0 # タグの Release から APK を取得
#   scripts/fetch_apk.sh --list          # 最近の実行と artifact 名を表示
#
# 前提: gh auth login 済み（repo スコープ）
set -euo pipefail

REPO="${REPO:-$(gh repo view --json nameWithOwner --jq .nameWithOwner)}"
OUT_DIR="${OUT_DIR:-dist}"
MODE="artifact"
RUN_ID=""
TAG=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --run)
      RUN_ID="${2:?--run には実行 ID を指定してください}"
      shift 2
      ;;
    --release)
      MODE="release"
      TAG="${2:?--release にはタグを指定してください}"
      shift 2
      ;;
    --list)
      MODE="list"
      shift
      ;;
    -h | --help)
      awk 'NR == 1 { next } /^#/ { sub(/^# ?/, ""); print; next } { exit }' "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *)
      echo "unknown option: $1" >&2
      exit 2
      ;;
  esac
done

case "$MODE" in
  list)
    # テンプレートだと数値が指数表記になるため jq で素の数字を出す
    gh run list --repo "$REPO" --workflow "Build APK" --limit 10 \
      --json databaseId,status,conclusion,headBranch,createdAt \
      --jq '.[] | "\(.databaseId) \(.status) \(.conclusion // "-") \(.headBranch) \(.createdAt)"' 
    exit 0
    ;;
  release)
    mkdir -p "$OUT_DIR"
    gh release download "$TAG" --repo "$REPO" --pattern "*.apk" --dir "$OUT_DIR"
    echo "取得先: $OUT_DIR"
    ls -lh "$OUT_DIR"
    exit 0
    ;;
esac

if [[ -z "$RUN_ID" ]]; then
  echo "最新の成功した Build APK を探しています..."
  RUN_ID="$(
    gh run list --repo "$REPO" --workflow "Build APK" --status success --limit 1 \
      --json databaseId --jq '.[0].databaseId'
  )"
  if [[ -z "$RUN_ID" || "$RUN_ID" == "null" ]]; then
    echo "成功した実行が見つかりません。scripts/fetch_apk.sh --list で確認してください。" >&2
    exit 1
  fi
fi

echo "run: $RUN_ID"
gh run view "$RUN_ID" --repo "$REPO" --json displayTitle,conclusion,headBranch \
  --template '{{.displayTitle}} ({{.headBranch}}) {{.conclusion}}{{"\n"}}'

mkdir -p "$OUT_DIR"
gh run download "$RUN_ID" --repo "$REPO" --pattern "*.apk" --dir "$OUT_DIR"
echo "取得先: $OUT_DIR"
ls -lh "$OUT_DIR"/*.apk
