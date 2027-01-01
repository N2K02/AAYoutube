import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
val geckoVersion = rootProject.file("gecko/gecko-version.txt").readText().trim()
require(Regex("""\d+\.\d+\.\d{14}""").matches(geckoVersion))
android {
    namespace = "com.aayoutube.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "com.aayoutube.app"
        minSdk = 26
        targetSdk = 37
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = ((findProperty("appVersion") as String?) ?: "1.0") + ((findProperty("appVersionSuffix") as String?) ?: "-gecko")
        ndk { abiFilters += "arm64-v8a" }
        buildConfigField("String", "GECKO_VERSION", "\"$geckoVersion\"")
    }
    testOptions.unitTests.all {
        System.getenv("AAY_TIMED_TEXT_HOST_LIBS")?.let { itDir ->
            it.systemProperty("java.library.path", itDir)
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // Direct APK downloads benefit from deflated native libraries. Android
    // extracts them during installation; no engine is downloaded at runtime.
    // Use -PgeckoCompressNative=false only for controlled mmap/storage comparisons.
    packaging {
        jniLibs {
            useLegacyPackaging = providers.gradleProperty("geckoCompressNative").map {
                require(it == "true" || it == "false") { "geckoCompressNative must be true or false" }
                it.toBooleanStrict()
            }.orElse(true).get()
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:$geckoVersion") { version { strictly(geckoVersion) } }
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.compose.material3:material3:1.6.0-alpha03")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("dev.n2k02:theme:0.1.0-exp-bbf520932885") { version { strictly("0.1.0-exp-bbf520932885") } }
    implementation("com.google.guava:guava:33.7.2-android")
    implementation("dev.n2k02:updater:0.1.0-exp-f5b2db900457") { version { strictly("0.1.0-exp-f5b2db900457") } }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
abstract class BuildRustTimedTextTask : DefaultTask() {
    @get:Internal abstract val sourceRoot: DirectoryProperty
    @get:Internal abstract val sdkRoot: DirectoryProperty
    @get:LocalState abstract val cargoTarget: DirectoryProperty
    @get:OutputDirectory abstract val jniOutput: DirectoryProperty
    @get:Inject abstract val execOperations: ExecOperations

    @TaskAction
    fun compileNative() {
        val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
        execOperations.exec {
            commandLine(python, sourceRoot.file("build.py").get().asFile.absolutePath,
                "--android-sdk", sdkRoot.get().asFile.absolutePath,
                "--output", jniOutput.get().asFile.absolutePath,
                "--target-dir", cargoTarget.get().asFile.absolutePath, "--abi", "arm64-v8a")
        }.assertNormalExitValue()
    }
}
val rustTextRoot = rootProject.layout.projectDirectory.dir("native/timed-text")
val sdkDir = androidComponents.sdkComponents.sdkDirectory
androidComponents.onVariants { variant ->
    val variantName = variant.name
    val task = tasks.register<BuildRustTimedTextTask>("build${variantName.replaceFirstChar { it.uppercaseChar() }}RustTimedText") {
        group = "build"
        description = "Build pinned Rust timed text for ${variantName}'s ARM64 ABI"
        sourceRoot.set(rustTextRoot)
        sdkRoot.set(sdkDir)
        cargoTarget.set(layout.buildDirectory.dir("rustTimedTextTarget/${variantName}"))
        jniOutput.set(layout.buildDirectory.dir("generated/rustTimedText/${variantName}/jniLibs"))
        inputs.files(fileTree(rustTextRoot) {
            include("src/**", "Cargo.toml", "Cargo.lock", "rust-toolchain.toml", "bridge.c", "build.py")
        })
    }
    requireNotNull(variant.sources.jniLibs).addGeneratedSourceDirectory(task, BuildRustTimedTextTask::jniOutput)
}

