import java.time.Duration
import java.util.Properties
import java.security.MessageDigest
import com.android.build.api.artifact.SingleArtifact
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

abstract class GenerateR8MappingDigest : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mappingFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val digest = MessageDigest.getInstance("SHA-256")
        mappingFile.get().asFile.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        outputDirectory.file("diag/mapping-sha256.txt").get().asFile.apply {
            parentFile.mkdirs()
            writeText("$hash\n", Charsets.US_ASCII)
        }
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.lumina.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.lumina.tv"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 196
        versionName = "1.24.55"
        ndk {
            // 可选瘦包：./gradlew ... -PabiOnly=arm64-v8a
            // 不传该属性时保持原有双 ABI 行为。
            val abiOnly = project.providers.gradleProperty("abiOnly").orNull?.trim().orEmpty()
            if (abiOnly.isNotEmpty()) {
                abiFilters.clear()
                abiFilters += abiOnly
            } else {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
        buildConfigField("String", "TMDB_API_KEY", "\"${localProps.getProperty("TMDB_API_KEY", "")}\"")
        buildConfigField("String", "MDBLIST_API_KEY", "\"${localProps.getProperty("MDBLIST_API_KEY", "")}\"")
    }

    signingConfigs {
        // Signing is opt-in; local keystores must never sign a PR/unsigned build.
        if (providers.gradleProperty("releaseSigning").orNull == "true") {
            create("release") {
                fun requiredEnvironment(name: String): String =
                    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
                        ?: throw GradleException("Missing $name; refusing unsigned or Debug fallback for signed Release.")

                storeFile = rootProject.file(requiredEnvironment("LUMINA_KEYSTORE_PATH"))
                if (storeFile?.isFile != true) {
                    throw GradleException("Release keystore is unavailable; refusing unsigned or Debug fallback.")
                }
                storePassword = requiredEnvironment("LUMINA_STORE_PASSWORD")
                keyAlias = requiredEnvironment("LUMINA_KEY_ALIAS")
                keyPassword = requiredEnvironment("LUMINA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            proguardFile("src/main/java/com/lumina/tv/player/erika/jna-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        jniLibs {
            // Uncompressed liberika_capi.so alone exceeds the 30 MiB arm64 APK limit.
            useLegacyPackaging = true
            // Erika 自带的 libc++_shared 去重
            pickFirsts += "**/libc++_shared.so"
        }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val digest = tasks.register<GenerateR8MappingDigest>("generate${variant.name.replaceFirstChar(Char::uppercase)}MappingDigest") {
            mappingFile.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
            outputDirectory.set(layout.buildDirectory.dir("generated/diag-mapping/${variant.name}"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(digest, GenerateR8MappingDigest::outputDirectory)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("dev.chrisbanes.haze:haze:1.5.0")

    implementation("androidx.media3:media3-exoplayer:1.7.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.7.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.7.1")
    implementation("androidx.media3:media3-ui:1.7.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.7.1")
    // FFmpeg audio extension (GPL-3.0). 1.6.1+2 is built against media3 1.7.1.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.6.1+2")
    implementation("net.java.dev.jna:jna:5.14.0@aar")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    implementation("androidx.tv:tv-material:1.0.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.github.promeg:tinypinyin:2.0.3")
}

// JVM-only JSON runtime; never included in the Android app or its dependency graph.
val samplesJson = configurations.create("samplesJson") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies.add(samplesJson.name, "org.json:json:20240303")

val samples = tasks.register<JavaExec>("samples") {
    group = "verification"
    description = "Run all sample suites and A1 reliability assertions (no credentials required)."
    val tests = tasks.named<KotlinCompile>("compileDebugUnitTestKotlin")
    val main = tasks.named<KotlinCompile>("compileDebugKotlin")
    dependsOn(tests, main)
    // Real JSON must precede the Android stub classes on the JVM classpath.
    classpath = files(samplesJson, tests.flatMap { it.destinationDirectory },
        main.flatMap { it.destinationDirectory }, tests.map { it.libraries })
    mainClass.set("com.lumina.tv.SamplesMain")
}
// One task inventory drives standalone entry points and the aggregate dependency closure.
val offlineSuites = rootProject.file("scripts/offline-suites.tsv").readLines()
    .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
check(offlineSuites.map { it[0] }.distinct().size == offlineSuites.size)
val offlineChecks = offlineSuites.associate { suite ->
    suite[0] to
    tasks.register<JavaExec>(suite[0]) {
        group = "verification"
        description = "Offline regression suite: ${suite[0]} (${suite[3]})."
        dependsOn(samples)
        classpath = samples.get().classpath + if (suite[2] == "resources") files("src/test/resources") else files()
        mainClass.set(suite[1])
        if (suite[0] == "b16Checks") timeout.set(Duration.ofMinutes(2))
        if (suite[0] == "b4Checks") mustRunAfter("p4Checks")
    }
}
val m30Checks = tasks.register<JavaExec>("m30Checks") {
    group = "verification"
    description = "Standalone M30 policy checks (also covered once by samples)."
    dependsOn("compileDebugUnitTestKotlin", "compileDebugKotlin")
    classpath = samples.get().classpath
    mainClass.set("com.lumina.tv.M30Checks")
}
val sharedOfflineChecks = tasks.register<JavaExec>("sharedOfflineChecks") {
    group = "verification"
    description = "Run audited pure suites in one JVM; -PofflineIsolated=true restores every fork."
    dependsOn(samples)
    classpath = samples.get().classpath
    mainClass.set("com.lumina.tv.SharedOfflineChecks")
    args("build/reports/offline/shared.tsv")
    offlineSuites.filter { it[3] == "shared" }.forEach { args(it[0], it[1]) }
    providers.gradleProperty("offlineShuffleSeed").orNull?.let { systemProperty("offline.shuffleSeed", it) }
}
val verifyOffline = tasks.register("verifyOffline") {
    group = "verification"
    description = "Mandatory offline gate: all sample suites and the offline suite inventory."
    dependsOn(samples)
    val isolated = providers.gradleProperty("offlineIsolated").map(String::toBoolean).getOrElse(false)
    dependsOn(offlineSuites.filter { isolated || it[3] != "shared" }.map { offlineChecks.getValue(it[0]) })
    if (!isolated) dependsOn(sharedOfflineChecks)
}
tasks.matching { it.name in setOf("check", "assemble", "assembleDebug", "assembleRelease", "bundle", "bundleDebug", "bundleRelease") }
    .configureEach { dependsOn(verifyOffline) }
