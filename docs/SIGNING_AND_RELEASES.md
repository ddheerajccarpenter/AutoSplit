# Auto Split — APK Signing & GitHub Release Guide

## 1. Keystore Setup (Do This Once & Back Up Safely)

Android requires every update of Auto Split (`com.autosplit.app`) to be signed with the **same private release keystore**. Never commit `.jks`/`.keystore` files or `keystore.properties` into Git.

A private local keystore has been generated at `~/.android/autosplit-release.jks` and linked in the git-ignored `keystore.properties` file. If you ever set up a new machine or want to create a fresh keystore, run:

```bash
keytool -genkeypair -v \
  -keystore ~/.android/autosplit-release.jks \
  -storetype JKS \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -alias autosplit
```

Then copy [`keystore.properties.example`](../keystore.properties.example) to `keystore.properties` (git-ignored) and fill in your credentials:

```properties
storeFile=/Users/your-user/.android/autosplit-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=autosplit
keyPassword=YOUR_KEY_PASSWORD
```

> [!WARNING]
> Back up `~/.android/autosplit-release.jks` and your passwords in a password manager / encrypted backup. Losing it means existing users must uninstall before installing a build signed with a new key.

---

## 2. Building a Signed Release APK & Manifest

To increment the version and export a signed release APK directly into the Auto Split root folder alongside its SHA-256 checksum and update manifest:

```bash
# Minor update (+0.01) or Feature update (+0.1):
./gradlew bumpSmallVersion --no-daemon   # or ./gradlew bumpLargeVersion --no-daemon
./gradlew exportReleaseApk --no-daemon
```

This task:
1. Runs `:app:assembleRelease` using `keystore.properties`.
2. Copies the signed APK to `AutoSplit-v<version>.apk` in the project root and deletes older root `.apk` files.
3. Updates [`appinfo.md`](../appinfo.md) with the new `versionCode`, `versionName`, size, and timestamp.
4. Writes `app/build/outputs/release-manifest/autosplit-manifest.json` with `versionCode`, `versionName`, `releaseNotes`, `apkUrl`, and `sha256`.

Verify the signature anytime with Android Build Tools:

```bash
~/Library/Android/sdk/build-tools/*/apksigner verify --print-certs AutoSplit-v<version>.apk
```

---

## 3. Publishing to GitHub Releases for Direct In-App Updates

Auto Split checks `UPDATE_MANIFEST_URL` (set in `.env` / `local.properties` to `https://github.com/ddheerajccarpenter/AutoSplit/releases/latest/download/autosplit-manifest.json`), downloads the signed APK over HTTPS redirects, verifies its SHA-256 hash, and opens the Android package installer directly.

To publish a new version via GitHub CLI:

```bash
gh release create v1.44 \
  AutoSplit-v1.44.apk \
  app/build/outputs/release-manifest/autosplit-manifest.json \
  --title "Auto Split v1.44" \
  --notes "Release notes here"
```

> [!NOTE]
> `AppUpdateManager` fetches the manifest and APK without personal tokens embedded in the APK. Keep release downloads publicly accessible (either public repository visibility or a public releases-only repo mirror) so roommates' phones can download directly.
