# CI 用リリース署名鍵

`ci-release.p12` は **GitHub Actions と手元ビルドで共通に使うリリース署名鍵**です。
これを使うことで、どの環境でビルドしても同じ署名の APK になり、上書きインストールできます。

| 項目 | 値 |
| :- | :- |
| ファイル | `ci-release.p12`（PKCS#12） |
| キーエイリアス | `voicevox` |
| ストア/キーのパスワード | `voicevox-ci-release` |
| 証明書 Subject | `CN=VOICEVOX Android Release, O=VOICEVOX Android, C=JP` |
| 有効期限 | 2126-11-19 |
| SHA-256 fingerprint | `15:A4:86:36:9B:AC:3B:84:EE:D9:46:87:3A:E0:12:31:B7:BE:6F:90:AA:35:E6:86:0A:BA:5F:A6:44:1C:71:73` |

`cert.pem` は同じ証明書の PEM 版（中身の確認用）です。

## 注意

- このリポジトリは公開なので、**この鍵は誰でも使えます**。
  「配布元が同じであることを保証する身元」としては使えますが、
  Google Play などへの配布用の秘密鍵としては使わないでください。
- 本番配布用の鍵に差し替えるときは、`app/build.gradle.kts` の優先順位に従って
  Secrets（`VOICEVOX_KEYSTORE_PATH` など）か `keystore.properties` を用意します。
  その場合このファイルは不要になります。

## 中身の確認

```bash
openssl pkcs12 -in ci-release.p12 -passin pass:voicevox-ci-release \
  -nokeys -clcerts | openssl x509 -noout -subject -dates -fingerprint -sha256
```
