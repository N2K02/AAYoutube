import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile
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

// App version with one decimal place. CI passes the next number (-PappVersion=1.1);
// local builds default to 1.0.
val appVersion = (findProperty("appVersion") as String?) ?: "1.0"
require(Regex("""\d+\.\d""").matches(appVersion)) { "appVersion must look like 1.0, got $appVersion" }
val appVersionCode = appVersion.split(".").let { (major, minor) -> major.toInt() * 10 + minor.toInt() }

// Library versions in one place: used for the dependencies and shown on the Info page.
val v = mapOf(
    "material3" to "1.6.0-alpha03",
    "mediaCompat" to "1.8.0",
    "appCompat" to "1.8.0",
    "webkit" to "1.18.0",
    "activityCompose" to "1.13.1",
    "coroutines" to "1.11.0",
)

val enableGeckoLab = providers.gradleProperty("enableGeckoLab").orNull == "true"
android {
    if (enableGeckoLab) {
        sourceSets.getByName("debug").apply {
            java.srcDir("src/geckoLab/java")
            assets.srcDir("src/geckoLab/assets")
            manifest.srcFile("src/geckoLab/AndroidManifest.xml")
        }
    }
    namespace = "com.aayoutube.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "28.2.13676358"
    sourceSets.getByName("main").assets.srcDir(rootProject.file("licenses"))
    // Authenticated CI builds the host library from the same Rust and JNI
    // sources, then exercises it against Kotlin in the test JVM.
    testOptions.unitTests.all {
        System.getenv("AAY_TIMED_TEXT_HOST_LIBS")?.let { nativeDir ->
            it.systemProperty("java.library.path", nativeDir)
            it.systemProperty("aay.requireNativeTimedText", "true")
            it.testLogging.showStandardStreams = true
        }
    }

    defaultConfig {
        applicationId = "com.aayoutube.app"
        minSdk = 26
        targetSdk = 37
        // One decimal place: 1.0, 1.1 … 1.9, 2.0. versionCode 1.4 -> 14 (always goes up).
        versionName = appVersion + ((findProperty("appVersionSuffix") as String?) ?: "")
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: appVersionCode
        v.forEach { (name, version) -> buildConfigField("String", "LIB_" + name.uppercase(), "\"$version\"") }
    }

    buildTypes {
        getByName("debug") { versionNameSuffix = "-debug" }
        getByName("release") {
            // Match working AABrowser's unminified legacy projection build.
            // The proprietary car SDK uses reflection into Activity/Fragment APIs;
            // R8 reachability cannot establish those dynamic callbacks safely.
            // Re-enable only after projected runtime smoke tests establish keep rules.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Left unsigned here: CI signs it with the private key (see .github/workflows/build.yml).
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Use the exact archived projection AAR consumed by AABrowser (v4/aauto.aar).
// Pinned to upstream commit + Git blob SHA; never silently take a newer proprietary binary.
// The SDK is downloaded into build/ (not committed to our repository), and its provenance
// must be reviewed before distributing a release APK outside personal testing.
val legacySdkFile = layout.buildDirectory.file("aabrowser-projection/aauto.aar")
val fetchLegacySdk = tasks.register("fetchAABrowserProjectionSdk") {
    group = "build setup"
    description = "Fetch the exact upstream AABrowser legacy projection SDK artifact"
    outputs.file(legacySdkFile)
    doLast {
        val target = legacySdkFile.get().asFile
        val expectedGitBlob = "678f4afb0434ceb97b23c2237ce4489bc52b4394"
        val digest = MessageDigest.getInstance("SHA-1")
        fun shaGitBlob(bytes: ByteArray): String {
            digest.reset()
            digest.update("blob ${bytes.size}".toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(bytes)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (target.isFile && shaGitBlob(target.readBytes()) == expectedGitBlob) return@doLast
        val source = URL(
            "https://raw.githubusercontent.com/fcaronte/AABrowser/" +
                "dca3f543c83445ee4b38761eed824eb92208109f/browser/libs/v4/aauto.aar"
        )
        val conn = source.openConnection().apply {
            connectTimeout = 20_000
            readTimeout = 30_000
        }
        val bytes = conn.getInputStream().use { it.readBytes() }
        check(bytes.size == 313859 && shaGitBlob(bytes) == expectedGitBlob) {
            "Upstream AABrowser legacy SDK does not match the pinned artifact"
        }
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }
}
val aabrowserProjectionSdk = files(legacySdkFile).builtBy(fetchLegacySdk)

dependencies {
    // AABrowser's exact legacy Android Auto projection integration (CarActivityService).
    implementation(aabrowserProjectionSdk)
    // AABrowser's androidx.fragment stack is transitively supplied by AppCompat;
    // Jetifier rewrites old android.support.v4.app.FragmentManager references.
    implementation("androidx.appcompat:appcompat:${v["appCompat"]}")
    // AABrowser-style second car entry, correctly declared as MEDIA (API 8).
    implementation("androidx.car.app:app:1.8.0")
    // Material 3 Expressive (MaterialExpressiveTheme, expressive shapes/motion/components)
    implementation("androidx.compose.material3:material3:${v["material3"]}")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.activity:activity-compose:${v["activityCompose"]}")

    // Media session for the notification, lock screen, Bluetooth and Android Auto
    // AABrowser-compatible MediaBrowserServiceCompat migration dependency.
    implementation("androidx.media:media:${v["mediaCompat"]}")

    // WebView extras: script injection at document start, header control
    implementation("androidx.webkit:webkit:${v["webkit"]}")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:${v["coroutines"]}")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Shared theme and updater are real pinned runtime dependencies.
// Exact public experimental dashboard artifact independently verified before adoption.
val themeVersion = "0.1.0-exp-bbf520932885"
val themeChecksum = "dcb9757972cdc9c35683446157456371b9269a3ceb307e1c4f830e2b3878b812"
dependencies {
    implementation("dev.n2k02:theme:$themeVersion") { version { strictly(themeVersion) } }
    implementation("dev.n2k02:updater:0.1.0-exp-f5b2db900457") { version { strictly("0.1.0-exp-f5b2db900457") } }
    implementation("dev.n2k02:networkcore:0.1.0-exp-0da0bf8b156e")
}

 
// Shared updater compatibility contract: every Android build must use a pinned
// dev.n2k02:updater stable >= 0.1.19 or the single verified immutable experimental pin.
// This task is also available standalone.
val verifySharedUpdaterVersion = tasks.register("verifySharedUpdaterVersion") {
    group = "verification"
    description = "Reject missing, dynamic, or outdated shared Android updater dependencies"
    doLast {
        val updaterDependencies = configurations
            .filter { it.name == "implementation" || it.name == "api" || it.name.endsWith("Implementation") }
            .flatMap { it.dependencies }
            .filter { it.group == "dev.n2k02" && it.name == "updater" }
        check(updaterDependencies.isNotEmpty()) {
            "Missing dev.n2k02:updater dependency. Require a pinned version >= 0.1.19."
        }
        updaterDependencies.forEach { dependency ->
            val version = dependency.version ?: error("dev.n2k02:updater must have a pinned version >= 0.1.19")
            // Only the independently verified immutable experimental artifact is exempt;
            // verifyUpdaterArtifact still checks its SHA and all resolved classpaths.
            if (version == "0.1.0-exp-f5b2db900457") return@forEach
            check(Regex("""\d+(?:\.\d+){2,}""").matches(version)) { "Updater must be a pinned numeric release or the exact verified experiment." }
            val segments = version.split('.').map { it.toIntOrNull() }
            check(segments.size >= 3 && segments.all { it != null }) {
                "dev.n2k02:updater:$version is not a pinned numeric release version."
            }
            val different = segments.filterNotNull().zip(listOf(0, 1, 19))
                .firstOrNull { (actual, minimum) -> actual != minimum }
            check(different == null || different.first > different.second) {
                "dev.n2k02:updater:$version is outdated; require >= 0.1.19."
            }
        }
    }
}
// preBuild precedes both release and debug APK builds; check covers verification.
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifySharedUpdaterVersion)
}


// Check the resolved Material 3 runtime rather than only the declared dependency.
// Both shipping and debug variants must use the intentional Expressive ABI pin.
val verifyComposeMaterial3RuntimeAbi = tasks.register("verifyComposeMaterial3RuntimeAbi") {
    group = "verification"
    description = "Verify resolved Material 3 ABI and published shared-library pins in debug and release"
    doLast {
        val expected = requireNotNull(v["material3"])
        val shared = mapOf("theme" to themeVersion, "updater" to "0.1.0-exp-f5b2db900457")
        listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath")
            .forEach { name ->
                val resolved = configurations.getByName(name).incoming.resolutionResult.allComponents
                    .mapNotNull { it.moduleVersion }
                val material = resolved.filter {
                    it.group == "androidx.compose.material3" && it.name in setOf("material3", "material3-android")
                }
                check(material.isNotEmpty() && material.all { it.version == expected }) {
                    "$name resolved Material 3 $material instead of $expected"
                }
                logger.lifecycle("$name Material 3=$expected")
                shared.forEach { (artifact, version) ->
                    val actual = resolved.filter { it.group == "dev.n2k02" && it.name == artifact }
                    check(actual.isNotEmpty() && actual.all { it.version == version }) {
                        "$name resolves dev.n2k02:$artifact $actual, expected $version"
                    }
                    logger.lifecycle("$name resolved dev.n2k02:$artifact:$version")
                }
            }
    }
}
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifyComposeMaterial3RuntimeAbi)
}

// Compile all Android ABIs into each variant's generated source directory.
// AGP 9+ disallows Provider values in AndroidSourceSet: the Variant API wires
// the typed task output directly to native packaging (and Studio's generated
// read-only source view). Separate Cargo targets avoid cross-variant races.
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
                "--target-dir", cargoTarget.get().asFile.absolutePath)
        }.assertNormalExitValue()
    }
}
val rustTextRoot = rootProject.layout.projectDirectory.dir("native/timed-text")
val sdkDir = androidComponents.sdkComponents.sdkDirectory
androidComponents.onVariants { variant ->
    val variantName = variant.name
    val task = tasks.register<BuildRustTimedTextTask>("build${variantName.replaceFirstChar { it.uppercaseChar() }}RustTimedText") {
        group = "build"
        description = "Build pinned Rust timed text for ${variantName}'s four Android ABIs"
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

// Set these only from the exact independently verified shared ARNE package.
val networkCoreVersion = "0.1.0-exp-0da0bf8b156e"
val networkCoreChecksum = "274d5549e4918b3be87618b368bcd51a68c9b189e5e4a87ead7b5eaf1c52bcb7"
val verifyNetworkCoreArtifact = tasks.register("verifyNetworkCoreArtifact") {
    group = "verification"
    doLast {
        val dep = dependencies.create("dev.n2k02:networkcore:$networkCoreVersion@aar")
        val original = configurations.detachedConfiguration(dep).apply { isTransitive = false }.singleFile
        val digest = MessageDigest.getInstance("SHA-256")
        original.inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        check(sha == networkCoreChecksum) { "ARNE AAR checksum mismatch" }
        for (name in listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val versions = configurations.getByName(name).incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion }.filter { it.group == "dev.n2k02" && it.name == "networkcore" }
                .map { it.version }.distinct()
            check(versions == listOf(networkCoreVersion)) { "$name must resolve the verified ARNE version: $versions" }
        }
    }
}
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach { dependsOn(verifyNetworkCoreArtifact) }

// Verified exact immutable Maven artifact; no dynamic or general experimental version exception.
val verifiedUpdaterVersion = "0.1.0-exp-f5b2db900457"
val verifiedUpdaterChecksum = "c0e408f754269ff56a32f541b53ec6b8178c3f95a1398bb4c5550e55590b6fa4"
val verifyUpdaterArtifact = tasks.register("verifyUpdaterArtifact") {
    group = "verification"
    doLast {
        val dep = dependencies.create("dev.n2k02:updater:$verifiedUpdaterVersion@aar")
        val original = configurations.detachedConfiguration(dep).apply { isTransitive = false }.singleFile
        val digest = MessageDigest.getInstance("SHA-256")
        original.inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        check(sha == verifiedUpdaterChecksum) { "Updater AAR checksum mismatch" }
        ZipFile(original).use { aar ->
            for (abi in listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")) {
                val entry = aar.getEntry("jni/$abi/libn2k02_updater_metadata.so")
                check(entry != null && entry.size > 0) { "Updater AAR missing $abi native metadata" }
            }
        }
        for (name in listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val result = configurations.getByName(name).incoming.resolutionResult
            val components = result.allComponents.mapNotNull { it.moduleVersion }
            val up = components.filter { it.group == "dev.n2k02" && it.name == "updater" }.map { it.version }.distinct()
            val core = components.filter { it.group == "dev.n2k02" && it.name == "networkcore" }.map { it.version }.distinct()
            check(up == listOf(verifiedUpdaterVersion)) { "$name must resolve exact verified updater: $up" }
            check(core == listOf(networkCoreVersion)) { "$name must resolve exact verified NetworkCore: $core" }
            // Updater declares implementation(networkcore), so its edge is exposed at runtime.
            if (name.endsWith("RuntimeClasspath")) {
                val edges = result.allDependencies.filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
                    .filter { edge ->
                        val from = edge.from.moduleVersion
                        val requested = edge.requested as? org.gradle.api.artifacts.component.ModuleComponentSelector
                        from?.let { it.group == "dev.n2k02" && it.name == "updater" } == true &&
                            requested != null && requested.group == "dev.n2k02" && requested.module == "networkcore"
                    }
                check(edges.isNotEmpty() && edges.all { edge ->
                    val requested = edge.requested as org.gradle.api.artifacts.component.ModuleComponentSelector
                    requested.version == networkCoreVersion && edge.selected.moduleVersion?.version == networkCoreVersion
                }) { "$name must resolve updater's exact declared NetworkCore edge" }
                logger.lifecycle("$name verified updater's declared NetworkCore edge $networkCoreVersion")
            }
            logger.lifecycle("$name verified updater $verifiedUpdaterVersion and NetworkCore $networkCoreVersion")
        }
    }
}
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifyUpdaterArtifact, verifyNetworkCoreArtifact)
}

