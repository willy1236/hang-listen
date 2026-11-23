plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.willy1236.hanglisten"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.willy1236.hanglisten"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor 用到 minSdk 33 以下沒有的 java.nio API
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    val media3 = "1.5.1"

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")
}

// Reuse the Android JVM test compilation without adding a test runtime dependency.
tasks.register<JavaExec>("testTwitchUnit") {
    val unitTest = tasks.named<Test>("testDebugUnitTest").get()
    dependsOn("compileDebugUnitTestKotlin")
    classpath(unitTest.testClassesDirs, unitTest.classpath)
    mainClass.set("dev.willy1236.hanglisten.TwitchAdFilterTest")
}

tasks.named("check") { dependsOn("testTwitchUnit") }
