# Auto Split — App Info & APK Build History

**App Name:** Auto Split  
**Package ID:** `com.autosplit.app`  
**Min SDK:** 26 (Android 8.0) · **Target SDK:** 36  
**Current Version Code:** 156  
**Current Version Name:** 1.56  
**Latest Installable APK:** `AutoSplit-v1.56.apk`

---

## Versioning & Build Policy

- **Automatic build on every update:** Every code or UI update automatically increments the version, builds the new APK directly into the main `Auto Split` root folder, and logs the build in this file.
- **Smaller updates (`+0.01`):** Run `./gradlew bumpSmallVersion && ./gradlew exportCurrentApk` (e.g., `1.00` → `1.01` → `1.02`, `versionCode` `+1`).
- **Larger updates (`+0.1`):** Run `./gradlew bumpLargeVersion && ./gradlew exportCurrentApk` (e.g., `1.00` → `1.10`, `1.02` → `1.12`, `versionCode` `+10`).
- **Clean root folder:** Whenever a new APK is built (`AutoSplit-v<version>.apk`), any older `.apk` file in the main `Auto Split` folder is automatically deleted so only the latest installable APK remains on disk (while this table keeps the version history). Installing a newer APK over an older one on your phone preserves your local household data because `versionCode` increases monotonically.

---

## Build History

| Version | Version Code | APK File (in Auto Split root) | Size | Built At |
| --- | --- | --- | --- | --- |
| v1.00 | 100 | `AutoSplit-v1.00.apk` | 13.05 MB | 2026-12-04 12:06 IST |
| v1.10 | 110 | `AutoSplit-v1.10.apk` | 13.08 MB | 2026-12-04 12:12 IST |
| v1.20 | 120 | `AutoSplit-v1.20.apk` | 13.32 MB | 2026-12-04 12:31 IST |
| v1.21 | 121 | `AutoSplit-v1.21.apk` | 13.32 MB | 2026-12-04 12:32 IST |
| v1.22 | 122 | `AutoSplit-v1.22.apk` | 13.32 MB | 2026-12-04 12:35 IST |
| v1.23 | 123 | `AutoSplit-v1.23.apk` | 13.30 MB | 2026-12-04 12:43 IST |
| v1.24 | 124 | `AutoSplit-v1.24.apk` | 13.32 MB | 2026-12-04 12:53 IST |
| v1.34 | 134 | `AutoSplit-v1.34.apk` | 13.70 MB | 2026-12-04 13:11 IST |
| v1.44 | 144 | `AutoSplit-v1.44.apk` | 9.46 MB | 2026-12-04 13:46 IST |
| v1.45 | 145 | `AutoSplit-v1.45.apk` | 9.48 MB | 2026-12-04 14:08 IST |
| v1.55 | 155 | `AutoSplit-v1.55.apk` | 9.40 MB | 2026-12-04 19:16 IST |
| v1.56 | 156 | `AutoSplit-v1.56.apk` | 9.42 MB | 2026-12-04 19:20 IST |