verifySharedUpdaterVersion.configure { dependsOn(verifyUpdaterArtifact, verifyNetworkCoreArtifact) }

// Verify the immutable dashboard AAR independently of platform transforms; the
// existing resolved ABI guard checks this exact selected version on all four classpaths.
val verifyDashboardThemeArtifact = tasks.register("verifyDashboardThemeArtifact") {
    group = "verification"
    doLast {
        val dep = dependencies.create("dev.n2k02:theme:$themeVersion@aar")
        val original = configurations.detachedConfiguration(dep).apply { isTransitive = false }.singleFile
        val digest = MessageDigest.getInstance("SHA-256")
        original.inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        check(sha == themeChecksum) { "Dashboard Theme AAR checksum mismatch" }
        for (name in listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val resolved = configurations.getByName(name).incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion }.filter { it.group == "dev.n2k02" && it.name == "theme" }.map { it.version }.distinct()
            check(resolved == listOf(themeVersion)) { "$name must resolve exact verified Theme version: $resolved" }
        }
    }
}
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifyDashboardThemeArtifact)
}

if (enableGeckoLab) {
    dependencies {
        add("debugImplementation", "org.mozilla.geckoview:geckoview:${rootProject.file("gecko/gecko-version.txt").readText().trim()}")
        add("debugImplementation", "androidx.media3:media3-exoplayer:1.11.1")
        add("debugImplementation", "androidx.media3:media3-ui:1.11.1")
        add("debugImplementation", "com.google.guava:guava:33.7.2-android")
    }
}
