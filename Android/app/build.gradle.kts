import java.util.Properties
import org.gradle.api.tasks.Sync

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { input -> load(input) }
    }
}

fun releaseSigningValue(envName: String, propertyName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = releaseSigningValue("PM_ANDROID_KEYSTORE_PATH", "releaseKeystorePath")
val releaseKeystorePassword = releaseSigningValue("PM_ANDROID_KEYSTORE_PASSWORD", "releaseKeystorePassword")
val releaseKeyAlias = releaseSigningValue("PM_ANDROID_KEY_ALIAS", "releaseKeyAlias")
val releaseKeyPassword = releaseSigningValue("PM_ANDROID_KEY_PASSWORD", "releaseKeyPassword")
val hasCustomReleaseSigning = listOf(
    releaseKeystorePath,
    releaseKeystorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).any { it != null }

if (hasCustomReleaseSigning) {
    val missing = buildList {
        if (releaseKeystorePath == null) add("PM_ANDROID_KEYSTORE_PATH/releaseKeystorePath")
        if (releaseKeystorePassword == null) add("PM_ANDROID_KEYSTORE_PASSWORD/releaseKeystorePassword")
        if (releaseKeyAlias == null) add("PM_ANDROID_KEY_ALIAS/releaseKeyAlias")
        if (releaseKeyPassword == null) add("PM_ANDROID_KEY_PASSWORD/releaseKeyPassword")
    }
    check(missing.isEmpty()) { "发布签名配置不完整，缺少：${missing.joinToString()}" }
    check(rootProject.file(requireNotNull(releaseKeystorePath)).isFile) {
        "发布签名 keystore 文件不存在，请检查 PM_ANDROID_KEYSTORE_PATH/releaseKeystorePath"
    }
}

val mitncAssetsDir = layout.buildDirectory.dir("generated/mitncAssets")
val syncMitncAssets by tasks.registering(Sync::class) {
    from(rootProject.file("../LICENSE"))
    from(rootProject.file("../CLAUDE.md"))
    into(mitncAssetsDir)
}

android {
    namespace = "io.portfoliomanager.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.portfoliomanager.android"
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 80006
        versionName = (project.findProperty("versionName") as String?) ?: "0.8-alpha.6"
        buildConfigField("String", "MITNC_LICENSE_IDENTIFIER", "\"LicenseRef-MITNC-1.0\"")
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = rootProject.file(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 未提供正式签名时回退 debug 证书：Release 仍非 debuggable、R8 全开，并可覆盖升级。
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(mitncAssetsDir)
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// 对齐本机 Gradle 缓存；只提升传递依赖版本，不引入新的重量级库。
configurations.configureEach {
    resolutionStrategy {
        force(
            "androidx.compose.material:material-ripple:1.7.6",
            "androidx.core:core:1.15.0",
            "androidx.lifecycle:lifecycle-common:2.8.7",
            "androidx.lifecycle:lifecycle-common-java8:2.8.7",
            "androidx.lifecycle:lifecycle-process:2.8.7",
            "androidx.lifecycle:lifecycle-runtime:2.8.7",
            "androidx.lifecycle:lifecycle-runtime-compose:2.8.7",
            "androidx.lifecycle:lifecycle-runtime-ktx:2.8.7",
            "androidx.lifecycle:lifecycle-viewmodel:2.8.7",
            "androidx.lifecycle:lifecycle-viewmodel-savedstate:2.8.7",
            "androidx.tracing:tracing:1.2.0",
        )
    }
}

dependencies {
    implementation("androidx.compose.ui:ui:1.7.6")
    implementation("androidx.compose.foundation:foundation:1.7.6")
    implementation("androidx.compose.animation:animation:1.7.6")
    implementation("androidx.compose.runtime:runtime:1.7.6")
    implementation("androidx.compose.material:material-icons-core:1.7.6")
    implementation("androidx.compose.material3:material3:1.3.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

tasks.matching {
    it.name == "preBuild" || (it.name.startsWith("merge") && it.name.endsWith("Assets"))
}.configureEach {
    dependsOn(syncMitncAssets)
}
