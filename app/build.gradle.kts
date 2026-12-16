plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.music.spotui"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "com.music.spotui"
        minSdk = 26
        targetSdk = 36
        versionCode = 202611280
        versionName = "2.5.8"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        val detectedCmake = run {
            val sdkRoot = System.getenv("ANDROID_SDK_ROOT")
                ?: System.getenv("ANDROID_HOME")
            val cmakeRoot = sdkRoot?.let { File(it, "cmake") }
            val installed = cmakeRoot
                ?.listFiles { f ->
                    f.isDirectory && (File(f, "bin/cmake").exists() || File(f, "bin/cmake.exe").exists())
                }
                ?.map { it.name }
                ?.sortedDescending()
                .orEmpty()
            when {
                "3.31.6" in installed -> "3.31.6"
                installed.isNotEmpty() -> installed.first()
                else -> null
            }
        }
        if (detectedCmake != null) {
            externalNativeBuild {
                cmake {
                    cppFlags += "-std=c++20"
                }
            }
        }

        val geminiKey = (project.findProperty("GEMINI_API_KEY") as? String)
            ?: System.getenv("GEMINI_API_KEY")
            ?: ""
        buildConfigField("String", "GEMINI_API_KEY", "\"$geminiKey\"")
    }

    val hostCmakeVersion = run {
        val sdkRoot = System.getenv("ANDROID_SDK_ROOT")
            ?: System.getenv("ANDROID_HOME")
        val cmakeRoot = sdkRoot?.let { File(it, "cmake") }
        val installed = cmakeRoot
            ?.listFiles { f ->
                f.isDirectory && (File(f, "bin/cmake").exists() || File(f, "bin/cmake.exe").exists())
            }
            ?.map { it.name }
            ?.sortedDescending()
            .orEmpty()
        when {
            "3.31.6" in installed -> "3.31.6"
            installed.isNotEmpty() -> installed.first()
            else -> null
        }
    }
    if (hostCmakeVersion != null) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = hostCmakeVersion
            }
        }
    }

    signingConfigs {
        create("sharedDebug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Sign release with the shared debug key so the APK is installable via sideload
            // and upgrades the existing (debug-signed) install in place.
            signingConfig = signingConfigs.getByName("sharedDebug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("sharedDebug")
            ndk {
                abiFilters += "x86_64"
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}


dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.runtime.livedata)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.windowsizeclass)
    implementation(libs.androidx.compose.material.icons.extended)
    // Spotify metadata + YouTube streaming, ported from Meld (replaces Firebase data layer)
    implementation(project(":spotify"))
    implementation(project(":innertube"))
    implementation(project(":betterlyrics"))
    implementation(project(":kugou"))
    implementation(project(":lastfm"))
    implementation(project(":lrclib"))
    implementation(project(":paxsenix"))
    implementation(project(":shazamkit"))
    implementation(project(":simpmusic"))
    // Echo Music Extended Modules Suite
    implementation(project(":metadata"))
    implementation(project(":dsp-core"))
    implementation(project(":audio-dsp"))
    implementation(project(":domain"))
    implementation(project(":youlyplus"))
    implementation(project(":unison"))
    implementation(project(":canvas"))
    implementation(project(":applecanvas"))
    implementation(project(":echomusiccanvas"))
    implementation(project(":artistvideo"))
    implementation(project(":usbaudio"))
    implementation(project(":lyrics"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)

    // Hilt + Room persistence
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    //coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)
    testImplementation(libs.kotlinx.coroutines.test)

    //await
    implementation(libs.kotlinx.coroutines.play.services)

    // Jetpack Glance Home Screen Widgets
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    //glide
    implementation(libs.compose)
    implementation(libs.glide)

    //splashScreen
    implementation(libs.androidx.core.splashscreen)

    //palette
    implementation(libs.androidx.palette)

    //exoplayer
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    // PlayerView for the Spotify Canvas looping video on the now-playing screen.
    implementation(libs.androidx.media3.ui)
    // media session + system media notification (lock screen / notification center)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.exoplayer.workmanager)
    implementation(libs.androidx.concurrent.futures.ktx)
    implementation(libs.androidx.work.runtime.ktx)

    //okhttp + timber (used by the ported YouTube streaming flow)
    implementation(libs.okhttp)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.timber)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)

    // ML Kit on-device translation & language identification + Vosk offline speech recognition
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.14.0@aar")

    // Embedded APK-native yt-dlp + FFmpeg engine
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)

    //core library desugaring (required by :innertube)
    coreLibraryDesugaring(libs.desugaring)
}

