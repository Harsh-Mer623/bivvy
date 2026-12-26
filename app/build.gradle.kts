plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.mcplocal.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.harshmer623.bivvy"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // LiteRT-LM ships its JNI engine for arm64-v8a, x86_64 (emulator) and, without the
            // engine library, armeabi-v7a — 32-bit ARM phones cannot run any model here. Release
            // builds target real phones, so only arm64-v8a is packaged (~30 MB smaller APK).
            // Debug builds keep every ABI so an x86_64 emulator still works.
            ndk { abiFilters += "arm64-v8a" }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            // AGP's modern default keeps native libs uncompressed-but-unextracted
            // inside the APK, mmap'd directly for JNI — fine for real JNI code, but
            // our vendored proot binaries (named .so only so Android's install-time
            // extraction/SELinux policy for jniLibs applies to them — they're not
            // actual JNI libraries) need to exist as real, executable files under
            // applicationInfo.nativeLibraryDir for Runtime.exec() to run them at all.
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests {
            // Local JVM unit tests run against the stub android.jar, whose methods
            // throw by default; this makes them return sensible defaults (e.g.
            // Log.w returns 0) instead of every Android-API call needing its own mock.
            isReturnDefaultValues = true
            isIncludeAndroidResources = true // Robolectric preview renders need app resources (fonts)
        }
    }
}

kotlin {
    // Compile to JVM 17 bytecode while running on whatever JDK Gradle uses
    // (Android Studio's bundled JBR), instead of requiring a JDK 17 toolchain.
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.icons.extended)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)

    // MCP (Model Context Protocol) client over Streamable HTTP.
    implementation(libs.mcp.kotlin.sdk.client)
    implementation(libs.ktor.client.cio)

    // On-device LLM inference (Gemma etc. via .litertlm models).
    implementation(libs.litertlm.android)

    // Heartbeat worker (P6) and interactive screen specs (P7).
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.serialization.json)

    // Linux sandbox (P8): extracting the Alpine rootfs tarball, and bridging a
    // spawned process's stdio into the MCP SDK's StdioClientTransport.
    implementation(libs.commons.compress)
    implementation(libs.kotlinx.io.core)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("junit:junit:4.13.2")
    // Preview-render harness (ui/preview): draws screens to PNG on the JVM so layout can be reviewed without a device.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
