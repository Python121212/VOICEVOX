# Open JTalk 辞書の置き場所

ここに `open_jtalk_dic_utf_8-1.11.tar.gz` を置くと、初回起動時にネットワークへ
アクセスせずに辞書を展開します（オフライン配布・CI 用）。

```bash
curl -sSfL -o app/src/main/assets/dict/open_jtalk_dic_utf_8-1.11.tar.gz \
  https://github.com/r9y9/open_jtalk/releases/download/v1.11.1/open_jtalk_dic_utf_8-1.11.tar.gz
```

置かない場合は、初回起動時に `ModelRepository` が同じ URL から取得します。
展開後の実体は `filesDir/dict/open_jtalk_dic_utf_8-1.11/`（`sys.dic` を含む）です。