val compileBridgeDex by tasks.registering {
    group = "build"
    description = "Compiles privileged MicBridge Java sources into app/src/main/assets/ax_module/bridge.dex"

    val bridgeSourceDir = layout.projectDirectory.dir("src/main/bridge")
    val bridgeJavaTree = fileTree(bridgeSourceDir) {
        include("**/*.java")
    }
    val classesOutDir = layout.buildDirectory.dir("bridge/classes")
    val dexWorkDir = layout.buildDirectory.dir("bridge/dex")
    val targetAssetDex = layout.projectDirectory.file("src/main/assets/ax_module/bridge.dex")

    inputs.files(bridgeJavaTree)
    outputs.file(targetAssetDex)

    doLast {
        val sdkDir = android.sdkDirectory
        val androidJar = File(sdkDir, "platforms/${android.compileSdkVersion}/android.jar")
        require(androidJar.exists()) { "android.jar not found at ${androidJar.absolutePath}" }

        val buildToolsDir = File(sdkDir, "build-tools/${android.buildToolsVersion}")
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val d8Executable = File(buildToolsDir, if (isWindows) "d8.bat" else "d8")
        require(d8Executable.exists()) { "d8 executable not found at ${d8Executable.absolutePath}" }

        val classesDir = classesOutDir.get().asFile
        val dexDir = dexWorkDir.get().asFile
        classesDir.deleteRecursively()
        dexDir.deleteRecursively()
        classesDir.mkdirs()
        dexDir.mkdirs()

        val javaSources = bridgeJavaTree.files
            .filter { it.isFile && it.extension == "java" }
            .map { it.absolutePath }
            .sorted()
        require(javaSources.isNotEmpty()) { "No .java files found under ${bridgeSourceDir.asFile.absolutePath}" }

        val javacBin = File(System.getProperty("java.home"), if (isWindows) "bin/javac.exe" else "bin/javac")
            .takeIf { it.exists() }?.absolutePath ?: "javac"

        val javacCmd = mutableListOf(
            javacBin,
            "--release", "11",
            "-Xlint:none",
            "-classpath", androidJar.absolutePath,
            "-d", classesDir.absolutePath,
        )
        javacCmd.addAll(javaSources)

        val javacProc = ProcessBuilder(javacCmd).redirectErrorStream(true).start()
        val javacLog = javacProc.inputStream.bufferedReader().readText()
        val javacExit = javacProc.waitFor()
        if (javacExit != 0) {
            throw GradleException("javac failed for MicBridgeDaemon ($javacExit):\n$javacLog")
        }

        val classFiles = classesDir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .map { it.absolutePath }
            .toList()
        require(classFiles.isNotEmpty()) { "No .class files emitted for MicBridgeDaemon" }

        val d8Cmd = mutableListOf(
            d8Executable.absolutePath,
            "--min-api", "26",
            "--lib", androidJar.absolutePath,
            "--output", dexDir.absolutePath,
        )
        d8Cmd.addAll(classFiles)

        val d8Proc = ProcessBuilder(d8Cmd).redirectErrorStream(true).start()
        val d8Log = d8Proc.inputStream.bufferedReader().readText()
        val d8Exit = d8Proc.waitFor()
        if (d8Exit != 0) {
            throw GradleException("d8 failed for MicBridgeDaemon ($d8Exit):\n$d8Log")
        }

        val generatedDex = File(dexDir, "classes.dex")
        require(generatedDex.exists()) { "d8 did not produce ${generatedDex.absolutePath}" }

        val destDex = targetAssetDex.asFile
        destDex.parentFile?.mkdirs()
        generatedDex.copyTo(destDex, overwrite = true)
        logger.lifecycle("Built AxManager bridge.dex -> ${destDex.absolutePath} (${destDex.length()} bytes)")
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(compileBridgeDex)
}

