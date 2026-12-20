// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    id("com.android.application")
}

// Package the repository terms verbatim and keep LiteRT notices in sync with the actual AAR.
abstract class PrepareLicenses : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val terms: ConfigurableFileCollection
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val liteRt: RegularFileProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun prepare() {
        val directory = assets.get().asFile.resolve("licenses").apply { mkdirs() }
        for (file in terms) file.copyTo(directory.resolve(file.name), overwrite = true)
        ZipFile(liteRt.get().asFile).use { aar ->
            for (name in listOf("LICENSE", "THIRD_PARTY_NOTICE.txt")) {
                val entry = checkNotNull(aar.getEntry(name)) { "Missing LiteRT $name" }
                aar.getInputStream(entry).use { input ->
                    directory.resolve("LiteRT-$name").outputStream().use { input.copyTo(it) }
                }
            }
        }
    }
}

abstract class PrepareSpeechModels : DefaultTask() {
    @get:OutputDirectory abstract val assets: DirectoryProperty
    @get:Internal abstract val cache: DirectoryProperty
    @get:Internal abstract val offline: Property<Boolean>
    @get:Input abstract val hashes: MapProperty<String, String>

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(inputStream(), digest).use { it.copyTo(OutputStream.nullOutputStream()) }
        return HexFormat.of().formatHex(digest.digest())
    }

    @TaskAction fun prepare() {
        val destination = assets.get().asFile.resolve("speech-models")
        destination.deleteRecursively()
        destination.mkdirs()
        val directory = cache.get().asFile.apply { mkdirs() }
        for ((model, hash) in hashes.get()) {
            val name = if (model == "yamnet") "yamnet.tflite" else "vosk-model-small-$model.zip"
            val sourceUrl = if (model == "yamnet") {
                "https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/1/yamnet.tflite"
            } else "https://alphacephei.com/vosk/models/$name"
            val archive = directory.resolve(name)
            if (!archive.isFile || archive.sha256() != hash) {
                check(!offline.get()) { "Missing or invalid $archive. Run Gradle once without --offline." }
                val temporary = File.createTempFile(name, ".part", directory)
                try {
                    logger.lifecycle("Downloading $name")
                    val connection = URI(sourceUrl).toURL().openConnection()
                    connection.connectTimeout = 60_000
                    connection.readTimeout = 90_000
                    connection.getInputStream().use { source ->
                        temporary.outputStream().use { source.copyTo(it) }
                    }
                    check(temporary.sha256() == hash) { "Invalid SHA-256 for $name" }
                    Files.move(temporary.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    temporary.delete()
                }
            }
            val asset = archive.copyTo(destination.resolve(name))
            if (model == "yamnet") {
                // In the SHA-pinned graph, expose the 1024 pooled int8 features
                // (layer28/reduce_mean) instead of the final AudioSet scores.
                RandomAccessFile(asset, "rw").use { graph ->
                    graph.seek(3_839_120)
                    check(graph.readUnsignedByte() == 120)
                    graph.seek(3_839_120)
                    graph.writeByte(115)
                }
            }
        }
    }
}

val prepareSpeechModels = tasks.register<PrepareSpeechModels>("prepareSpeechModels") {
    assets.set(layout.buildDirectory.dir("generated/voskAssets"))
    cache.set(gradle.gradleUserHomeDir.resolve("caches/songbook-vosk"))
    offline.set(gradle.startParameter.isOffline)
    hashes.set(mapOf(
        "yamnet" to "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf",
        "ru-0.22" to "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4",
        "en-us-0.15" to "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
        "fr-0.22" to "cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad",
    ))
}

android {
    androidResources.noCompress += listOf("zip", "tflite")
    namespace = "ru.centhis.songbook"
    compileSdk = 37

    defaultConfig {
        applicationId = "ru.centhis.songbook"
        minSdk = 31
        targetSdk = 37
        versionCode = providers.gradleProperty("songbookVersionCode").get().toInt()
        versionName = providers.gradleProperty("songbookVersionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
        }
        create("diagnostic") {
            initWith(getByName("debug"))
            matchingFallbacks += "debug"
            versionNameSuffix = "-diagnostic"
        }
    }
    buildFeatures {
        buildConfig = true
        viewBinding = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("diagnostic")) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
    onVariants { variant ->
        val liteRtAar = variant.runtimeConfiguration.incoming.artifactView {
            componentFilter { it is ModuleComponentIdentifier && it.group == "com.google.ai.edge.litert" && it.module == "litert" }
        }
        val licenses = tasks.register<PrepareLicenses>("prepare${variant.name.replaceFirstChar { it.uppercase() }}Licenses") {
            terms.from(rootProject.file("LICENSE"), rootProject.file("GOOGLE-PLAY-SERVICES-EXCEPTION.txt"))
            liteRt.set(layout.file(liteRtAar.files.elements.map { it.single().asFile }))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(licenses, PrepareLicenses::assets)
        variant.sources.assets?.addGeneratedSourceDirectory(prepareSpeechModels, PrepareSpeechModels::assets)
    }
    onVariants(selector().withBuildType("debug")) { variant ->
        providers.gradleProperty("songbookTestVersion").orNull?.toInt()?.let { code ->
            require(code in 1..2_100_000_000) { "Invalid songbookTestVersion" }
            variant.outputs.forEach { it.versionCode.set(code) }
        }
    }
}

dependencies {
    implementation(project(":music"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.google.ai.edge.litert:litert:2.5.0")
    implementation("com.alphacephei:vosk-android:0.3.75")

    implementation("com.dropbox.core:dropbox-android-sdk:8.0.2")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jsoup:jsoup:1.24.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}

// Optional historical benchmark, generated from the pinned commit outside application sources.
if (providers.gradleProperty("compare32").isPresent) {
    android.sourceSets["androidTest"].kotlin.srcDir(layout.buildDirectory.dir("comparison32").get().asFile)
}
