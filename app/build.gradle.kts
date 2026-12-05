plugins {
    // AGP 9 compiles Kotlin itself (built-in Kotlin), so no kotlin-android here.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // Screens drawn on the JVM and compared, as LinkedOut's app/build.gradle.kts (roborazzi plugin).
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.mtga.app"
    // Compose 1.13 and Material 3 1.5 need API 37.1 or newer: AGP 9's compileSdk spec with its minor level.
    // targetSdk is 37 since
    // 2.4.0, after reading every Android 17 change for apps targeting it.
    // What applies to MTGA: certificate transparency and Encrypted Client
    // Hello turn on for its https connections (stricter, nothing to change),
    // background audio is restricted (players already pause when the app
    // leaves the screen), and large screens ignore orientation and
    // resizability limits (MTGA sets none). Widgets, contacts, SMS, Bluetooth,
    // local network, native code loading and reflection on MessageQueue or
    // static final fields are not used.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.mtga.app"
        minSdk = 31
        targetSdk = 37
        versionCode = 20261201
        versionName = "2026.12.1"
    }

    signingConfigs {
        create("release") {
            val storeFilePath = providers.gradleProperty("mtga.storeFile").orNull
            if (storeFilePath != null) {
                storeFile = file(storeFilePath)
                storePassword = providers.gradleProperty("mtga.storePassword").orNull
                keyAlias = providers.gradleProperty("mtga.keyAlias").orNull
                keyPassword = providers.gradleProperty("mtga.keyPassword").orNull
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // Only attached when the signing properties are supplied, so a
            // local build without a keystore still produces an unsigned APK.
            if (providers.gradleProperty("mtga.storeFile").isPresent) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // No kotlin { jvmTarget } block any more: with built-in Kotlin the JVM
    // target follows targetCompatibility above.

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Screens drawn on the JVM by Robolectric and compared by Roborazzi (its README's setup), copied from LinkedOut's
    // https://github.com/213YaZ786/LinkedOut/blob/main/app/build.gradle.kts#testOptions
    testOptions {
        unitTests {
            // No isReturnDefaultValues: OfflineMedia's tests count on the stub jar throwing "not mocked".
            isIncludeAndroidResources = true
            all {
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
                it.maxHeapSize = "4096m"
                // Robolectric on JDK 17 and later, as its getting started page says.
                it.jvmArgs(
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/java.net=ALL-UNNAMED",
                    "--add-opens=java.base/java.security=ALL-UNNAMED",
                    "--add-opens=java.base/java.text=ALL-UNNAMED",
                    "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                    "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED"
                )
            }
        }
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/INDEX.LIST",
            "/META-INF/DEPENDENCIES"
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.koin.android)
    implementation(libs.koin.compose)

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)

    implementation(libs.androidx.work.runtime)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // GIF frames, decoded only inside the isolated DecoderService.
    implementation(libs.glide.gifdecoder)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)

    // Guava comes in transitively at 33.3.1-android (GHSA-xxph-c9ww-hj94): forced to the fixed release
    // with a dependency constraint (https://docs.gradle.org/current/userguide/dependency_constraints.html).
    // 33.8.0 also defends HashBiMap and LinkedHashMultimap against hash flooding (GHSA-v5x9-67m3-7m56).
    constraints {
        implementation("com.google.guava:guava:33.8.0-android") {
            because("GHSA-xxph-c9ww-hj94, GHSA-v5x9-67m3-7m56")
        }
    }

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    // The Material You scheme of the palette draft (tests only), as GutapK's catalogue pins it.
    implementation(libs.materialkolor.utilities)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
