# Android release signing

The public v0.7.3 APK is a debug-signed early-access build. The signed release workflow is separate and only runs when a `v*` Git tag is pushed.

## 1. Create a release keystore

Run this on a trusted computer. Use a strong, unique password and keep the keystore in a secure offline backup.

```bash
keytool -genkeypair -v \
  -keystore arthanesia-release.keystore \
  -alias arthanesia-release \
  -keyalg RSA -keysize 4096 -validity 10000
```

Do not commit, email, or upload the keystore file to the repository. Do not paste its passwords into chat.

## 2. Encode the keystore for GitHub Actions

Linux:

```bash
base64 -w 0 arthanesia-release.keystore
```

macOS:

```bash
base64 < arthanesia-release.keystore | tr -d '\n'
```

PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("arthanesia-release.keystore"))
```

Copy the resulting Base64 value directly into the repository secret. Do not save it in a tracked file.

## 3. Add repository Actions secrets

Open **GitHub → Settings → Secrets and variables → Actions → New repository secret** and create:

| Secret name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded keystore file |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Alias used above |
| `ANDROID_KEY_PASSWORD` | Password for the key |

Never add these values to source code, workflow YAML, issue comments, or logs.

## 4. Publish a release

After the release branch has been merged to `main`, CI passes, and the keystore secrets are present:

```bash
git checkout main
git pull
git tag v0.7.4
git push origin v0.7.4
```

The `android-release.yml` workflow builds the release unit tests, signed APK, and signed AAB. It verifies the APK signature before attaching the APK, AAB, and SHA-256 checksums to the GitHub Release.

Increase both `versionCode` and `versionName` in `mobile/android/app/build.gradle.kts` before every subsequent release. Keep secure backups of the keystore and passwords; losing the signing key can prevent future updates to an already distributed Android app.
