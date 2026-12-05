import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
    if (versionPropsFile.exists()) {
        versionPropsFile.inputStream().use { load(it) }
    }
}
val currentHundredths = (versionProps.getProperty("VERSION_HUNDREDTHS")?.toIntOrNull() ?: 100).coerceAtLeast(100)
val currentVersionCode = currentHundredths
val currentVersionName = "${currentHundredths / 100}.${(currentHundredths % 100).toString().padStart(2, '0')}"

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val rootEnvProps = Properties().apply {
    val envFile = rootProject.file(".env")
    if (envFile.exists()) envFile.inputStream().use { load(it) }
}
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Reads ONLY public client settings (never SERVICE_ROLE_KEY) from local.properties, .env, or env vars.
fun clientPropOrEnv(propKey: String, envKey: String): String {
    return localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: rootEnvProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: ""
}

fun keystorePropOrEnv(propKey: String, envKey: String): String {
    return keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: ""
}

val supabaseUrl = clientPropOrEnv("SUPABASE_URL", "AUTOSPLIT_SUPABASE_URL")
val supabaseAnonKey = clientPropOrEnv("SUPABASE_ANON_KEY", "AUTOSPLIT_SUPABASE_ANON_KEY")
val updateManifestUrl = clientPropOrEnv("UPDATE_MANIFEST_URL", "AUTOSPLIT_UPDATE_MANIFEST_URL")

base {
    archivesName.set("AutoSplit-v$currentVersionName")
}

android {
    namespace = "com.autosplit.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.autosplit.app"
        minSdk = 26
        targetSdk = 36
        versionCode = currentVersionCode
        versionName = currentVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")
        buildConfigField("String", "CASHFREE_APP_ID", "\"\"")
        buildConfigField("String", "CASHFREE_ENVIRONMENT", "\"\"")
    }

    signingConfigs {
        create("release") {
            val storeFilePath = keystorePropOrEnv("storeFile", "AUTOSPLIT_STORE_FILE")
            if (storeFilePath.isNotBlank()) {
                storeFile = file(storeFilePath)
                storePassword = keystorePropOrEnv("storePassword", "AUTOSPLIT_STORE_PASSWORD")
                keyAlias = keystorePropOrEnv("keyAlias", "AUTOSPLIT_KEY_ALIAS")
                keyPassword = keystorePropOrEnv("keyPassword", "AUTOSPLIT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            resValue("string", "app_name", "Auto Split (Debug)")
            buildConfigField("boolean", "IS_DEBUG_BUILD", "true")
        }
        release {
            resValue("string", "app_name", "Auto Split")
            buildConfigField("boolean", "IS_DEBUG_BUILD", "false")
            isMinifyEnabled = false
            val releaseConfig = signingConfigs.getByName("release")
            if (releaseConfig.storeFile != null) {
                signingConfig = releaseConfig
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.pdfbox.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
