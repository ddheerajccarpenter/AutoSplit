import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

fun bumpVersionByHundredths(delta: Int, propsFile: File) {
    val props = Properties().apply {
        if (propsFile.exists()) {
            propsFile.inputStream().use { load(it) }
        }
    }
    val current = (props.getProperty("VERSION_HUNDREDTHS")?.toIntOrNull() ?: 100).coerceAtLeast(100)
    val next = current + delta
    props.setProperty("VERSION_HUNDREDTHS", next.toString())
    propsFile.outputStream().use { props.store(it, null) }
    val nextName = "${next / 100}.${(next % 100).toString().padStart(2, '0')}"
    println("Bumped version: $current -> $next ($nextName)")
}

tasks.register("bumpSmallVersion") {
    group = "versioning"
    description = "Increments app version by +0.01 for smaller updates."
    doLast {
        bumpVersionByHundredths(1, rootProject.file("version.properties"))
    }
}

tasks.register("bumpLargeVersion") {
    group = "versioning"
    description = "Increments app version by +0.1 for larger updates."
    doLast {
        bumpVersionByHundredths(10, rootProject.file("version.properties"))
    }
}

tasks.register("exportCurrentApk") {
    group = "distribution"
    description = "Copies the current debug APK directly into the Auto Split root folder as AutoSplit-v<version>.apk and logs it in appinfo.md."
    dependsOn(":app:assembleDebug")
    doLast {
        val propsFile = rootProject.file("version.properties")
        val props = Properties().apply {
            if (propsFile.exists()) {
                propsFile.inputStream().use { load(it) }
            }
        }
        val hundredths = (props.getProperty("VERSION_HUNDREDTHS")?.toIntOrNull() ?: 100).coerceAtLeast(100)
        val versionName = "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
        val builtApkDir = rootProject.file("app/build/outputs/apk/debug")
        val sourceApk = builtApkDir.listFiles()
            ?.firstOrNull { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            ?: error("No debug APK found in ${builtApkDir.absolutePath}")

        val targetApk = rootProject.file("AutoSplit-v$versionName.apk")
        rootProject.projectDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) && it.name != targetApk.name }
            ?.forEach { oldApk ->
                if (oldApk.delete()) {
                    println("Deleted older APK: ${oldApk.name}")
                }
            }
        sourceApk.copyTo(targetApk, overwrite = true)

        val appInfoFile = rootProject.file("appinfo.md")
        val timestamp = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z"))
        val sizeMb = String.format("%.2f MB", targetApk.length() / (1024.0 * 1024.0))
        val entryRow = "| v$versionName | $hundredths | `AutoSplit-v$versionName.apk` | $sizeMb | $timestamp |"

        if (appInfoFile.exists()) {
            val content = appInfoFile.readText()
            val updated = content
                .replace(Regex("\\*\\*Current Version Code:\\*\\* .*"), "**Current Version Code:** $hundredths  ")
                .replace(Regex("\\*\\*Current Version Name:\\*\\* .*"), "**Current Version Name:** $versionName  ")
                .replace(Regex("\\*\\*Latest Installable APK:\\*\\* .*"), "**Latest Installable APK:** `AutoSplit-v$versionName.apk`")
                .let { text ->
                    if (text.contains("`AutoSplit-v$versionName.apk` |")) text else "${text.trimEnd()}\n$entryRow"
                }
            appInfoFile.writeText(updated.trimEnd() + "\n")
        }
        println("Exported installable APK to ${targetApk.absolutePath}")
    }
}

tasks.register("exportReleaseApk") {
    group = "distribution"
    description = "Builds a signed release APK into Auto Split root as AutoSplit-v<version>.apk, updates appinfo.md, and generates autosplit-manifest.json for GitHub Releases."
    dependsOn(":app:assembleRelease")
    doLast {
        val propsFile = rootProject.file("version.properties")
        val props = Properties().apply {
            if (propsFile.exists()) {
                propsFile.inputStream().use { load(it) }
            }
        }
        val hundredths = (props.getProperty("VERSION_HUNDREDTHS")?.toIntOrNull() ?: 100).coerceAtLeast(100)
        val versionName = "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
        val builtApkDir = rootProject.file("app/build/outputs/apk/release")
        val signedApk = builtApkDir.listFiles()
            ?.firstOrNull { it.isFile && it.extension.equals("apk", ignoreCase = true) && !it.name.contains("unsigned", ignoreCase = true) }
            ?: error("No signed release APK found in ${builtApkDir.absolutePath}. Configure keystore.properties first.")

        val targetApk = rootProject.file("AutoSplit-v$versionName.apk")
        rootProject.projectDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) && it.name != targetApk.name }
            ?.forEach { oldApk ->
                if (oldApk.delete()) {
                    println("Deleted older APK: ${oldApk.name}")
                }
            }
        signedApk.copyTo(targetApk, overwrite = true)

        val shaDigest = java.security.MessageDigest.getInstance("SHA-256")
        targetApk.inputStream().use { input ->
            val buf = ByteArray(8192)
            var r = input.read(buf)
            while (r > 0) {
                shaDigest.update(buf, 0, r)
                r = input.read(buf)
            }
        }
        val sha256 = shaDigest.digest().joinToString("") { "%02x".format(it) }

        val manifestDir = rootProject.file("app/build/outputs/release-manifest").apply { mkdirs() }
        val manifestFile = File(manifestDir, "autosplit-manifest.json")
        val apkDownloadUrl = "https://github.com/ddheerajccarpenter/AutoSplit/releases/download/v$versionName/${targetApk.name}"
        manifestFile.writeText(
            """
            {
              "versionCode": $hundredths,
              "versionName": "$versionName",
              "releaseNotes": "Auto Split v$versionName signed release",
              "apkUrl": "$apkDownloadUrl",
              "sha256": "$sha256"
            }
            """.trimIndent() + "\n"
        )

        val appInfoFile = rootProject.file("appinfo.md")
        val timestamp = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z"))
        val sizeMb = String.format("%.2f MB", targetApk.length() / (1024.0 * 1024.0))
        val entryRow = "| v$versionName | $hundredths | `AutoSplit-v$versionName.apk` | $sizeMb | $timestamp |"

        if (appInfoFile.exists()) {
            val content = appInfoFile.readText()
            val updated = content
                .replace(Regex("\\*\\*Current Version Code:\\*\\* .*"), "**Current Version Code:** $hundredths  ")
                .replace(Regex("\\*\\*Current Version Name:\\*\\* .*"), "**Current Version Name:** $versionName  ")
                .replace(Regex("\\*\\*Latest Installable APK:\\*\\* .*"), "**Latest Installable APK:** `AutoSplit-v$versionName.apk`")
                .let { text ->
                    if (text.contains("`AutoSplit-v$versionName.apk` |")) text else "${text.trimEnd()}\n$entryRow"
                }
            appInfoFile.writeText(updated.trimEnd() + "\n")
        }
        println("Exported signed release APK: ${targetApk.name} ($sizeMb)")
        println("SHA-256: $sha256")
        println("Release manifest: ${manifestFile.absolutePath}")
    }
}
