import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    androidTarget {
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    // iOS targets — the standalone iosArm64 executable (pure-Kotlin
    // UIApplicationMain bootstrap) builds the IPA on CI without any Xcode.
    // The simulator executable exists so the CI simulator E2E gate can
    // launch the REAL app and prove the bootstrap works (Scriptura pattern).
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            // DYNAMIC framework (default) — the standard shape every iOS
            // signing tool handles (Flutter/RN layout). The previous
            // isStatic=true produced a monolithic executable — exactly the
            // shape Scriptura proved on-device re-signing tools corrupt.
            // (The shipped IPA is the single-binary kt variant; the framework
            // serves source builds via Xcode/xtool.)
            isStatic = false
        }
        iosTarget.binaries.executable("ArcaneIos") {
            entryPoint = "com.arcane.ios.main"
        }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.runtime)
            implementation(libs.media3.exoplayer)
            implementation(libs.media3.exoplayer.hls)
            implementation(libs.media3.exoplayer.dash)
            implementation(libs.media3.exoplayer.smoothstreaming)
            implementation(libs.media3.ui)
            implementation(libs.media3.session)
            implementation(libs.media3.datasource.okhttp)
            implementation(libs.media3.cast)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.animation)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.json)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor)
            implementation(libs.multiplatform.settings)
            implementation(libs.okio)
        }
    }
}

android {
    namespace = "com.arcane"
    compileSdk = 35

    // The bundled :ytplayer web player is a Next.js static export whose
    // chunks live under assets/webplayer/_next/. aapt2's DEFAULT ignore
    // pattern drops every '_'-prefixed asset path (<dir>_*), which silently
    // shipped an index.html with NO JavaScript chunks. Re-declare the
    // pattern without the '_*' rule.
    androidResources {
        ignoreAssetsPattern =
            "!.svn:!.git:!.gitignore:!.ds_store:*.scc:CVS:thumbs.db:picasa.ini:*.bak"
    }

    defaultConfig {
        applicationId = "com.arcane"
        minSdk = 24
        targetSdk = 35
        versionCode = 73
        versionName = "3.53.0"
    }

    // Generate com.arcane.BuildConfig (VERSION_NAME/VERSION_CODE) — AppInfo's
    // Android actual reads these so the app always reports its REAL installed
    // version (the old hardcoded AppInfo lagged releases and Settings showed
    // "3.37.0 available — you are on 3.35.0" even on the latest build).
    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            /* Stable self-generated key committed to the repo — required so
             * that updates install over the top of the previous version
             * (a fresh debug key per CI machine would break updating).
             * Same proven pattern as Scriptura's metropulse-release.keystore. */
            storeFile = rootProject.file("arcane-release.keystore")
            storePassword = "arcane2026"
            keyAlias = "arcane"
            keyPassword = "arcane2026"
            // v1 (JAR) keeps older package verifiers happy; v2/v3 are
            // required by modern devices and for updates over the same key.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            // Release must ALWAYS be signed with the stable key — an unsigned
            // release APK cannot install on any device ("app not working").
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "com.arcane.res"
}
