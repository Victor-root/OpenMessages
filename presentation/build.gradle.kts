/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
import java.time.Duration
import java.time.Instant
import java.util.Properties

plugins {
    id("com.android.application")
    id("com.google.devtools.ksp")
}

// The minutes since 2024 at build time, so that every build is above the last one, as the signer of
// the F-Droid repository requires. A value source is read again by each build, even when the
// configuration cache is reused.
abstract class MinutesSince2024 : ValueSource<Int, ValueSourceParameters.None> {
    override fun obtain(): Int =
        Duration.between(Instant.parse("2024-01-01T00:00:00Z"), Instant.now()).toMinutes().toInt()
}

android {
    namespace = "io.openmessages"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.openmessages"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // Update versionName for each release; versionCode follows the build time on its own
        versionCode = providers.of(MinutesSince2024::class) {}.get()
        versionName = "2.0.0"
        manifestPlaceholders["label"] = "@string/launcher_name"
        // Whether this is the test build, which says so in the app
        buildConfigField("boolean", "TRIAL", "false")
    }

    signingConfigs {
        create("release") {
            val keystorePropsFile = rootProject.file("keystore.properties")
            if (keystorePropsFile.exists()) {
                val keystoreProps = Properties().apply { keystorePropsFile.inputStream().use(::load) }
                // storeFile is resolved relative to the repo root (where keystore.properties lives),
                // so an entry like storeFile=my-release-key.jks just works. Absolute paths also work.
                // Each entry is set only when present, so a file missing one of them is reported by
                // the signing check at the bottom of this file rather than failing here on a null.
                keystoreProps.getProperty("storeFile")?.let { storeFile = rootProject.file(it) }
                keystoreProps.getProperty("storePassword")?.let { storePassword = it }
                keystoreProps.getProperty("keyAlias")?.let { keyAlias = it }
                keystoreProps.getProperty("keyPassword")?.let { keyPassword = it }
            }
            // Sign with the legacy JAR scheme (v1, for API < 24) plus the modern full-APK schemes
            // (v2 for API 24+, v3 for API 28+ key rotation) when building the release variant via
            // Gradle. The "Generate Signed APK" wizard only applies v1 + v2.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") {
            // The same app as release, built and signed the same way, so either installs over the
            // other. Only the version name in About tells them apart, and the debug logs it keeps.
            initWith(getByName("release"))
            versionNameSuffix = "-debug"
            buildConfigField("boolean", "DEBUG", "true")
        }
        // The debug build under another name, to hand to testers: it installs next to the real app
        create("trial") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            manifestPlaceholders["label"] = "Messages Test"
            buildConfigField("boolean", "TRIAL", "true")
            matchingFallbacks += "debug"
        }
    }

    lint {
        abortOnError = false
    }

    buildFeatures {
        buildConfig = true
        resValues = true
        viewBinding = true
    }
}

// Names every built file after the version: OpenMessages-v1.0.0-release.apk and
// OpenMessages-v1.0.0-debug.apk, so a signed release never needs renaming by hand and the two never
// collide.
//
// The build type is part of the name rather than absent from the release one, because the only way
// to control the file name exactly is the old variant API: deprecated on AGP 8, removed in AGP 9,
// and with nothing public to replace it (the new VariantOutput carries no file name, and the class
// that does is internal). Taking the suffix is what buys a build that has no deprecated API left in
// it and nothing to repair on the day of that upgrade.
base {
    archivesName = "OpenMessages-v${android.defaultConfig.versionName}"
}

dependencies {
    // lifecycle
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel)

    // androidx
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.emoji2.bundled)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.sharetarget)
    implementation(libs.androidx.viewpager2)
    implementation(libs.material)
    implementation(libs.androidx.work.runtime.ktx)

    // conductor
    implementation(libs.conductor)
    implementation(libs.conductor.archlifecycle)

    // glide
    implementation(libs.glide)

    // media3
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    // rxbinding
    implementation(libs.rxbinding)
    implementation(libs.rxbinding.drawerlayout)

    // autodispose
    implementation(libs.autodispose.androidx.lifecycle)
    implementation(libs.autodispose.android)
    implementation(libs.autodispose)

    // dagger
    implementation(libs.dagger)
    implementation(libs.dagger.android.support)
    ksp(libs.dagger.compiler)
    ksp(libs.dagger.android.processor)
    implementation(libs.javax.annotation.api)

    // ezvcard
    implementation(libs.ez.vcard) {
        exclude(group = "org.jsoup", module = "jsoup")
        exclude(group = "org.freemarker", module = "freemarker")
        exclude(group = "com.fasterxml.jackson.core", module = "jackson-core")
    }

    // rxjava
    implementation(libs.rxandroid)
    implementation(libs.rxjava)
    implementation(libs.rxkotlin)
    implementation(libs.rxdogtag)
    implementation(libs.rxdogtag.autodispose)

    // testing
    testImplementation(libs.junit)

    // moshi
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)
    // moshi-kotlin brings kotlin-reflect 1.8; it has to match the Kotlin the app is built with
    implementation(libs.kotlin.reflect)

    // coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.rx3)

    implementation(libs.photoview)
    implementation(libs.flexbox)
    implementation(libs.timber)
    implementation(libs.shortcutbadger)
    implementation(project(":android-smsmms"))
    implementation(project(":common"))
    implementation(project(":data"))
    implementation(project(":domain"))
}

// Both build types are signed with the release key. An unsigned APK installs nowhere, and nothing
// along the way says so: the build succeeds and the file looks normal. Fail as soon as the task
// graph is known instead, before spending a full build on it. This checks the signing configuration itself rather than the presence of
// keystore.properties, so it holds for every way the credentials can arrive.
gradle.taskGraph.whenReady {
    if (allTasks.none { it.name.matches(Regex("^(assemble|bundle|install)(Release|Debug)$")) }) {
        return@whenReady
    }
    val signing = android.signingConfigs.getByName("release")
    val missing = mapOf(
        "storeFile" to signing.storeFile,
        "storePassword" to signing.storePassword,
        "keyAlias" to signing.keyAlias,
        "keyPassword" to signing.keyPassword
    ).filterValues { it == null }.keys
    if (missing.isNotEmpty()) {
        throw GradleException(
            "Release signing is incomplete, missing: ${missing.joinToString()}.\n" +
                "Create keystore.properties at the repository root with storeFile, storePassword, " +
                "keyAlias and keyPassword. storeFile is resolved from the repository root."
        )
    }
}
